@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.barohelp.app.session

import com.barohelp.app.accessibility.ScreenGateway
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.accessibility.TargetRef
import com.barohelp.app.accessibility.TapResult
import com.barohelp.app.engine.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

class SessionSpeechLifecycleTest {
    private val timing = SessionTiming(speechTimeoutMillis = 1_000,
        speechPreparationTimeoutMillis = 1_000, speechProcessingTimeoutMillis = 1_000)

    @Test fun `준비 전 종료는 무시하고 Ready 뒤에만 전달한다`() = runTest {
        val speech = ManualSpeech()
        val session = session(speech)
        session.begin(); session.startVoice(); runCurrent()
        val request = speech.requests.single()
        assertTrue((session.state.value as HelpSessionState.Listening).isPreparing)
        session.finishVoice()
        assertEquals(0, request.finishes)
        request.events.emit(SpeechEvent.Ready); runCurrent()
        assertFalse((session.state.value as HelpSessionState.Listening).isPreparing)
        session.finishVoice(); session.finishVoice()
        assertEquals(1, request.finishes)
        session.cancelVoice()
    }

    @Test fun `긴 녹음 후에도 추론에 독립 예산을 준다`() = runTest {
        val speech = ManualSpeech()
        val session = session(speech)
        session.begin(); session.startVoice(); runCurrent()
        val request = speech.requests.single()
        request.events.emit(SpeechEvent.Ready); runCurrent()
        advanceTimeBy(900); runCurrent()
        session.finishVoice()
        request.events.emit(SpeechEvent.Processing); runCurrent()
        advanceTimeBy(900); runCurrent() // 기존 합산 1000ms를 넘었다.
        assertTrue((session.state.value as HelpSessionState.Listening).isFinishing)
        request.events.emit(SpeechEvent.Final("새 요청")); runCurrent()
        assertTrue(session.state.value is HelpSessionState.ConfirmGoal)
    }

    @Test fun `자동 녹음 종료도 처리 상태와 예산으로 전환한다`() = runTest {
        val speech = ManualSpeech()
        val session = session(speech)
        session.begin(); session.startVoice(); runCurrent()
        val request = speech.requests.single()
        request.events.emit(SpeechEvent.Ready); runCurrent()
        advanceTimeBy(900); runCurrent()
        request.events.emit(SpeechEvent.Processing); runCurrent()
        assertEquals(0, request.finishes)
        assertTrue((session.state.value as HelpSessionState.Listening).isFinishing)
        advanceTimeBy(900); runCurrent()
        request.events.emit(SpeechEvent.Final("자동 종료 요청")); runCurrent()
        assertTrue(session.state.value is HelpSessionState.ConfirmGoal)
    }

    @Test fun `기본 녹음 제한은 엔진 녹음 상한 30초에서 조금 늦게 온 자동 종료를 받는다`() = runTest {
        val speech = ManualSpeech()
        val session = session(speech, timing = SessionTiming())
        session.begin(); session.startVoice(); runCurrent()
        val request = speech.requests.single()
        request.events.emit(SpeechEvent.Ready); runCurrent()
        advanceTimeBy(30_300); runCurrent() // 마이크 시작·버퍼 지연으로 30초 분량이 조금 늦게 모인다.
        request.events.emit(SpeechEvent.Processing); runCurrent()
        request.events.emit(SpeechEvent.Final("긴 요청")); runCurrent()
        assertTrue(session.state.value is HelpSessionState.ConfirmGoal)
    }

    @Test fun `부분 결과나 반복 Ready는 녹음 제한을 연장하지 않는다`() = runTest {
        val speech = ManualSpeech()
        val session = session(speech)
        session.begin(); session.startVoice(); runCurrent()
        val request = speech.requests.single()
        request.events.emit(SpeechEvent.Ready); runCurrent()
        advanceTimeBy(600); runCurrent()
        request.events.emit(SpeechEvent.Partial("중간 결과"))
        request.events.emit(SpeechEvent.Ready); runCurrent()
        advanceTimeBy(401); runCurrent()
        assertTimeout(session)
    }

    @Test fun `준비 제한이 끝나면 실패하고 늦은 결과를 적용하지 않는다`() = runTest {
        val speech = ManualSpeech()
        val interpreted = mutableListOf<String>()
        val session = session(speech, interpreted)
        session.begin(); session.startVoice(); runCurrent()
        val request = speech.requests.single()
        advanceTimeBy(1_001); runCurrent()
        assertTimeout(session)
        request.events.emit(SpeechEvent.Final("늦은 결과")); runCurrent()
        assertTimeout(session)
        assertTrue(interpreted.isEmpty())
    }

    @Test fun `처리 제한도 별도로 적용하며 반복 Processing으로 연장하지 않는다`() = runTest {
        val speech = ManualSpeech()
        val session = session(speech)
        session.begin(); session.startVoice(); runCurrent()
        val request = speech.requests.single()
        request.events.emit(SpeechEvent.Ready); runCurrent()
        advanceTimeBy(900); runCurrent()
        request.events.emit(SpeechEvent.Processing); runCurrent()
        advanceTimeBy(600); runCurrent()
        request.events.emit(SpeechEvent.Processing); runCurrent()
        advanceTimeBy(401); runCurrent()
        assertTimeout(session)
    }

    @Test fun `취소한 이전 추론을 기다릴 때 종료를 막고 실제 준비 후 새 문장만 적용한다`() = runTest {
        val speech = SerializedSpeech()
        val interpreted = mutableListOf<String>()
        val session = session(speech, interpreted)
        session.begin(); session.startVoice(); runCurrent()
        session.finishVoice(); runCurrent()
        assertTrue((session.state.value as HelpSessionState.Listening).isFinishing)
        session.cancelVoice(); session.startVoice(); runCurrent()
        assertTrue((session.state.value as HelpSessionState.Listening).isPreparing)
        session.finishVoice()
        assertEquals(0, speech.requests[1].finishes)
        assertEquals(listOf(0), speech.recorded)
        speech.releaseOld.complete(Unit); runCurrent()
        assertFalse((session.state.value as HelpSessionState.Listening).isPreparing)
        assertEquals(listOf(0, 1), speech.recorded)
        session.finishVoice(); runCurrent()
        assertEquals(listOf("요청1"), interpreted)
        assertTrue(session.state.value is HelpSessionState.ConfirmGoal)
    }

    @Test fun `준비 대기 중 취소한 요청은 녹음하지 않고 다음 요청을 방해하지 않는다`() = runTest {
        val speech = SerializedSpeech()
        val interpreted = mutableListOf<String>()
        val session = session(speech, interpreted)
        session.begin(); session.startVoice(); runCurrent()
        session.finishVoice(); runCurrent()
        session.cancelVoice(); session.startVoice(); runCurrent()
        session.cancelVoice(); runCurrent()
        speech.releaseOld.complete(Unit); runCurrent()
        assertEquals(listOf(0), speech.recorded)
        assertTrue(session.state.value is HelpSessionState.Input)
        assertTrue(interpreted.isEmpty())
        session.startVoice(); runCurrent(); session.finishVoice(); runCurrent()
        assertEquals(listOf(0, 2), speech.recorded)
        assertEquals(listOf("요청2"), interpreted)
    }

    private fun assertTimeout(session: HelpSessionController) {
        assertEquals(FailureReason.ENGINE_TIMEOUT, (session.state.value as HelpSessionState.Failed).reason)
    }

    private fun TestScope.session(
        speech: SpeechRecognitionEngine,
        interpreted: MutableList<String> = mutableListOf(),
        timing: SessionTiming = this@SessionSpeechLifecycleTest.timing,
    ) =
        HelpSessionController(backgroundScope, speech, object : TripInterpretationEngine {
            override suspend fun interpret(request: TripInterpretationRequest): EngineResult<TripInterpretation> {
                interpreted += request.userText
                return EngineResult.Success(TripInterpretation(TripConditions()))
            }
        }, HelpFlowRules { _, _ -> RuleDecision.Unsupported("미사용") }, object : ScreenGateway {
            override val connected = MutableStateFlow(true)
            override val observation = MutableStateFlow<ScreenObservation?>(null)
            override fun tap(target: TargetRef, observationVersion: Long) = TapResult.FAILED
        }, timing = timing, monotonicMillis = { testScheduler.currentTime })

    private class ManualSpeech : SpeechRecognitionEngine {
        val requests = mutableListOf<Request>()
        override fun start() = Request().also { requests += it }
        class Request : SpeechRecognition {
            override val events = MutableSharedFlow<SpeechEvent>()
            var finishes = 0
            override fun finishSpeaking() { finishes++ }
        }
    }

    /** 실제 JNI 대신 취소에 협조하지 않는 계산을 유지해 mutex 대기 경계를 재현한다. */
    private class SerializedSpeech : SpeechRecognitionEngine {
        private val active = Mutex()
        val releaseOld = CompletableDeferred<Unit>()
        val requests = mutableListOf<Request>()
        val recorded = mutableListOf<Int>()
        override fun start() = Request(requests.size).also { requests += it }
        inner class Request(private val number: Int) : SpeechRecognition {
            var finishes = 0
            private val finished = CompletableDeferred<Unit>()
            override val events: Flow<SpeechEvent> = flow {
                emit(SpeechEvent.Preparing)
                active.withLock {
                    recorded += number
                    emit(SpeechEvent.Ready)
                    finished.await()
                    emit(SpeechEvent.Processing)
                    if (number == 0) withContext(NonCancellable) { releaseOld.await() }
                    currentCoroutineContext().ensureActive()
                    emit(SpeechEvent.Final("요청$number"))
                }
            }
            override fun finishSpeaking() { finishes++; finished.complete(Unit) }
        }
    }
}
