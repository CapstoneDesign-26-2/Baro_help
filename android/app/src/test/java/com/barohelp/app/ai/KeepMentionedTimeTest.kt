package com.barohelp.app.ai

import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 모델이 시각을 빠뜨렸을 때 원문 시각 표현을 unresolved로 남기는지 검사한다. 합성 문장만 쓴다. */
class KeepMentionedTimeTest {
    private val dropped = TripInterpretation(TripConditions(departureStation = "서울", arrivalStation = "부산"))

    @Test
    fun droppedClockTimeGoesToUnresolved() {
        assertEquals(listOf("12시"), keepMentionedTime("서울에서 부산으로 가는 12시 열차", dropped).unresolved)
        assertEquals(listOf("오후 3시 반"), keepMentionedTime("내일 오후 3시 반 기차", dropped).unresolved)
        assertEquals(listOf("열두 시"), keepMentionedTime("열두 시 열차요", dropped).unresolved)
        assertEquals(listOf("9시 30분"), keepMentionedTime("9시 30분 이후로", dropped).unresolved)
        assertEquals(listOf("12시"), keepMentionedTime("12시요", dropped).unresolved)
    }

    @Test
    fun keptWhenTimeAlreadyCaptured() {
        val withTime = dropped.copy(conditions = dropped.conditions.copy(departureAfter = "12:00"))
        assertSame(withTime, keepMentionedTime("12시 열차", withTime))
        val inUnresolved = dropped.copy(unresolved = listOf("오후 3시 전에"))
        assertSame(inUnresolved, keepMentionedTime("오후 3시 전에 서울에서 부산", inUnresolved))
    }

    @Test
    fun noClockTimeNoChange() {
        for (text in listOf(
            "시간은 상관없어", "네 시간 걸려도 돼요", "다시 할게요", "10호차 9B 자리로", "KTX 101번 열차", "서울에서 부산",
            "네 시흥에서 부산 가요", "네 시청역 근처에서 출발해요", "한 시민인데요 서울에서 부산", "네 시도해 볼게요",
        )) {
            assertSame(text, dropped, keepMentionedTime(text, dropped))
        }
    }

    @Test
    fun otherUnresolvedIsPreserved() {
        val r = keepMentionedTime("두 명이요 3시 열차", dropped.copy(unresolved = listOf("두 명")))
        assertEquals(listOf("두 명", "3시"), r.unresolved)
    }
}
