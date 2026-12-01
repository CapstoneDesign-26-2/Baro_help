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

/** 열차·객실·좌석의 구체 값을 발화 근거로 확인하는 규칙을 검사한다. 합성 문장만 쓴다. */
class CheckChoicesTest {
    private fun interp(c: TripConditions) = TripInterpretation(c)

    @Test
    fun groundedValuesAreKept() {
        for ((text, c) in listOf(
            "KTX로 수원에서 여수" to TripConditions(trainType = TrainType.KTX),
            "ITX 마음 타고 청주로" to TripConditions(trainType = TrainType.SAEMAEUL_ITX),
            "새마을호 일반실" to TripConditions(trainType = TrainType.SAEMAEUL_ITX, cabinClass = CabinClass.STANDARD),
            "207번 열차로 대전에서" to TripConditions(trainNumber = "207"),
            "창가 자리 순방향으로" to TripConditions(seatPosition = SeatPosition.WINDOW, seatDirection = SeatDirection.FORWARD),
            "역방향은 싫어요 순방향으로" to TripConditions(seatDirection = SeatDirection.FORWARD),
            "특실 통로 쪽" to TripConditions(cabinClass = CabinClass.SPECIAL, seatPosition = SeatPosition.AISLE),
        )) {
            val interpretation = interp(c)
            assertSame(text, interpretation, checkChoices(text, null, interpretation))
        }
    }

    @Test
    fun ungroundedValuesAreDropped() {
        assertNull(checkChoices("ITX 마음으로 서울에서 대전", null, interp(TripConditions(trainType = TrainType.MUGUNGHWA))).conditions.trainType)
        assertNull(checkChoices("203번 열차로 내일", null, interp(TripConditions(trainType = TrainType.ITX_CHEONGCHUN))).conditions.trainType)
        assertNull(checkChoices("서울에서 부산", null, interp(TripConditions(cabinClass = CabinClass.SPECIAL))).conditions.cabinClass)
        assertNull(checkChoices("서울에서 부산 순방향", null, interp(TripConditions(seatDirection = SeatDirection.BACKWARD))).conditions.seatDirection)
    }

    @Test
    fun carNumberIsNotTrainNumber() {
        assertNull(checkChoices("서울에서 부산 가는데 3호차로 주세요", null, interp(TripConditions(trainNumber = "3"))).conditions.trainNumber)
        assertNull(checkChoices("5 호 차 3번 자리", null, interp(TripConditions(trainNumber = "5"))).conditions.trainNumber)
    }

    @Test
    fun trainNumberSuffixIsRemoved() {
        assertEquals("15", checkChoices("KTX 15번 열차 타고", null, interp(TripConditions(trainNumber = "15번"))).conditions.trainNumber)
    }

    @Test
    fun bothSeatSidesAreNotConfirmed() {
        val r = checkChoices("창측 내측 아무거나 괜찮아요", null, interp(TripConditions(seatPosition = SeatPosition.WINDOW)))
        assertNull(r.conditions.seatPosition)
        val any = interp(TripConditions(seatPosition = SeatPosition.ANY))
        assertSame(any, checkChoices("창측 내측 아무거나 괜찮아요", null, any))
    }

    @Test
    fun followUpKeepsPreviousValueAndRevertsUngroundedNewOne() {
        val previous = TripConditions(trainType = TrainType.KTX, seatPosition = SeatPosition.WINDOW)
        val kept = interp(previous)
        assertSame(kept, checkChoices("어른 한 명이요", previous, kept))
        val r = checkChoices("어른 한 명이요", previous, interp(previous.copy(trainType = TrainType.MUGUNGHWA)))
        assertEquals(TrainType.KTX, r.conditions.trainType)
    }
}
