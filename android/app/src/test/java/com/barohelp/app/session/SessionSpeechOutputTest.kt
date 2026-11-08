package com.barohelp.app.session

import com.barohelp.app.accessibility.*
import com.barohelp.app.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionSpeechOutputTest {
    @Test fun `발화 실패는 세션당 한 번 알리고 화면 진행은 유지하며 새 세션에서 다시 알린다`() = runTest {
        val errors = mutableListOf<EngineError>()
        val output = object : SpeechOutputEngine {
            override suspend fun speak(text: String) = EngineResult.Failure(EngineError.NOT_AVAILABLE)
        }
        val session = session(output, errors::add)
        session.begin(); runCurrent()
        assertTrue(session.state.value is HelpSessionState.Input)
        session.submitText("요청"); runCurrent()
        assertTrue(session.state.value is HelpSessionState.ConfirmGoal)
        assertEquals(listOf(EngineError.NOT_AVAILABLE), errors)
        session.stop(); session.begin(); runCurrent()
        assertEquals(listOf(EngineError.NOT_AVAILABLE, EngineError.NOT_AVAILABLE), errors)
    }

    @Test fun `발화 시간 초과는 알리되 사용자 취소는 실패로 알리지 않는다`() = runTest {
        val errors = mutableListOf<EngineError>()
        val output = object : SpeechOutputEngine {
            override suspend fun speak(text: String): EngineResult<Unit> = awaitCancellation()
        }
        val session = session(output, errors::add, SessionTiming(speechOutputTimeoutMillis = 50))
        session.begin(); runCurrent()
        advanceTimeBy(50); runCurrent()
        assertEquals(listOf(EngineError.TIMEOUT), errors)
        session.stop(); session.begin(); runCurrent()
        session.stop(); advanceTimeBy(100); runCurrent()
        assertEquals(listOf(EngineError.TIMEOUT), errors)
    }

    @Test fun `예약 완료와 실패 결과도 읽을 문장으로 전달한다`() = runTest {
        val spoken = mutableListOf<String>()
        val output = object : SpeechOutputEngine {
            override suspend fun speak(text: String): EngineResult<Unit> {
                spoken += text
                return EngineResult.Success(Unit)
            }
        }
        for (decision in listOf(RuleDecision.Finished("예약 완료 안내"), RuleDecision.Unsupported("열차 정보를 읽지 못했어요."))) {
            val session = session(output, decision = decision)
            session.begin(); session.submitText("요청"); runCurrent()
            session.confirmGoal(true); session.confirmPlan(true); session.chooseMode(HelpMode.AUTOMATE); runCurrent()
            if (decision is RuleDecision.Finished) assertEquals("예약 완료 안내", spoken.last())
            else assertEquals("더 진행하지 못했어요. 열차 정보를 읽지 못했어요.", spoken.last())
            session.stop(); session.reset()
        }
    }

    private fun TestScope.session(
        output: SpeechOutputEngine,
        onFailure: (EngineError) -> Unit = {},
        timing: SessionTiming = SessionTiming(),
        decision: RuleDecision = RuleDecision.Finished("예약 완료 안내"),
    ): HelpSessionController {
        val speech = object : SpeechRecognitionEngine {
            override fun start(): SpeechRecognition = error("음성 입력 미사용")
        }
        val screen = object : ScreenGateway {
            override val connected = MutableStateFlow(true)
            override val observation = MutableStateFlow<ScreenObservation?>(ScreenObservation(1, "test", emptyList()))
            override fun tap(target: TargetRef, observationVersion: Long) = TapResult.FAILED
        }
        val interpreter = object : TripInterpretationEngine {
            override suspend fun interpret(request: TripInterpretationRequest) = EngineResult.Success(
                TripInterpretation(TripConditions("서울", "부산", "2030-11-20", "00:00", PassengerCounts(adult = 1))))
        }
        return HelpSessionController(backgroundScope, speech, interpreter, HelpFlowRules { _, _ -> decision }, screen,
            timing = timing, speechOutput = output, onSpeechOutputFailure = onFailure)
    }

    @Test fun `실제 발화 중단 정리가 끝나기 전에는 인식 수집을 시작하지 않는다`() = runTest {
        val timeline = mutableListOf<String>()
        val output = object : SpeechOutputEngine {
            override suspend fun speak(text: String): EngineResult<Unit> {
                try { awaitCancellation() } finally {
                    withContext(NonCancellable) { delay(20); timeline += "tts-stopped" }
                }
            }
        }
        val speech = object : SpeechRecognitionEngine {
            override fun start() = object : SpeechRecognition {
                override val events: Flow<SpeechEvent> = flow { timeline += "stt-started"; awaitCancellation() }
                override fun finishSpeaking() = Unit
            }
        }
        val screen = object : ScreenGateway {
            override val connected = MutableStateFlow(true)
            override val observation = MutableStateFlow<ScreenObservation?>(null)
            override fun tap(target: TargetRef, observationVersion: Long) = TapResult.FAILED
        }
        val interpreter = object : TripInterpretationEngine {
            override suspend fun interpret(request: TripInterpretationRequest) = EngineResult.Success(TripInterpretation(TripConditions()))
        }
        val session = HelpSessionController(backgroundScope, speech, interpreter,
            HelpFlowRules { _, _ -> RuleDecision.Unsupported("미지원") }, screen, speechOutput = output)
        session.begin(); runCurrent()
        session.startVoice(); runCurrent()
        assertFalse(timeline.contains("stt-started"))
        advanceTimeBy(20); runCurrent()
        assertEquals(listOf("tts-stopped", "stt-started"), timeline)
        session.stop()
    }

    @Test fun `새 안내와 음성 입력 및 중단은 이전 실제 재생을 취소한다`() = runTest {
        val spoken = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        val output = object : SpeechOutputEngine {
            override suspend fun speak(text: String): EngineResult<Unit> {
                spoken += text
                try { awaitCancellation() } finally { cancelled += text }
            }
        }
        val recognition = object : SpeechRecognitionEngine {
            override fun start() = object : SpeechRecognition {
                override val events: Flow<SpeechEvent> = flow { awaitCancellation() }
                override fun finishSpeaking() = Unit
            }
        }
        val screen = object : ScreenGateway {
            override val connected = MutableStateFlow(true)
            override val observation = MutableStateFlow<ScreenObservation?>(null)
            override fun tap(target: TargetRef, observationVersion: Long) = TapResult.FAILED
        }
        val engine = object : TripInterpretationEngine {
            override suspend fun interpret(request: TripInterpretationRequest) = EngineResult.Success(TripInterpretation(TripConditions()))
        }
        val session = HelpSessionController(backgroundScope, recognition, engine,
            HelpFlowRules { _, _ -> RuleDecision.Unsupported("미지원") }, screen, speechOutput = output)
        session.begin(); runCurrent()
        assertEquals(1, spoken.size)
        session.submitText("요청"); runCurrent()
        assertTrue(cancelled.contains(spoken.first()))
        session.confirmGoal(true); runCurrent()
        val question = spoken.last()
        session.startVoice(); runCurrent()
        assertTrue(cancelled.contains(question))
        session.cancelVoice(); runCurrent()
        val resumed = spoken.last()
        session.stop(); runCurrent()
        assertTrue(cancelled.contains(resumed))
        assertEquals(HelpSessionState.Idle, session.state.value)
    }
}
