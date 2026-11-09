package com.barohelp.app.session

import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.engine.AssistantReply
import com.barohelp.app.engine.HelpMode

sealed interface HelpSessionState {
    data object Idle : HelpSessionState

    // 앱 패널에서 요청을 받는 단계
    data class Input(val isRetry: Boolean) : HelpSessionState
    data class Listening(val partialText: String, val isFinishing: Boolean = false) : HelpSessionState
    data object Understanding : HelpSessionState
    data class ConfirmGoal(val userRequest: String, val reply: AssistantReply.ConfirmGoal) : HelpSessionState
    data class Question(val reply: AssistantReply.Clarify) : HelpSessionState
    data class ConfirmPlan(val reply: AssistantReply.ConfirmPlan) : HelpSessionState
    data object ChooseMode : HelpSessionState

    /** 앱 밖 대상 화면에서 진행하는 단계. 오버레이가 표시한다. */
    sealed interface Assisting : HelpSessionState {
        val mode: HelpMode
    }

    data class WaitingForTarget(override val mode: HelpMode) : Assisting
    data class Thinking(override val mode: HelpMode) : Assisting
    data class Guiding(val step: AssistantReply.GuideStep, val targetBounds: ScreenBounds) : Assisting {
        override val mode: HelpMode get() = HelpMode.GUIDE
    }

    data class Automating(val step: AssistantReply.ActionStep, val targetBounds: ScreenBounds) : Assisting {
        override val mode: HelpMode get() = HelpMode.AUTOMATE
    }

    /** 끝난 상태. [reset][HelpSessionController.reset]으로 Idle로 돌아간다. */
    sealed interface Finished : HelpSessionState

    data class Completed(val message: String) : Finished
    data object Stopped : Finished

    /** [duringAssistance]가 참이면 대상 화면 위 오버레이에서도 결과를 보여준다. */
    data class Failed(
        val reason: FailureReason,
        val detail: String?,
        val duringAssistance: Boolean,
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
