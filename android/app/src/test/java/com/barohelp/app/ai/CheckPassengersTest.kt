package com.barohelp.app.ai

import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 승객 구성을 발화 근거로 확인하는 규칙을 검사한다. 합성 문장만 쓴다. */
class CheckPassengersTest {
    private fun interp(p: PassengerCounts?, unresolved: List<String> = emptyList()) =
        TripInterpretation(TripConditions("서울", "부산", passengers = p), unresolved)

    @Test
    fun headcountWithoutTypeIsNotConfirmed() {
        val r = checkPassengers("세 명이 가요 부산에서 서울", null, interp(PassengerCounts(adult = 3)))
        assertNull(r.conditions.passengers)
        assertEquals(listOf("세 명"), r.unresolved)
        val kept = checkPassengers("두 명이요", null, interp(PassengerCounts(adult = 2), listOf("두 명")))
        assertEquals(listOf("두 명"), kept.unresolved)
    }

    @Test
    fun typeWithoutWordRevertsToPrevious() {
        val previous = PassengerCounts(adult = 1)
        val r = checkPassengers("아기 엄마랑 아이 한 명", previous, interp(PassengerCounts(adult = 1, child = 1, senior = 1)))
        assertEquals(previous, r.conditions.passengers)
        assertEquals(listOf("한 명"), r.unresolved)
        val disability = checkPassengers("중증 장애인 한 명이랑 보호자 어른 한 명", null, interp(PassengerCounts(adult = 1, senior = 1)))
        assertNull(disability.conditions.passengers)
    }

    @Test
    fun groundedCompositionIsKept() {
        for ((text, p) in listOf(
            "내일 용산에서 익산 가는 KTX 어른 둘" to PassengerCounts(adult = 2),
            "경로 우대 두 장이요" to PassengerCounts(senior = 2),
            "할아버지랑 할머니 두 분" to PassengerCounts(senior = 2),
            "어른 하나 아이 하나" to PassengerCounts(adult = 1, child = 1),
            "유아 한 명이랑 어른 한 명" to PassengerCounts(adult = 1, infant = 1),
            "중증 장애인 한 명이랑 보호자 어른 한 명" to PassengerCounts(adult = 1, severeDisability = 1),
            "할머니 혼자 내일 광주송정에서 용산 가세요" to PassengerCounts(senior = 1),
        )) {
            val interpretation = interp(p)
            assertSame(text, interpretation, checkPassengers(text, null, interpretation))
        }
    }

    @Test
    fun explicitTypedCountsAreCountedByCode() {
        assertEquals(PassengerCounts(adult = 2, senior = 1), checkPassengers("어른 둘 경로 하나", null, interp(PassengerCounts(adult = 2))).conditions.passengers)
        assertEquals(PassengerCounts(adult = 1, infant = 1), checkPassengers("유아 한 명이랑 어른 한 명 부산에서 서울", null, interp(PassengerCounts(adult = 1, child = 1))).conditions.passengers)
        assertEquals(PassengerCounts(adult = 1, child = 2), checkPassengers("어른 1명 어린이 2명이요", null, interp(null)).conditions.passengers)
        assertEquals(PassengerCounts(senior = 2), checkPassengers("경로 우대 두 장이요", null, interp(PassengerCounts(adult = 2), listOf("두 장"))).conditions.passengers)
        // 인원만 적힌 unresolved는 지운다
        assertEquals(emptyList<String>(), checkPassengers("어른 둘 경로 하나", null, interp(null, listOf("둘"))).unresolved.filter { it == "두 명" })
    }

    @Test
    fun uncountedTypeOrDeltaLeavesModelValue() {
        // 인원수가 없는 유형 낱말이 있으면 기존 규칙을 따른다
        val grandparents = interp(PassengerCounts(senior = 2))
        assertSame(grandparents, checkPassengers("할아버지랑 할머니 두 분", null, grandparents))
        // 더하거나 빼는 말은 이번 인원만으로 전체를 알 수 없다
        val more = interp(PassengerCounts(adult = 2))
        assertSame(more, checkPassengers("어른 하나 더요", PassengerCounts(adult = 1), more))
    }

    @Test
    fun unchangedPassengersAreUntouched() {
        val previous = PassengerCounts(adult = 1)
        val same = interp(previous)
        assertSame(same, checkPassengers("특실로 해줘", previous, same))
    }

    @Test
    fun droppedHeadcountGoesToUnresolved() {
        assertEquals(listOf("세 명"), checkPassengers("세 명이요", null, interp(null)).unresolved)
        assertEquals(listOf("혼자"), checkPassengers("저 혼자 갈 거예요, 서울에서 대구", null, interp(null)).unresolved)
        val already = interp(null, listOf("두 명"))
        assertSame(already, checkPassengers("두 명이요 서울에서 부산", null, already))
        // 유형 낱말에 인원수가 붙어 있으면 모델이 빠뜨려도 코드가 센다(unresolved에는 넣지 않는다)
        val typed = checkPassengers("어른 한 명이요", null, interp(null))
        assertEquals(PassengerCounts(adult = 1), typed.conditions.passengers)
        assertEquals(emptyList<String>(), typed.unresolved)
        val uncounted = interp(null)
        assertSame(uncounted, checkPassengers("할머니 모시고 가요", null, uncounted))
        val noCount = interp(null)
        assertSame(noCount, checkPassengers("서울에서 부산", null, noCount))
    }
}
