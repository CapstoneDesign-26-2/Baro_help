package com.barohelp.app.dev

import com.barohelp.app.DevScenario
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.SpeechEvent
import com.barohelp.app.engine.SpeechRecognition
import com.barohelp.app.engine.SpeechRecognitionEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull

/** 실제 인식·추론이 아니다. 시나리오에 따른 성공·실패·지연 재현만 담당한다. */
private const val BASE_DELAY_MILLIS = 400L
private const val SCENARIO_DELAY_MILLIS = 3_000L

internal suspend fun applyScenarioDelay(scenario: DevScenario) {
    when (scenario) {
        DevScenario.DELAY -> delay(SCENARIO_DELAY_MILLIS)
        // 세션의 시간 제한이 끝낼 때까지 응답하지 않는다.
        DevScenario.TIMEOUT -> awaitCancellation()
        else -> delay(BASE_DELAY_MILLIS)
    }
}

class FakeSpeechRecognitionEngine(
    private val scenario: StateFlow<DevScenario>,
) : SpeechRecognitionEngine {
    override fun start(): SpeechRecognition = object : SpeechRecognition {
        private val finished = CompletableDeferred<Unit>()

        override val events: Flow<SpeechEvent> = flow {
            val current = scenario.value
            if (current == DevScenario.FAILURE) {
                delay(BASE_DELAY_MILLIS)
                emit(SpeechEvent.Failed(EngineError.FAILED))
                return@flow
            }
            if (current == DevScenario.TIMEOUT) awaitCancellation()
            emit(SpeechEvent.Ready)
            val words = FIXED_SENTENCE.split(' ')
            for (index in words.indices) {
                if (withTimeoutOrNull(WORD_DELAY_MILLIS) { finished.await() } != null) break
                emit(SpeechEvent.Partial(words.take(index + 1).joinToString(" ")))
            }
            emit(SpeechEvent.Processing)
            emit(SpeechEvent.Final(FIXED_SENTENCE))
        }

        override fun finishSpeaking() {
            finished.complete(Unit)
        }
    }

    companion object {
        const val FIXED_SENTENCE = "부산 가는 표 찾아 줘"
        private const val WORD_DELAY_MILLIS = 450L
    }
}
