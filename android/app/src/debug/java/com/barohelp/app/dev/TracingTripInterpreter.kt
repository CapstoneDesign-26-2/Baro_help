package com.barohelp.app.dev

import com.barohelp.app.diagnostics.SessionDiagnostics
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationEngine
import com.barohelp.app.engine.TripInterpretationRequest
import kotlin.coroutines.cancellation.CancellationException

/**
 * debug 전용: 요청 해석 엔진을 감싸 모델 백엔드·출력 길이를 진단에 남기고, 원문 기록을 켠 동안에는 모델 원문도 남긴다.
 * 엔진 내부(ai/)는 바꾸지 않고 엔진이 공개한 값([rawOutput]·[backend])만 읽는다. 해석 결과는 그대로 돌려준다.
 * [rawOutput]이 같은 객체로 남아 있으면 이번 요청에서 모델을 호출하지 않은 것(고정 선택지·실패 등)으로 본다.
 */
class TracingTripInterpreter(
    private val delegate: TripInterpretationEngine,
    private val rawOutput: () -> String?,
    private val backend: () -> String?,
) : TripInterpretationEngine, AutoCloseable {
    /** 앱 구성이 진단 허브를 만든 뒤 연결한다. 연결 전 요청은 기록하지 않는다. */
    @Volatile
    var diagnostics: SessionDiagnostics? = null

    override suspend fun interpret(request: TripInterpretationRequest): EngineResult<TripInterpretation> {
        val before = rawOutput()
        val result = try {
            delegate.interpret(request)
        } catch (e: CancellationException) {
            diagnostics?.event("interpret.model", "backend" to backend(), "result" to "CANCELLED")
            throw e
        }
        val output = rawOutput().takeIf { it !== before }
        diagnostics?.event("interpret.model", "backend" to backend(), "modelOutput" to (output != null), "outputChars" to output?.length)
        if (output != null) diagnostics?.rawText("interpret.model", "output" to output)
        return result
    }

    override fun close() {
        (delegate as? AutoCloseable)?.close()
    }
}
