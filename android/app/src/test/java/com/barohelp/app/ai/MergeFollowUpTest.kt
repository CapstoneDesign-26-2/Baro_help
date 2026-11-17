package com.barohelp.app.ai

import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import org.junit.Assert.assertEquals
import org.junit.Test

/** 이어서 답한 해석을 이전 해석과 합치는 규칙을 검사한다. 합성 값만 쓴다. */
class MergeFollowUpTest {
    private val previous = TripInterpretation(
        TripConditions(
            departureStation = "서울", arrivalStation = "부산", travelDate = "2026-11-11",
            departureAfter = "14:00", passengers = PassengerCounts(adult = 1), trainType = TrainType.KTX,
        ),
    )

    @Test
    fun droppedOrInvalidFieldsKeepPreviousValues() {
        // 모델이 도착역·날짜를 빠뜨리거나 형식이 틀려 파서가 null로 만든 경우
        val parsed = TripInterpretation(TripConditions(departureStation = "서울"))
        assertEquals(previous.conditions, mergeFollowUp(previous, parsed).conditions)
    }

    @Test
    fun validNewValuesReplacePreviousValues() {
        val parsed = TripInterpretation(
            TripConditions(arrivalStation = "대구", travelDate = "2026-11-12", cabinClass = CabinClass.SPECIAL),
        )
        val merged = mergeFollowUp(previous, parsed).conditions
        assertEquals("대구", merged.arrivalStation)
        assertEquals("2026-11-12", merged.travelDate)
        assertEquals(CabinClass.SPECIAL, merged.cabinClass)
        assertEquals("서울", merged.departureStation)
        assertEquals("14:00", merged.departureAfter)
        assertEquals(PassengerCounts(adult = 1), merged.passengers)
        assertEquals(TrainType.KTX, merged.trainType)
    }

    @Test
    fun explicitDontCareValuesReplacePreviousValues() {
        val parsed = TripInterpretation(TripConditions(departureAfter = "00:00", trainType = TrainType.ALL))
        val merged = mergeFollowUp(previous, parsed).conditions
        assertEquals("00:00", merged.departureAfter)
        assertEquals(TrainType.ALL, merged.trainType)
    }

    @Test
    fun invalidSelectionLabelDroppedOnlyWhenPreviousValueRestored() {
        // 이전에 KTX였는데 모델이 알 수 없는 열차 종류를 냈다 → KTX 유지, 질문 문구 제거
        val restored = mergeFollowUp(previous, TripInterpretation(TripConditions(), listOf("열차 종류")))
        assertEquals(TrainType.KTX, restored.conditions.trainType)
        assertEquals(emptyList<String>(), restored.unresolved)
        // 이전 값이 없는 필드의 잘못된 선택은 그대로 질문한다
        val asked = mergeFollowUp(previous, TripInterpretation(TripConditions(), listOf("좌석 위치")))
        assertEquals(listOf("좌석 위치"), asked.unresolved)
    }

    @Test
    fun otherUnresolvedItemsFollowModelOutput() {
        val parsed = TripInterpretation(TripConditions(), listOf("두 명", "환승해도 괜찮아"))
        assertEquals(listOf("두 명", "환승해도 괜찮아"), mergeFollowUp(previous, parsed).unresolved)
    }
}
