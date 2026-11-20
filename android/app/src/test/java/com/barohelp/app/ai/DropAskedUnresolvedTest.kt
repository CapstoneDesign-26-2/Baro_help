package com.barohelp.app.ai

import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 앱이 unresolved 항목을 물은 뒤 같은 항목을 다시 묻지 않는 규칙을 검사한다. 합성 값만 쓴다. */
class DropAskedUnresolvedTest {
    private val conditions = TripConditions(
        departureStation = "수원", arrivalStation = "서울", travelDate = "2026-11-22", departureAfter = "16:00",
    )
    private val asked = TripInterpretation(conditions, listOf("그 언제냐"))

    @Test
    fun copiedAskedItemIsDropped() {
        // 답('22일이요')과 상관없이 모델이 이전 항목을 그대로 옮겨 적은 경우
        val answered = TripInterpretation(conditions, listOf("그 언제냐"))
        assertEquals(emptyList<String>(), dropAskedUnresolved(asked, "unresolved", answered).unresolved)
    }

    @Test
    fun newItemIsAskedOnceThenDropped() {
        // 답('모레요, 22일')에서 새 항목이 생기면 한 번은 묻는다
        val first = dropAskedUnresolved(asked, "unresolved", TripInterpretation(conditions, listOf("모레")))
        assertEquals(listOf("모레"), first.unresolved)
        // 그 항목을 물은 뒤 다시 옮겨 적으면 빠진다
        val second = dropAskedUnresolved(first, "unresolved", TripInterpretation(conditions, listOf("모레")))
        assertEquals(emptyList<String>(), second.unresolved)
    }

    @Test
    fun matchesAfterTrimming() {
        val answered = TripInterpretation(conditions, listOf(" 그 언제냐 ", "환승해도 괜찮아"))
        assertEquals(listOf("환승해도 괜찮아"), dropAskedUnresolved(asked, "unresolved", answered).unresolved)
    }

    @Test
    fun otherQuestionsAndFirstRequestsAreUnchanged() {
        val answered = TripInterpretation(conditions, listOf("그 언제냐"))
        assertSame(answered, dropAskedUnresolved(asked, "passengers", answered))
        assertSame(answered, dropAskedUnresolved(asked, null, answered))
        assertSame(answered, dropAskedUnresolved(null, "unresolved", answered))
    }
}
