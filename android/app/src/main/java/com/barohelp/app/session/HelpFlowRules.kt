package com.barohelp.app.session

import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.accessibility.TargetRef
import com.barohelp.app.accessibility.ScreenAction
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripTask

enum class HelpMode { GUIDE, AUTOMATE }

/**
 * 앱이 화면별로 다음 단계를 결정한다. 요청 해석 엔진을 호출하지 않는다.
 * [nextStep]은 판단만 한다. 같은 관찰을 여러 번 판단해도 진행 맥락이 바뀌지 않아야 한다.
 * 진행 변경은 세션이 [commit](수락한 판단) 또는 [HelpStep.onExecuted](실행한 단계)로 확정한다.
 */
fun interface HelpFlowRules {
    fun nextStep(conditions: TripConditions, observation: ScreenObservation): RuleDecision
    /** 예매가 아닌 승차권 작업 경로. [ticket]은 사용자가 특정한 표(취소 작업)이며 특정하지 않았으면 빈 값이다. */
    fun nextStep(task: TripTask, ticket: TripConditions, observation: ScreenObservation): RuleDecision =
        RuleDecision.Unsupported("이 화면에서는 요청하신 도움을 제공할 수 없어요.", "TICKET_TASK_UNAVAILABLE")
    fun needsOcr(observation: ScreenObservation): Boolean = false
    fun reset() = Unit

    /** 화면이 바뀌어 버리지 않은 마지막 판단(실행 단계 제외)의 진행 변경을 확정한다. */
    fun commit() = Unit

    /** 진단용 화면 종류 코드. 상태를 바꾸지 않으며 화면 원문을 담지 않는다. */
    fun screenKind(observation: ScreenObservation): String = "unknown"
}

sealed interface RuleDecision {
    data class Next(val step: HelpStep) : RuleDecision
    data class Finished(val message: String) : RuleDecision
    /** [reason]은 사용자 안내, [code]는 진단 기록용 고정 코드다. */
    data class Unsupported(val reason: String, val code: String = "UNSUPPORTED") : RuleDecision
    data class Unrecognized(val reason: String, val code: String = "UNRECOGNIZED") : RuleDecision
    /** 조작 없이 원래 흐름으로 돌아오도록 안내하고 사용자의 다시 확인을 기다린다. */
    data class Recover(
        val reason: RecoveryReason, val code: String,
        val backExpected: ExpectedChange? = null,
        val backTarget: ((ScreenObservation) -> TargetRef?)? = null,
    ) : RuleDecision
    data class Reconfirm(val question: ConditionQuestion) : RuleDecision
    data class UserAction(
        val title: String,
        val body: String,
        val expected: ExpectedChange,
        /** 사용자 조작을 위해 안내 카드가 비울 화면 영역이다. */
        val avoidBounds: ScreenBounds? = null,
        /** 참이면 [avoidBounds]가 사용자가 누를 하나의 대상이라 안내처럼 강조한다. 강조 막은 터치를 받지 않는다. */
        val highlight: Boolean = false,
    ) : RuleDecision
    /**
     * 사용자가 대상 앱에서 직접 고르고 적용한 출발 날짜(yyyy-MM-dd)·시각(HH:mm). 화면에서 읽은 값이며 조작이 아니다.
     * 세션이 말하지 않은 필드만 채운 사본으로 바꾸고 같은 화면을 다시 판단한다.
     */
    data class ScheduleChosen(val travelDate: String?, val departureAfter: String?) : RuleDecision
}

data class HelpStep(
    val target: TargetRef,
    val title: String,
    val body: String,
    val expected: ExpectedChange,
    val plan: StepPlan? = null,
    val action: ScreenAction = ScreenAction.Click,
    val onNoProgress: ConditionQuestion? = null,
    /** 목록 끝을 읽고 다른 호차를 확인할 때만 사용한다. 클릭의 결과 검증은 생략하지 않는다. */
    val acceptUnchangedScroll: Boolean = false,
    /**
     * 이 단계를 실제로 실행했을 때 규칙의 진행 변경을 확정한다. 자동 수행은 OS 전달(SENT) 직후,
     * 안내는 사용자의 조작으로 기대 화면이 관찰된 뒤 세션이 한 번 호출한다. 제안만으로는 호출하지 않는다.
     */
    val onExecuted: (() -> Unit)? = null,
) {
    val description: String get() = when (action) {
        ScreenAction.Click -> "‘${target.label}’ 누르는 중이에요."
        is ScreenAction.SetText -> "‘${action.value}’ 입력하는 중이에요."
        is ScreenAction.Scroll -> "목록을 더 확인하는 중이에요."
    }
}

data class StepPlan(val labels: List<String>, val currentIndex: Int)

/** 단순 글자와 앱 소유 복합 대조로 단계의 기대 상태를 확인한다. */
data class ExpectedChange(val visibleText: String, val check: ((ScreenObservation) -> Boolean)? = null) {
    fun isMetBy(observation: ScreenObservation): Boolean = check?.invoke(observation) ?: observation.hasText(visibleText)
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
