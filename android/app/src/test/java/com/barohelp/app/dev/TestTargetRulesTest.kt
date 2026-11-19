package com.barohelp.app.dev

import com.barohelp.app.accessibility.*
import com.barohelp.app.engine.*
import com.barohelp.app.session.*
import org.junit.Assert.*
import org.junit.Test

class TestTargetRulesTest {
    private val conditions = TripConditionPolicy.plan(TripConditions(
        "서울", "부산", "2026-11-06", "09:00", PassengerCounts(adult = 2),
    )).conditions

    @Test
    fun `조건과 실제 테스트 화면을 대조해 목적지 시간 인원 조회를 결정한다`() {
        val first = step(screen(null, null, 1))
        assertEquals(TargetRef("부산"), first.target)
        assertEquals(0, first.plan?.currentIndex)
        assertEquals(TargetRef("09:00"), step(screen("부산", null, 1)).target)
        assertEquals(TargetRef(TestTargetLabels.ADD_PASSENGER), step(screen("부산", "09:00", 1)).target)
        assertEquals(TargetRef(TestTargetLabels.REMOVE_PASSENGER), step(screen("부산", "09:00", 3)).target)
        assertEquals(TargetRef(TestTargetLabels.SEARCH), step(screen("부산", "09:00", 2)).target)
    }

    @Test
    fun `결과 표시만으로 완료하지 않고 선택 조건도 대조한다`() {
        assertTrue(TestTargetRules.nextStep(conditions, screen("부산", "09:00", 2, true)) is RuleDecision.Finished)
        assertTrue(TestTargetRules.nextStep(conditions, screen("대전", "09:00", 2, true)) is RuleDecision.Unsupported)
        assertTrue(TestTargetRules.nextStep(conditions, screen("부산", "14:00", 2, true)) is RuleDecision.Unsupported)
    }

    @Test
    fun `테스트 화면에 없는 조건을 임의의 기본 동작으로 바꾸지 않는다`() {
        assertTrue(TestTargetRules.nextStep(conditions.copy(departureAfter = "09:30"), screen(null, null, 1)) is RuleDecision.Unsupported)
        assertTrue(TestTargetRules.nextStep(conditions.copy(cabinClass = CabinClass.SPECIAL), screen(null, null, 1)) is RuleDecision.Unsupported)
    }

    @Test
    fun `말하지 않은 시간은 누르지 않고 사용자가 테스트 화면에서 고른 값을 넘긴다`() {
        val open = conditions.copy(departureAfter = null)
        assertEquals(TargetRef("부산"), (TestTargetRules.nextStep(open, screen(null, null, 1)) as RuleDecision.Next).step.target)
        val wait = TestTargetRules.nextStep(open, screen("부산", null, 1)) as RuleDecision.UserAction
        assertFalse(wait.expected.isMetBy(screen("부산", null, 1)))
        assertTrue(wait.expected.isMetBy(screen("부산", "14:00", 1)))
        assertEquals(RuleDecision.ScheduleChosen(null, "14:00"), TestTargetRules.nextStep(open, screen("부산", "14:00", 1)))
        assertTrue(TestTargetRules.nextStep(open.copy(travelDate = null), screen("부산", null, 1)) is RuleDecision.Unsupported)
    }

    private fun step(o: ScreenObservation) = (TestTargetRules.nextStep(conditions, o) as RuleDecision.Next).step
    private fun screen(destination: String?, departure: String?, count: Int, result: Boolean = false) = ScreenObservation(
        1, "test", (listOf(TestTargetLabels.destination(destination), TestTargetLabels.departure(departure),
            TestTargetLabels.passengers(count)) + if (result) listOf(TestTargetLabels.RESULT) else emptyList()).map {
            ObservedNode(it, null, false, true, ScreenBounds(0, 0, 1, 1))
        },
    )
}
