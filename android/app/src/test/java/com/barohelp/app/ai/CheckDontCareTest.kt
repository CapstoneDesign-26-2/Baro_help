package com.barohelp.app.ai

import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.SeatPosition
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 명시 무관 값(ALL·ANY)을 발화 근거로 확인하는 규칙을 검사한다. 합성 문장만 쓴다. */
class CheckDontCareTest {
    private fun interp(c: TripConditions) = TripInterpretation(c)

    @Test
    fun unmentionedDontCareIsDropped() {
        val r = checkDontCare("서울에서 부산으로 가는 12시 열차", null, interp(TripConditions("서울", "부산", trainType = TrainType.ALL)))
        assertNull(r.conditions.trainType)
        val seats = checkDontCare(
            "서울에서 부산, 환승해도 괜찮아", null,
            interp(TripConditions(cabinClass = CabinClass.ANY, seatPosition = SeatPosition.ANY, seatDirection = SeatDirection.ANY)),
        )
        assertEquals(TripConditions(), seats.conditions)
    }

    @Test
    fun mentionedDontCareIsKept() {
        for ((text, c) in listOf(
            "기차 종류는 아무거나 괜찮아요 서울에서 부산" to TripConditions(trainType = TrainType.ALL),
            "창가든 통로든 상관없어요 서울에서 부산" to TripConditions(seatPosition = SeatPosition.ANY),
            "객실은 어느 거든 돼요" to TripConditions(cabinClass = CabinClass.ANY),
            "방향은 뭐든 좋아요" to TripConditions(seatDirection = SeatDirection.ANY),
        )) {
            val interpretation = interp(c)
            assertSame(text, interpretation, checkDontCare(text, null, interpretation))
        }
    }

    @Test
    fun followUpKeepsPreviousDontCareAndRevertsNewOne() {
        val previous = TripConditions(trainType = TrainType.ALL, seatPosition = SeatPosition.WINDOW)
        val r = checkDontCare(
            "특실로 해줘", previous,
            interp(TripConditions(trainType = TrainType.ALL, seatPosition = SeatPosition.ANY, cabinClass = CabinClass.SPECIAL)),
        )
        assertEquals(TrainType.ALL, r.conditions.trainType)
        assertEquals(SeatPosition.WINDOW, r.conditions.seatPosition)
        assertEquals(CabinClass.SPECIAL, r.conditions.cabinClass)
    }

    @Test
    fun dontCareAppliesOnlyToTheFieldItNames() {
        val r = checkDontCare(
            "창측 내측 아무거나 괜찮아요, 부산에서 서울", null,
            interp(TripConditions("부산", "서울", cabinClass = CabinClass.ANY, seatPosition = SeatPosition.ANY)),
        )
        assertNull(r.conditions.cabinClass)
        assertEquals(SeatPosition.ANY, r.conditions.seatPosition)
    }

    @Test
    fun answeredFieldNeedsNoFieldWord() {
        val interpretation = interp(TripConditions(seatPosition = SeatPosition.ANY))
        assertSame(interpretation, checkDontCare("상관없어요", null, interpretation, answeringField = "seatPosition"))
        assertNull(checkDontCare("상관없어요", null, interpretation, answeringField = "cabinClass").conditions.seatPosition)
    }

    @Test
    fun specificValuesAreUntouched() {
        val interpretation = interp(TripConditions(trainType = TrainType.KTX, cabinClass = CabinClass.STANDARD))
        assertSame(interpretation, checkDontCare("KTX 일반실로", null, interpretation))
    }
}
