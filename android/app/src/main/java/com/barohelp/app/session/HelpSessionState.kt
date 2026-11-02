package com.barohelp.app.session

import com.barohelp.app.model.ClarifyOption
import com.barohelp.app.model.HelpMode
import com.barohelp.app.model.PlanRow
import com.barohelp.app.model.StepPlan
import com.barohelp.app.perception.ScreenBounds

sealed interface HelpSessionState {
    data object Idle : HelpSessionState
    data class Input(val isRetry: Boolean) : HelpSessionState
    data class Listening(val partialText: String) : HelpSessionState
    data class Understanding(val userRequest: String) : HelpSessionState
    data class Question(
        val userRequest: String,
        val question: String,
        val options: List<ClarifyOption>,
        val note: String? = null,
        val position: Int = 1,
        val total: Int = 1,
    ) : HelpSessionState

    data class ConfirmGoal(
        val userRequest: String,
        val summary: String,
        val emphasized: List<String> = emptyList(),
    ) : HelpSessionState

    data class ConfirmPlan(val rows: List<PlanRow>) : HelpSessionState
    data class ChooseMode(val summary: String) : HelpSessionState

    /** 앱 밖 대상 화면에서 진행하는 단계. */
    sealed interface Assisting : HelpSessionState {
        val mode: HelpMode
    }

    data class WaitingForTarget(override val mode: HelpMode) : Assisting
    data class Thinking(override val mode: HelpMode) : Assisting
    data class Guiding(
        val title: String,
        val body: String,
        val targetBounds: ScreenBounds,
        val plan: StepPlan? = null,
    ) : Assisting {
        override val mode: HelpMode get() = HelpMode.GUIDE
    }

    data class Automating(
        val description: String,
        val targetBounds: ScreenBounds,
        val plan: StepPlan? = null,
    ) : Assisting {
        override val mode: HelpMode get() = HelpMode.AUTOMATE
    }

    /** [duringAssistance]가 참이면 대상 화면 위 오버레이에서도 결과를 보여준다. */
    sealed interface Finished : HelpSessionState {
        val duringAssistance: Boolean
    }

    data class Completed(val message: String) : Finished {
        override val duringAssistance: Boolean get() = true
    }

    data class Stopped(override val duringAssistance: Boolean) : Finished
    data class Failed(
        val reason: FailureReason,
        val detail: String?,
        override val duringAssistance: Boolean,
    ) : Finished
}

enum class FailureReason {
    ENGINE_NOT_AVAILABLE,
    ENGINE_TIMEOUT,
    ENGINE_FAILED,
    UNSUPPORTED_REQUEST,
    INVALID_PROPOSAL,
    ACCESSIBILITY_OFF,
    SERVICE_LOST,
    TARGET_NOT_AVAILABLE,
    TARGET_LEFT,
    ACTION_REJECTED,
    NO_PROGRESS,
    STEP_LIMIT,
}
