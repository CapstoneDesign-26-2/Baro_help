package com.barohelp.app.dev

import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretationRequest
import com.barohelp.app.engine.TripTask
import com.barohelp.app.session.TripConditionPolicy
import org.junit.Assert.*
import org.junit.Test

class TestTripRepliesTest {
    private val now = "2026-11-08T10:00:00+09:00"

    @Test fun `결제 전 예약 취소 예시는 예매 조건을 채우지 않고 지원 밖으로 응답한다`() {
        val result = TestTripReplies.next(TripInterpretationRequest("결제 전 예약을 취소해 줘", now))
        assertEquals(TripTask.UNSUPPORTED, result.task)
        assertEquals(TripConditions(), result.conditions)
        assertTrue(result.unresolved.isEmpty())
    }

    @Test fun `날짜 미정 표식이면 날짜를 비워 화면에서 고르게 하고 답변 표대로 채운다`() {
        val first = TestTripReplies.next(TripInterpretationRequest("nodate busan", now))
        assertNull(first.conditions.travelDate)
        assertNotEquals("travelDate", TripConditionPolicy.question(first, 0L)?.field)
        assertTrue(TripConditionPolicy.picksScheduleOnScreen(first.conditions))
        val answered = TestTripReplies.next(TripInterpretationRequest("모레", now, first, "travelDate"))
        assertEquals("2026-11-10", answered.conditions.travelDate)
        assertEquals("2026-11-09", TestTripReplies.next(TripInterpretationRequest("busan", now)).conditions.travelDate)
    }
}
