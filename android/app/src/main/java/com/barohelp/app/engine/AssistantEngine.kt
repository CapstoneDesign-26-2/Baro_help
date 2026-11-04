package com.barohelp.app.engine

import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.accessibility.TargetRef

/**
 * 기존 테스트 흐름의 요청 해석과 다음 단계 제안 계약.
 * 새 요청 해석은 [TripInterpretationEngine]을 사용한다. 세션·규칙 전환까지 임시 유지한다.
 * 제안은 앱이 검증한 뒤에만 표시·실행한다. Android 객체를 전달하지 않는다.
 */
interface AssistantEngine {
    suspend fun respond(request: AssistantRequest): EngineResult<AssistantReply>
}

enum class HelpMode { GUIDE, AUTOMATE }

data class QuestionAnswer(val question: String, val answer: String)

data class AssistantRequest(
    val userRequest: String,
    val answers: List<QuestionAnswer>,
    /** 사용자가 요청 이해가 맞다고 확인했는지. */
    val goalConfirmed: Boolean,
    /** null이면 요청 해석 단계, 값이 있으면 확인된 요청의 다음 단계를 묻는다. */
    val mode: HelpMode?,
    val observation: ScreenObservation?,
)

sealed interface AssistantReply {
    /** 조건이 부족해 사용자에게 물어야 한다. */
    data class Clarify(
        val question: String,
        val options: List<ClarifyOption>,
        val note: String? = null,
        val position: Int = 1,
        val total: Int = 1,
    ) : AssistantReply

    /** 요청을 이렇게 이해했는지 확인한다. [emphasized]는 요약에서 강조할 조건이다. */
    data class ConfirmGoal(
        val summary: String,
        val emphasized: List<String> = emptyList(),
    ) : AssistantReply

    /** 조건을 모았으니 진행 내용을 확인한다. */
    data class ConfirmPlan(val rows: List<PlanRow>) : AssistantReply

    /** 사용자가 직접 누를 대상을 안내한다. */
    data class GuideStep(
        val target: TargetRef,
        val title: String,
        val body: String,
        val expected: ExpectedChange,
        val plan: StepPlan? = null,
    ) : AssistantReply

    /** 앱이 대신 누를 한 곳을 제안한다. */
    data class ActionStep(
        val target: TargetRef,
        val description: String,
        val expected: ExpectedChange,
        val plan: StepPlan? = null,
    ) : AssistantReply

    data class Finished(val message: String) : AssistantReply

    data class Unsupported(val reason: String) : AssistantReply
}

/** [isFallback]은 ‘잘 모르겠어요’처럼 기본값에 맡기는 선택지다. */
data class ClarifyOption(
    val label: String,
    val detail: String? = null,
    val isFallback: Boolean = false,
)

data class PlanRow(val label: String, val value: String)

/** 전체 단계 이름과 현재 단계 위치. 표시용이며 진척 판정에 쓰지 않는다. */
data class StepPlan(val labels: List<String>, val currentIndex: Int)

/** 동작 뒤 새 관찰에서 확인할 조건. 클릭 API의 반환값을 완료로 해석하지 않기 위해 둔다. */
data class ExpectedChange(val visibleText: String) {
    fun isMetBy(observation: ScreenObservation): Boolean = observation.hasText(visibleText)
}
