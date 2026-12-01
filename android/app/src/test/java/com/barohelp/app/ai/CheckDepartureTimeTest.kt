package com.barohelp.app.ai

import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 해석의 출발 시각을 발화 근거로 확인하는 규칙을 검사한다. 합성 문장만 쓴다. */
class CheckDepartureTimeTest {
    private fun timed(time: String?, unresolved: List<String> = emptyList()) =
        TripInterpretation(TripConditions("서울", "부산", departureAfter = time), unresolved)

    private fun time(text: String, model: String? = null, previous: String? = null) =
        checkDepartureTime(text, previous, timed(model)).conditions.departureAfter

    @Test
    fun lowerBoundIsComputedByCode() {
        assertEquals("18:00", time("서울에서 부산 6시 열차", model = "10:00"))
        assertEquals("12:00", time("서울에서 부산으로 가는 12시 열차"))
        assertEquals("12:00", time("12시요", model = "12:00"))
        assertEquals("15:00", time("내일 3시 기차로 대전에서 서울"))
        assertEquals("08:00", time("부산에서 서울 아침 8시 거"))
        assertEquals("16:00", time("오후 4시 이후로", model = "14:00", previous = "14:00"))
        assertEquals("14:00", time("오후 2시 이후면 돼요"))
        assertEquals("09:30", time("11월 15일 9시 반 이후 동대구에서 서울"))
        assertEquals("10:00", time("이번 주 금요일 오전 10시 이후 서울에서 강릉"))
        assertEquals("18:00", time("오늘 저녁 6시 이후 대전에서 서울"))
        assertEquals("21:30", time("밤 9시 30분 이후"))
        assertEquals("12:00", time("열두 시 기차"))
        assertEquals("15:00", time("세 시 열차요"))
    }

    @Test
    fun ambiguousClockIsLeftToModel() {
        val interpretation = timed("00:00")
        assertSame(interpretation, checkDepartureTime("오전 12시 이후", null, interpretation))
        val twoTimes = timed("13:00")
        assertSame(twoTimes, checkDepartureTime("1시에서 2시 사이", null, twoTimes))
    }

    @Test
    fun replacedTimeUsesTheNewOne() {
        assertEquals("14:00", time("1시 기차 말고 2시", model = "13:00"))
        assertEquals("17:00", time("3시 말고 5시 이후로 바꿔 주세요", model = "15:00", previous = "15:00"))
    }

    @Test
    fun noonIsTwelve() {
        assertEquals("12:00", time("내일 정오 이후로 영등포에서 대전", model = "12:00"))
        val r = checkDepartureTime("정오쯤", null, timed(null))
        assertNull(r.conditions.departureAfter)
        assertEquals(listOf("12시쯤"), r.unresolved)
    }

    @Test
    fun notLowerBoundGoesToUnresolved() {
        val r = checkDepartureTime("내일 오후 3시 전에 서울에서 부산", "14:00", timed("15:00"))
        assertNull(r.conditions.departureAfter)
        assertEquals(listOf("오후 3시 전"), r.unresolved)
        val kept = checkDepartureTime("12시쯤", null, timed(null, listOf("12시쯤")))
        assertEquals(listOf("12시쯤"), kept.unresolved)
    }

    @Test
    fun dontCareIsMidnight() {
        assertEquals("00:00", time("시간은 상관없어", previous = null))
        assertEquals("00:00", time("내일 서울에서 부산, 시간은 상관없어요"))
        assertEquals("00:00", time("아무 때나 괜찮아요", model = "09:00"))
        assertEquals("00:00", time("몇 시든 괜찮아요", model = "00:00"))
        // 00:00으로 정했으면 시간 무관 표현을 unresolved에 남기지 않는다
        assertEquals(emptyList<String>(), checkDepartureTime("시간은 언제든 좋아요 모레", null, timed("00:00", listOf("시간은 언제든 좋아요"))).unresolved)
        assertNull(time("창가든 통로든 상관없어요 서울에서 부산"))
        assertNull(time("기차 종류는 아무거나 괜찮아요"))
    }

    @Test
    fun unmentionedTimeFromModelIsReverted() {
        assertNull(time("네 시흥에서 부산 가요", model = "15:00"))
        assertNull(time("네, 시흥에서 부산 가요", model = "16:00"))
        assertNull(time("네 시청역 근처에서 출발해요", model = "16:00"))
        assertEquals("14:00", time("특실로 해줘", model = "10:00", previous = "14:00"))
        assertEquals("14:00", time("아니 부산 말고 대구로", model = "14:00", previous = "14:00"))
    }

    @Test
    fun resolvedTimeClearsTimeQuestions() {
        val answered = checkDepartureTime("12시 이후", null, timed(null, listOf("12시")))
        assertEquals("12:00", answered.conditions.departureAfter)
        assertEquals(emptyList<String>(), answered.unresolved)
        val vague = checkDepartureTime("오후 2시 이후면 돼요", null, timed(null, listOf("오후쯤", "두 명")))
        assertEquals(listOf("두 명"), vague.unresolved)
    }
}
