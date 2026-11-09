package com.barohelp.app.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun repairsBareTimeAndTrailingComma() {
        val r = TripJson.parse("{\"conditions\":{\"departureAfter\": 14:00,},\"unresolved\":[\"두 명\",]}")!!
        assertEquals("14:00", r.conditions.departureAfter)
        assertEquals(listOf("두 명"), r.unresolved)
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
        assertEquals(listOf("환승"), r.unresolved)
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
    fun notJsonReturnsNull() {
        assertNull(TripJson.parse("죄송합니다"))
        assertNull(TripJson.parse("{망가진"))
    }
}
