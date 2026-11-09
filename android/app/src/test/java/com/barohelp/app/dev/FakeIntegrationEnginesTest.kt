@file:OptIn(ExperimentalCoroutinesApi::class)

package com.barohelp.app.dev

import com.barohelp.app.DevScenario
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeIntegrationEnginesTest {
    private val scenario = MutableStateFlow(DevScenario.SUCCESS)
    private val request = TripInterpretationRequest("부산 표", "2026-11-04T09:00:00+09:00")

    @Test
    fun `대체 해석은 미지정 값을 임의로 채우거나 입력을 실제 해석하지 않는다`() = runTest {
        val engine = FakeTripInterpretationEngine(scenario)
        val expected = EngineResult.Success(TripInterpretation(TripConditions()))
        assertEquals(expected, engine.interpret(request))
        assertEquals(expected, engine.interpret(request.copy(userText = "내일 어른 한 명 아무 때나")))
    }

    @Test
    fun `지정 응답은 원래 시간 무관과 미지정 조건과 미해결 표현을 보존한다`() = runTest {
        val reply = TripInterpretation(
            conditions = TripConditions(departureAfter = "00:00", seatDirection = SeatDirection.ANY),
            unresolved = listOf("10호차 9B"),
        )
        val engine = FakeTripInterpretationEngine(scenario, reply)
        // 기준 시각이 더 늦어도 앱의 실제 조회 시각으로 바꿔 반환하지 않는다.
        assertEquals(
            EngineResult.Success(reply),
            engine.interpret(request.copy(referenceDateTime = "2026-11-04T13:20:00+09:00")),
        )
    }

    @Test
    fun `처리 실패와 해석은 됐지만 미해결인 요청을 구분한다`() = runTest {
        val engine = FakeTripInterpretationEngine(scenario)
        scenario.value = DevScenario.FAILURE
        assertEquals(EngineResult.Failure(EngineError.FAILED), engine.interpret(request))
        scenario.value = DevScenario.UNSUPPORTED
        val result = engine.interpret(request) as EngineResult.Success
        assertTrue(result.value.unresolved.isNotEmpty())
    }

    @Test
    fun `지연 해석은 완료 전 결과를 반환하지 않는다`() = runTest {
        scenario.value = DevScenario.DELAY
        val engine = FakeTripInterpretationEngine(scenario)
        val started = currentTime
        engine.interpret(request)
        assertEquals(3_000L, currentTime - started)
    }

    @Test
    fun `중단한 해석은 늦은 결과나 실패값을 반환하지 않는다`() = runTest {
        scenario.value = DevScenario.DELAY
        val engine = FakeTripInterpretationEngine(scenario)
        var result: EngineResult<TripInterpretation>? = null
        val job = launch { result = engine.interpret(request) }
        runCurrent()
        job.cancel()
        job.join()
        advanceTimeBy(4_000)
        assertTrue(job.isCancelled)
        assertNull(result)

        scenario.value = DevScenario.SUCCESS
        assertTrue(engine.interpret(request) is EngineResult.Success)
    }

    @Test
    fun `시간 초과 대체 해석은 호출자의 취소로 끝난다`() = runTest {
        scenario.value = DevScenario.TIMEOUT
        assertNull(withTimeoutOrNull(1_000) { FakeTripInterpretationEngine(scenario).interpret(request) })
    }

    @Test
    fun `대체 발화는 지연이 끝나야 완료를 반환한다`() = runTest {
        scenario.value = DevScenario.DELAY
        var result: EngineResult<Unit>? = null
        val job = launch { result = FakeSpeechOutputEngine(scenario).speak("창가 좌석을 눌러 주세요") }
        runCurrent()
        advanceTimeBy(2_999)
        assertNull(result)
        assertTrue(job.isActive)
        advanceTimeBy(1)
        runCurrent()
        job.join()
        assertEquals(EngineResult.Success(Unit), result)
    }

    @Test
    fun `대체 발화 취소는 완료나 실패로 바꾸지 않는다`() = runTest {
        scenario.value = DevScenario.TIMEOUT
        var result: EngineResult<Unit>? = null
        val job = launch { result = FakeSpeechOutputEngine(scenario).speak("이전 안내") }
        runCurrent()
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        assertNull(result)
    }

    @Test
    fun `대체 발화는 처리 실패와 사용할 수 없음을 구분한다`() = runTest {
        val engine = FakeSpeechOutputEngine(scenario)
        scenario.value = DevScenario.FAILURE
        assertEquals(EngineResult.Failure(EngineError.FAILED), engine.speak("안내"))
        scenario.value = DevScenario.UNSUPPORTED
        assertEquals(EngineResult.Failure(EngineError.NOT_AVAILABLE), engine.speak("안내"))
    }
}
