package com.barohelp.app.session

import com.barohelp.app.accessibility.ScreenBounds

sealed interface HelpSessionState {
    data object Idle : HelpSessionState

    // 앱 패널에서 요청을 받는 단계
    data class Input(val isRetry: Boolean, val editing: Boolean = false) : HelpSessionState
    data class Listening(
        val partialText: String,
        val isFinishing: Boolean = false,
        val isPreparing: Boolean = false,
    ) : HelpSessionState
    data object Understanding : HelpSessionState
    data class ConfirmGoal(val userRequest: String, val summary: GoalSummary) : HelpSessionState
    data class Question(val question: ConditionQuestion) : HelpSessionState
    data class ConfirmPlan(val plan: ConfirmedPlan) : HelpSessionState
    data object ChooseMode : HelpSessionState

    /** 앱 밖 대상 화면에서 진행하는 단계. 오버레이가 표시한다. */
    sealed interface Assisting : HelpSessionState {
        val mode: HelpMode
    }

    data class WaitingForTarget(override val mode: HelpMode) : Assisting
    data class Thinking(override val mode: HelpMode) : Assisting
    data class WaitingForUser(
        override val mode: HelpMode,
        val title: String,
        val body: String,
        val avoidBounds: ScreenBounds? = null,
        /** 참이면 [avoidBounds]를 누를 대상으로 강조한다. */
        val highlight: Boolean = false,
    ) : Assisting
    data class Guiding(val step: HelpStep, val targetBounds: ScreenBounds) : Assisting {
        override val mode: HelpMode get() = HelpMode.GUIDE
    }

    data class Automating(val step: HelpStep, val targetBounds: ScreenBounds) : Assisting {
        override val mode: HelpMode get() = HelpMode.AUTOMATE
    }

    /**
     * 일시 관찰 실패·이탈·결과 미확인으로 멈춘 채 사용자의 다시 확인 또는 그만하기를 기다린다.
     * 요청·확인 조건은 유지한다. 자동 조작 없이 대기하며 사용자가 요청한 복귀만 검증해 실행한다.
     */
    data class Recovering(override val mode: HelpMode, val reason: RecoveryReason) : Assisting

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

enum class RecoveryReason {
    SCREEN_UNKNOWN,
    OFF_PATH,
    USER_WAIT_TIMEOUT,
    DATE_UNVERIFIED,
    /** 화면이 계속 바뀌거나 아직 분류되지 않는다. */
    SCREEN_UNSTABLE,

    /** 캡처·OCR·조작 전 확인을 정해진 횟수·시간 안에 마치지 못했다. */
    READ_FAILED,

    /** 도움 받던 화면이 오래 보이지 않는다. 돌아오면 이어간다. */
    TARGET_AWAY,

    /** 자동 수행 중 다른 앱에 다녀왔다. 사용자가 계속을 확인해야 조작을 이어간다. */
    CONFIRM_RETURN,

    /** 이미 보낸 조작의 결과를 확인하지 못했다. 같은 조작은 다시 보내지 않는다. */
    ACTION_UNCERTAIN,

    /** 말하지 않은 날짜·시간을 고르지 않고 달력을 닫았다. 사용자가 다시 확인해야 달력부터 다시 안내한다. */
    SCHEDULE_NOT_CHOSEN,

    /** 고르도록 요청한 뒤에도 조회 화면 표시가 그대로이거나 이전 표시를 몰라, 그 값으로 찾을지 사용자 확인을 받는다. */
    SCHEDULE_CONFIRM,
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

/** 복구 대기 제목·설명. 세션 음성과 앱 패널·오버레이가 같은 문장을 쓴다. */
fun recoveryTitle(reason: RecoveryReason): String = when (reason) {
    RecoveryReason.SCREEN_UNKNOWN -> "현재 화면에서 진행 방법을 확인하지 못했어요"
    RecoveryReason.OFF_PATH -> "확인한 조건과 다른 화면이에요"
    RecoveryReason.USER_WAIT_TIMEOUT -> "직접 처리하는 동안 도움을 잠시 멈췄어요"
    RecoveryReason.DATE_UNVERIFIED -> "출발 날짜를 확인할 수 없어 조회하지 않았어요"
    RecoveryReason.SCREEN_UNSTABLE -> "화면이 아직 바뀌는 중이에요"
    RecoveryReason.READ_FAILED -> "화면을 읽지 못했어요"
    RecoveryReason.TARGET_AWAY -> "도움 받던 화면으로 돌아와 주세요"
    RecoveryReason.CONFIRM_RETURN -> "다시 대신 할까요?"
    RecoveryReason.ACTION_UNCERTAIN -> "누른 결과를 확인하지 못했어요"
    RecoveryReason.SCHEDULE_NOT_CHOSEN -> "출발 날짜와 시간을 아직 고르지 않았어요"
    RecoveryReason.SCHEDULE_CONFIRM -> "조회 화면의 가는날로 찾을까요?"
}

fun recoveryBody(state: HelpSessionState.Recovering): String = when (state.reason) {
    RecoveryReason.SCREEN_UNKNOWN -> "아래 ‘뒤로 가기’를 누르면 이전 화면으로 한 번 돌아가서 다시 확인할게요. 직접 화면을 바꿨다면 ‘다시 확인’을 눌러 주세요."
    RecoveryReason.OFF_PATH -> "아래 ‘뒤로 가기’를 눌러 주세요. 이전 화면에서 요청 조건을 다시 확인하며 이어갈게요."
    RecoveryReason.USER_WAIT_TIMEOUT -> "로그인 등 직접 처리를 마쳤다면 ‘다시 확인’을 눌러 주세요. 결과를 모르는 예매는 다시 누르지 않아요."
    RecoveryReason.DATE_UNVERIFIED -> "아래 ‘뒤로 가기’로 수정 화면을 닫아 주세요. 날짜가 보이는 화면까지 한 단계씩 돌아가며 안내할게요."
    RecoveryReason.SCREEN_UNSTABLE -> "화면이 멈추면 ‘다시 확인’을 눌러 주세요."
    RecoveryReason.READ_FAILED -> "화면을 그대로 두고 ‘다시 확인’을 눌러 주세요."
    RecoveryReason.TARGET_AWAY -> "돌아오면 이어서 도와드릴게요."
    RecoveryReason.CONFIRM_RETURN -> "다른 앱에 다녀와서 멈췄어요. 이어서 하려면 ‘계속하기’를 눌러 주세요."
    RecoveryReason.ACTION_UNCERTAIN -> "같은 버튼을 다시 누르지 않았어요. 화면을 확인한 뒤 ‘다시 확인’을 눌러 주세요."
    RecoveryReason.SCHEDULE_NOT_CHOSEN -> "‘다시 확인’을 누르면 달력부터 다시 안내할게요. 고른 뒤 꼭 ‘선택 완료’를 눌러 주세요."
    RecoveryReason.SCHEDULE_CONFIRM -> "보이는 날짜와 시간으로 찾으려면 ‘다시 확인’을 눌러 주세요. 바꾸려면 ‘가는날’을 눌러 고르고 ‘선택 완료’를 누른 뒤 ‘다시 확인’을 눌러 주세요."
}

/** 복구 대기의 주 버튼 문구. */
fun recoveryAction(reason: RecoveryReason): String = if (reason == RecoveryReason.CONFIRM_RETURN) "계속하기" else "다시 확인"

fun recoveryCanGoBack(reason: RecoveryReason): Boolean = reason in setOf(
    RecoveryReason.OFF_PATH, RecoveryReason.DATE_UNVERIFIED, RecoveryReason.SCREEN_UNKNOWN,
)
