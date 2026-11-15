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
    fun unchangedInterpretationIsReturnedAsIs() {
        val interpretation = dated("2026-11-15")
        assertSame(interpretation, checkTravelDate("11월 15일", reference, null, interpretation))
        val noDate = dated(null)
        assertSame(noDate, checkTravelDate("서울에서 부산", reference, null, noDate))
    }
}
