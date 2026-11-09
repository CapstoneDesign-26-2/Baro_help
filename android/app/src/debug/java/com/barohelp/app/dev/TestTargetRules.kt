package com.barohelp.app.dev

import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.accessibility.TargetRef
import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.SeatPosition
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.session.ExpectedChange
import com.barohelp.app.session.HelpFlowRules
import com.barohelp.app.session.HelpStep
import com.barohelp.app.session.RuleDecision
import com.barohelp.app.session.StepPlan

/** 팀 소유 테스트 화면만의 절차. 코레일톡 규칙이나 제품 지원 범위가 아니다. */
object TestTargetRules : HelpFlowRules {
    override fun nextStep(conditions: TripConditions, observation: ScreenObservation): RuleDecision {
        val destination = conditions.arrivalStation
        val departure = conditions.departureAfter
        val passengers = conditions.passengers
        val wanted = (passengers?.adult ?: 0) + (passengers?.senior ?: 0)
        if (conditions.departureStation != "서울" || destination !in listOf("부산", "대전") ||
            departure !in TestTargetLabels.DEPARTURES || wanted !in 1..4 ||
            conditions.trainType != TrainType.ALL || conditions.cabinClass != CabinClass.STANDARD ||
            conditions.trainNumber != null || conditions.seatPosition != SeatPosition.ANY ||
            conditions.seatDirection != SeatDirection.ANY
        ) return RuleDecision.Unsupported("개발용 화면은 서울→부산/대전, 정해진 시간, 일반실 1~4명만 재현해요.")

        val count = (1..4).firstOrNull { observation.hasText(TestTargetLabels.passengers(it)) }
            ?: return RuleDecision.Unsupported("개발용 테스트 화면을 확인할 수 없어요.")
        val destinationText = TestTargetLabels.destination(destination)
        val departureText = TestTargetLabels.departure(departure!!)
        if (observation.hasText(TestTargetLabels.RESULT)) {
            return if (count == wanted && observation.hasText(destinationText) && observation.hasText(departureText)) {
                RuleDecision.Finished("개발용 테스트 화면의 조회 결과까지 왔어요.")
            } else RuleDecision.Unsupported("테스트 결과가 확인한 조건과 달라요.")
        }
        val labels = listOf("도착역 정하기", "출발 시간 정하기", "인원 맞추기", "조회하기")
        fun step(label: String, expected: String, index: Int) = RuleDecision.Next(
            HelpStep(TargetRef(label), "‘$label’을 눌러 주세요", "확인한 조건에 맞추는 단계예요.",
                ExpectedChange(expected), StepPlan(labels, index)),
        )
        if (!observation.hasText(destinationText)) return step(destination!!, destinationText, 0)
        if (!observation.hasText(departureText)) return step(departure, departureText, 1)
        if (count != wanted) {
            val adding = count < wanted
            return step(
                if (adding) TestTargetLabels.ADD_PASSENGER else TestTargetLabels.REMOVE_PASSENGER,
                TestTargetLabels.passengers(count + if (adding) 1 else -1), 2,
            )
        }
        return step(TestTargetLabels.SEARCH, TestTargetLabels.RESULT, 3)
    }
}

object TestTargetLabels {
    const val ADD_PASSENGER = "인원 늘리기"
    const val REMOVE_PASSENGER = "인원 줄이기"
    const val SEARCH = "조회하기"
    const val RESULT = "조회 결과"
    const val RESET = "처음으로"
    val DEPARTURES = listOf("00:00", "09:00", "14:00")
    fun destination(name: String?): String = "도착역: ${name ?: "선택 안 함"}"
    fun departure(name: String?): String = "출발: ${name ?: "선택 안 함"}"
    fun passengers(count: Int): String = "인원: ${count}명"
}
