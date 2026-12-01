package com.barohelp.app.ai

import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 해석의 날짜를 발화 근거로 확인하는 규칙을 검사한다. 기준 시각은 2026-11-10(화) 10:00, 합성 문장만 쓴다. */
class CheckTravelDateTest {
    private val reference = "2026-11-10T10:00:00+09:00"

    private fun dated(date: String?) = TripInterpretation(TripConditions("서울", "부산", travelDate = date))

    private fun check(text: String, model: String?, previous: String? = null) =
        checkTravelDate(text, reference, previous, dated(model)).conditions.travelDate

    @Test
    fun unmentionedDateFilledByModelIsDropped() {
        assertNull(check("새마을호 타고 대전에서 서울", "2026-11-10"))
        assertNull(check("부산에서 서울 아침 8시 거", "2026-11-10"))
        assertNull(check("일반실 통로 쪽으로 서울에서 대구", "2026-11-10"))
        assertNull(check("할머니 보낼 표 끊어줘", "2026-11-11"))
    }

    @Test
    fun unmentionedDateInFollowUpKeepsPreviousDate() {
        assertEquals("2026-11-11", check("특실로 해줘", "2026-11-10", previous = "2026-11-11"))
        assertEquals("2026-11-11", check("아니 부산 말고 대구로", null, previous = "2026-11-11"))
    }

    @Test
    fun singleRelativeWordIsComputedFromReference() {
        assertEquals("2026-11-11", check("내일이요", null))
        assertEquals("2026-11-11", check("내일이요", "2026-11-12"))
        assertEquals("2026-11-11", check("낼 부산서 서울 올라가는 거", null))
        assertEquals("2026-11-12", check("날짜를 모레로 바꿔줘", "2006-112", previous = "2026-11-11"))
        assertEquals("2026-11-10", check("오늘 저녁 6시 이후 대전에서 서울", "2026-11-11"))
        assertEquals("2026-11-13", check("글피에 가요", null))
    }

    @Test
    fun relativeWordCrossesMonthEnd() {
        val interpretation = dated(null)
        val result = checkTravelDate("내일이요", "2026-11-30T21:00:00+09:00", null, interpretation)
        assertEquals("2026-12-01", result.conditions.travelDate)
    }

    @Test
    fun otherDateExpressionsKeepModelValue() {
        assertEquals("2026-11-16", check("다음 주 월요일 부산에서 서울", "2026-11-16"))
        assertEquals("2026-11-13", check("이번 주 금요일 서울에서 강릉", "2026-11-13"))
        assertEquals("2026-11-15", check("11월 15일 동대구에서 서울", "2026-11-15"))
        assertEquals("2026-11-12", check("내일모레 가요", "2026-11-12"))
        assertEquals("2026-11-11", check("오늘 말고 내일", "2026-11-11"))
    }

    @Test
    fun weekdayIsComputedFromReference() {
        // 기준 2026-11-10(화), 주는 월요일 시작
        assertEquals("2026-11-14", check("이번 주 토요일 대전에서 부산 가는 기차", null))
        assertEquals("2026-11-16", check("다음 주 월요일 부산에서 서울", "2026-11-17"))
        assertEquals("2026-11-17", check("담주 화요일", null))
        assertEquals("2026-11-24", check("다다음 주 화요일 서울에서 여천", "2026-11-17"))
        assertEquals("2026-11-13", check("금요일에 가요", null))
        assertEquals("2026-11-16", check("월요일 출발", null))
        // 이번 주의 지난 요일, 오늘과 같은 요일, 지난주는 계산하지 않는다
        assertEquals("2026-11-09", check("이번 주 월요일", "2026-11-09"))
        assertEquals("2026-11-17", check("화요일에요", "2026-11-17"))
        assertNull(check("지난주 금요일", null))
    }

    @Test
    fun replacedDateUsesTheNewOne() {
        assertEquals("2026-11-13", check("출발 날짜를 모레 말고 글피로", "2026-11-12", previous = "2026-11-11"))
        assertEquals("2026-11-16", check("금요일 말고 월요일로요", "2026-11-13"))
    }

    @Test
    fun misheardMoreIsDayAfterTomorrow() {
        assertEquals("2026-11-12", check("모래 대구서 서울", null))
        assertEquals("2026-11-12", check("모래요", null))
    }

    @Test
    fun numberedDateIsComputedEvenWhenModelOmitsIt() {
        assertEquals("2026-11-22", check("22일 수원역에서 서울 가고싶어", null))
        assertEquals("2026-11-10", check("10일 출발", null))
        assertEquals("2026-12-05", check("5일에 가요", null))
        assertEquals("2026-12-03", check("12월 3일 부산에서 서울", null))
        assertEquals("2027-01-05", check("1월 5일", null))
        assertEquals("2026-11-15", check("11월 15일", "2026-11-16"))
        assertEquals("2026-11-22", check("22일이요", "2026-11-12", previous = "2026-11-12"))
    }

    @Test
    fun stationNameAfterNumberedDateIsNotADuration() {
        // 2026-11-23 SM-X520: '10일 전주에서'의 '전'(전주역)을 '3일 전' 같은 기간으로 오인해 계산을 건너뛰었다.
        assertEquals("2026-12-10", check("12월 10일 전주에서 울산 오후 1시 이후", null))
        assertEquals("2026-11-22", check("22일 전주 가요", null))
        assertEquals("2026-11-12", check("12일 후포에서 출발", null))
        assertNull(check("3일 전에 갈게요", null))
        assertNull(check("3일 후에 출발", null))
        assertNull(check("2일간 여행", null))
    }

    @Test
    fun numberedDateCrossesYearEnd() {
        val result = checkTravelDate("3일이요", "2026-12-20T09:00:00+09:00", null, dated(null))
        assertEquals("2027-01-03", result.conditions.travelDate)
    }

    @Test
    fun durationsRelativeMonthsAndImpossibleDatesKeepModelValue() {
        assertNull(check("3일 뒤에 가요", null))
        assertEquals("2026-11-13", check("3일 후 출발", "2026-11-13"))
        assertEquals("2026-12-25", check("다음 달 25일", "2026-12-25"))
        assertNull(check("31일 출발", null))
        assertNull(check("13월 2일", null))
        assertEquals("2026-11-22", check("내일 말고 22일", "2026-11-22"))
        assertEquals("2026-11-22", check("22일 일요일", "2026-11-22"))
    }

    @Test
    fun settledDateRemovesDateOnlyUnresolvedItems() {
        val result = checkTravelDate(
            "내일 서울에서 부산 3시 전에", reference, null,
            TripInterpretation(TripConditions("서울", "부산"), listOf("내일", "3시 전")),
        )
        assertEquals("2026-11-11", result.conditions.travelDate)
        assertEquals(listOf("3시 전"), result.unresolved)
        val mixed = TripInterpretation(TripConditions("서울", "부산", travelDate = "2026-11-12"), listOf("내일 말고 모레"))
        assertSame(mixed, checkTravelDate("내일 말고 모레", reference, null, mixed))
        val unsettled = TripInterpretation(TripConditions("서울", "부산"), listOf("다음 달 아무 때나"))
        assertSame(unsettled, checkTravelDate("다음 달 아무 때나", reference, null, unsettled))
        val modelDated = TripInterpretation(TripConditions("서울", "부산", travelDate = "2026-11-16"), listOf("다음 주"))
        assertSame(modelDated, checkTravelDate("다음 주에 가요", reference, null, modelDated))
    }

    @Test
    fun unchangedInterpretationIsReturnedAsIs() {
        val interpretation = dated("2026-11-15")
        assertSame(interpretation, checkTravelDate("11월 15일", reference, null, interpretation))
        val noDate = dated(null)
        assertSame(noDate, checkTravelDate("서울에서 부산", reference, null, noDate))
    }
}
