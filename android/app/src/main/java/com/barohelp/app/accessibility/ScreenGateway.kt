package com.barohelp.app.accessibility

import com.barohelp.app.model.AllowedAction
import com.barohelp.app.perception.ScreenObservation
import com.barohelp.app.perception.TargetRef
import kotlinx.coroutines.flow.StateFlow

/** 세션이 화면을 읽고 조작하는 경계. 세션은 접근성 서비스·노드 객체를 알지 못한다. */
interface ScreenGateway {
    val connected: StateFlow<Boolean>

    /** 현재 활성 창이 허용된 대상 화면이면 값, 아니면 null. */
    val observation: StateFlow<ScreenObservation?>

    /** 실행 직전에 화면 버전과 대상을 다시 확인하고 한 동작을 전달한다. */
    fun perform(command: ScreenCommand): DispatchResult
}

data class ScreenCommand(
    val action: AllowedAction,
    val target: TargetRef,
    val observationVersion: Long,
)

/** OS에 전달한 결과일 뿐 작업 완료가 아니다. 진척은 새 관찰로 확인한다. */
enum class DispatchResult {
    DISPATCHED,
    SCREEN_CHANGED,
    TARGET_NOT_FOUND,
    REJECTED,
    UNAVAILABLE,
}
