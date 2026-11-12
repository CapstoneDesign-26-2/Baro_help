package com.barohelp.app.dev

import com.barohelp.app.diagnostics.DiagnosticEvent
import com.barohelp.app.diagnostics.SessionDiagnostics
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationEngine
import com.barohelp.app.engine.TripInterpretationRequest
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class TracingTripInterpreterTest {
    private val request = TripInterpretationRequest("서울에서 부산으로 가는 12시 열차", "2026-11-10T10:00:00+09:00")
    private val reply = TripInterpretation(TripConditions("서울", "부산"))

    @Test fun `새 모델 출력이면 백엔드와 길이를 남기고 원문은 스위치를 켠 경우에만 남긴다`() = runTest {
        for (enabled in listOf(false, true)) {
            val events = mutableListOf<DiagnosticEvent>()
            var output: String? = "이전"
            val engine = object : TripInterpretationEngine {
                override suspend fun interpret(request: TripInterpretationRequest): EngineResult<TripInterpretation> {
                    output = "{\"conditions\":{\"departureAfter\":null}}"
                    return EngineResult.Success(reply)
                }
            }
            val traced = TracingTripInterpreter(engine, rawOutput = { output }, backend = { "gpu" })
            traced.diagnostics = SessionDiagnostics({ events += it }, rawTextEnabled = { enabled })
            assertEquals(EngineResult.Success(reply), traced.interpret(request))
            val model = events.single { it.name == "interpret.model" }.fields
            assertEquals("gpu", model["backend"])
            assertEquals(true, model["modelOutput"])
            assertEquals(output!!.length, model["outputChars"])
            assertEquals(if (enabled) output else null, events.singleOrNull { it.name == "raw.interpret.model" }?.fields?.get("output"))
        }
    }

    @Test fun `모델을 부르지 않은 응답은 출력 없음으로 남긴다`() = runTest {
        val events = mutableListOf<DiagnosticEvent>()
        val same = "이전 출력"
        val engine = object : TripInterpretationEngine {
            override suspend fun interpret(request: TripInterpretationRequest) = EngineResult.Success(reply)
        }
        val traced = TracingTripInterpreter(engine, rawOutput = { same }, backend = { "gpu" })
        traced.diagnostics = SessionDiagnostics({ events += it }, rawTextEnabled = { true })
        traced.interpret(request)
        assertEquals(false, events.single { it.name == "interpret.model" }.fields["modelOutput"])
        assertTrue(events.none { it.name.startsWith("raw.") })
    }

    @Test fun `취소는 기록한 뒤 다시 던진다`() = runTest {
        val events = mutableListOf<DiagnosticEvent>()
        val engine = object : TripInterpretationEngine {
            override suspend fun interpret(request: TripInterpretationRequest): EngineResult<TripInterpretation> = awaitCancellation()
        }
        val traced = TracingTripInterpreter(engine, rawOutput = { null }, backend = { null })
        traced.diagnostics = SessionDiagnostics({ events += it })
        val job = launch { traced.interpret(request) }
        runCurrent()
        job.cancel()
        runCurrent()
        assertTrue(job.isCancelled)
        assertEquals("CANCELLED", events.single { it.name == "interpret.model" }.fields["result"])
    }
}
