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
