package com.barohelp.app.session

import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.accessibility.TargetRef
import com.barohelp.app.engine.TripConditions

enum class HelpMode { GUIDE, AUTOMATE }

/** 앱이 화면별로 다음 단계를 결정한다. 요청 해석 엔진을 호출하지 않는다. */
fun interface HelpFlowRules {
    fun nextStep(conditions: TripConditions, observation: ScreenObservation): RuleDecision
}

sealed interface RuleDecision {
    data class Next(val step: HelpStep) : RuleDecision
    data class Finished(val message: String) : RuleDecision
    data class Unsupported(val reason: String) : RuleDecision
}

data class HelpStep(
    val target: TargetRef,
    val title: String,
    val body: String,
    val expected: ExpectedChange,
    val plan: StepPlan? = null,
) {
    val description: String get() = "‘${target.label}’ 누르는 중이에요."
}

data class StepPlan(val labels: List<String>, val currentIndex: Int)

/** 테스트 화면용 진척 조건. 실제 코레일톡의 복합 상태 판정은 후속이다. */
data class ExpectedChange(val visibleText: String) {
    fun isMetBy(observation: ScreenObservation): Boolean = observation.hasText(visibleText)
}

data class GoalSummary(val summary: String, val emphasized: List<String> = emptyList())
data class QuestionOption(val label: String, val detail: String? = null)
data class ConditionQuestion(
    val field: String,
    val question: String,
    val options: List<QuestionOption> = emptyList(),
    val note: String? = null,
)
data class PlanRow(val label: String, val value: String)
data class ConfirmedPlan(val conditions: TripConditions, val rows: List<PlanRow>)
