package com.barohelp.app.dev

import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretationRequest
import com.barohelp.app.engine.TripTask
import com.barohelp.app.session.TripConditionPolicy
import org.junit.Assert.*
import org.junit.Test

class TestTripRepliesTest {
    private val now = "2026-11-08T10:00:00+09:00"

    @Test fun `정해진 취소 발화에서 결제 전과 결제 후를 구분하고 결제 여부가 모호하면 작업을 비운다`() {
        val examples = mapOf(
            "결제 전 예약을 취소해 줘" to TripTask.CANCEL_RESERVATION,
            "결제한 승차권을 환불하고 싶어요" to TripTask.RETURN_TICKET,
            "결제 전 예약을 취소해줘" to TripTask.CANCEL_RESERVATION,
            "표 취소해 줘" to null,
            "내가 예약한 티켓 확인해줘" to null,
        )
        for ((text, task) in examples) {
            val result = TestTripReplies.next(TripInterpretationRequest(text, now))
            assertEquals(task, result.task)
            assertEquals(TripConditions(), result.conditions)
            assertTrue(result.unresolved.isEmpty())
        }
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
