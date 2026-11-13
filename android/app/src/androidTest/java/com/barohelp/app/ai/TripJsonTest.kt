package com.barohelp.app.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationRequest
import com.barohelp.app.session.TripConditionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 모델 없이 출력 파싱만 검사한다. org.json이 JVM 단위 테스트에서는 스텁이라 기기에서 실행한다. */
@RunWith(AndroidJUnit4::class)
class TripJsonTest {

    @Test
    fun fixedTimeOptionsAreOnlyUsedForMatchingQuestion() {
        val previous = TripInterpretation(TripConditions(departureStation = "울산", arrivalStation = "부산"))
        fun request(text: String, field: String?) = TripInterpretationRequest(text, "2026-11-09T18:00:00+09:00", previous, field)
        val nine = TripJson.fixedTimeAnswer(request("09:00 이후", "departureAfter"))
        assertEquals(previous.copy(conditions = previous.conditions.copy(departureAfter = "09:00")), nine)
        assertEquals("00:00", TripJson.fixedTimeAnswer(request("시간은 상관없어요", "departureAfter"))?.conditions?.departureAfter)
        assertNull(TripJson.fixedTimeAnswer(request("10시 이후", "departureAfter")))
        assertNull(TripJson.fixedTimeAnswer(request("09:00 이후", "travelDate")))
        assertNull(TripJson.fixedTimeAnswer(TripInterpretationRequest("09:00 이후", "2026-11-09T18:00:00+09:00", null, "departureAfter")))
    }

    @Test
    fun parsesCodeBlockAndMissingKeys() {
        val r = TripJson.parse(
            "```json\n{\"conditions\":{\"departureStation\":\"서울\",\"arrivalStation\":\"부산\",\"trainType\":\"KTX\"},\"unresolved\":[]}\n```",
        )!!
        assertEquals("서울", r.conditions.departureStation)
        assertEquals("부산", r.conditions.arrivalStation)
        assertEquals(TrainType.KTX, r.conditions.trainType)
        assertNull(r.conditions.travelDate)
        assertNull(r.conditions.passengers)
    }

    @Test
    fun acceptsConditionKeysWrittenOutsideConditions() {
        val r = TripJson.parse(
            "{\"conditions\":{\"departureStation\":\"대전\",\"arrivalStation\":\"부산\"},\"travelDate\":\"2026-11-14\",\"trainType\":\"ALL\"}",
        )!!
        assertEquals("대전", r.conditions.departureStation)
        assertEquals("2026-11-14", r.conditions.travelDate)
        assertEquals(TrainType.ALL, r.conditions.trainType)
        val inner = TripJson.parse("{\"conditions\":{\"arrivalStation\":\"부산\"},\"arrivalStation\":\"대구\"}")!!
        assertEquals("부산", inner.conditions.arrivalStation)
    }

    @Test
    fun repairsBareTimeAndTrailingComma() {
        val r = TripJson.parse("{\"conditions\":{\"departureAfter\": 14:00,},\"unresolved\":[\"두 명\",]}")!!
        assertEquals("14:00", r.conditions.departureAfter)
        assertEquals(listOf("두 명"), r.unresolved)
    }

    @Test
    fun departureTimeWithSecondsKeepsHourAndMinute() {
        fun time(value: String) = TripJson.parse("""{"conditions":{"departureAfter":"$value"},"unresolved":[]}""")!!.conditions.departureAfter
        assertEquals("12:00", time("12:00:00"))
        assertEquals("09:30", time("09:30"))
        assertNull(time("12:00:60"))
        assertNull(time("24:00:00"))
    }

    @Test
    fun malformedValuesBecomeNull() {
        val r = TripJson.parse(
            "{\"conditions\":{\"passengers\":\"adult\",\"travelDate\":\"내일\",\"departureAfter\":\"2시\",\"cabinClass\":\"VIP\"},\"unresolved\":\"환승\"}",
        )!!
        assertNull(r.conditions.passengers)
        assertNull(r.conditions.travelDate)
        assertNull(r.conditions.departureAfter)
        assertNull(r.conditions.cabinClass)
        assertEquals(listOf("환승", "객실 등급"), r.unresolved)
    }

    @Test
    fun invalidSelectionDoesNotBecomeMissingDefault() {
        for ((field, label) in listOf(
            "trainType" to "열차 종류", "cabinClass" to "객실 등급",
            "seatPosition" to "좌석 위치", "seatDirection" to "좌석 방향",
        )) {
            val r = TripJson.parse("""{"conditions":{"departureStation":"서울","arrivalStation":"부산","travelDate":"2026-11-10","departureAfter":"09:00","passengers":{"adult":1},"$field":"UNKNOWN"},"unresolved":[]}""")!!
            assertEquals(listOf(label), r.unresolved)
            assertEquals("unresolved", TripConditionPolicy.question(r, 0L)?.field)
        }
    }

    @Test
    fun passengerNumbersMustBeActualIntegers() {
        fun count(value: String) = TripJson.parse("""{"conditions":{"passengers":{"adult":$value}},"unresolved":[]}""")!!.conditions.passengers
        assertNull(count("1.9"))
        assertNull(count("\"1\""))
        assertNull(count("2147483648"))
        assertNull(count("null"))
        assertEquals(PassengerCounts(adult = 1), count("1"))
    }

    @Test
    fun passengersPartialKeysAndAllZero() {
        val partial = TripJson.parse("{\"conditions\":{\"passengers\":{\"senior\":2}},\"unresolved\":[]}")!!
        assertEquals(PassengerCounts(senior = 2), partial.conditions.passengers)
        val zero = TripJson.parse("{\"conditions\":{\"passengers\":{\"adult\":0}},\"unresolved\":[]}")!!
        assertNull(zero.conditions.passengers)
    }

    @Test
    fun topLevelConditionsAccepted() {
        assertEquals("대전", TripJson.parse("{\"departureStation\":\"대전\"}")!!.conditions.departureStation)
    }

    @Test
    fun dateGuideUsesMondayWeeks() {
        val g = TripJson.dateGuide("2026-11-10T10:00:00+09:00")!!
        assertTrue(g.startsWith("오늘 2026-11-10(화), 내일 2026-11-11(수), 모레 2026-11-12(목)"))
        assertTrue("이번 주 금요일 2026-11-13(금)" in g)
        assertTrue("이번 주 일요일 2026-11-15(일)" in g)
        assertTrue("다음 주 월요일 2026-11-16(월)" in g)
        assertNull(TripJson.dateGuide("내일"))
    }

    @Test
    fun notJsonReturnsNull() {
        assertNull(TripJson.parse("죄송합니다"))
        assertNull(TripJson.parse("{망가진"))
    }
}
