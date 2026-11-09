package com.barohelp.app.dev

import com.barohelp.app.engine.TripInterpretationRequest
import com.barohelp.app.session.TripConditionPolicy
import org.junit.Assert.*
import org.junit.Test

class TestTripRepliesTest {
    private val now = "2026-11-08T10:00:00+09:00"

    @Test fun `날짜 미정 표식이면 날짜를 비워 앱이 날짜를 묻고 답변 표대로 채운다`() {
        val first = TestTripReplies.next(TripInterpretationRequest("nodate busan", now))
        assertNull(first.conditions.travelDate)
        assertEquals("travelDate", TripConditionPolicy.question(first, 0L)?.field)
        val answered = TestTripReplies.next(TripInterpretationRequest("모레", now, first, "travelDate"))
        assertEquals("2026-11-10", answered.conditions.travelDate)
        assertEquals("2026-11-09", TestTripReplies.next(TripInterpretationRequest("busan", now)).conditions.travelDate)
    }
}
