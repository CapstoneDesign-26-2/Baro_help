package com.barohelp.app.dev

import com.barohelp.app.DevScenario
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.OcrEngine
import com.barohelp.app.engine.OcrLine
import com.barohelp.app.engine.OcrRequest
import com.barohelp.app.engine.OcrResult
import com.barohelp.app.engine.SpeechOutputEngine
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationEngine
import com.barohelp.app.engine.TripInterpretationRequest
import kotlinx.coroutines.flow.StateFlow

/** 입력을 해석하지 않고 지정한 결과만 반환한다. 기본 응답은 전부 미지정이다. */
class FakeTripInterpretationEngine(
    private val scenario: StateFlow<DevScenario>,
    private val reply: TripInterpretation = TripInterpretation(TripConditions()),
    private val replyForRequest: ((TripInterpretationRequest) -> TripInterpretation)? = null,
) : TripInterpretationEngine {
    override suspend fun interpret(request: TripInterpretationRequest): EngineResult<TripInterpretation> {
        val current = scenario.value
        applyScenarioDelay(current)
        if (current == DevScenario.FAILURE) return EngineResult.Failure(EngineError.FAILED)
        val selected = replyForRequest?.invoke(request) ?: reply
        return EngineResult.Success(
            if (current == DevScenario.UNSUPPORTED) {
                selected.copy(unresolved = selected.unresolved + "대체 응답: 지원 범위 확인이 필요한 요청")
            } else selected,
        )
    }
}

/** 이미지를 인식하지 않는다. 테스트가 지정한 줄과 입력 frameId만 반환한다. */
class FakeOcrEngine(
    private val scenario: StateFlow<DevScenario>,
    private val lines: List<OcrLine> = emptyList(),
) : OcrEngine {
    override suspend fun recognize(request: OcrRequest): EngineResult<OcrResult> {
        val current = scenario.value
        applyScenarioDelay(current)
        return when (current) {
            DevScenario.FAILURE -> EngineResult.Failure(EngineError.FAILED)
            DevScenario.UNSUPPORTED -> EngineResult.Failure(EngineError.NOT_AVAILABLE)
            else -> EngineResult.Success(OcrResult(request.frameId, lines))
        }
    }
}

/** 소리를 재생하지 않는다. 완료 지연·실패·취소만 재현한다. */
class FakeSpeechOutputEngine(
    private val scenario: StateFlow<DevScenario>,
) : SpeechOutputEngine {
    override suspend fun speak(text: String): EngineResult<Unit> {
        val current = scenario.value
        applyScenarioDelay(current)
        return when (current) {
            DevScenario.FAILURE -> EngineResult.Failure(EngineError.FAILED)
            DevScenario.UNSUPPORTED -> EngineResult.Failure(EngineError.NOT_AVAILABLE)
            else -> EngineResult.Success(Unit)
        }
    }
}
