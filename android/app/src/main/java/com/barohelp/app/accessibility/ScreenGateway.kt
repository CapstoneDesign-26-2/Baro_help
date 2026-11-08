package com.barohelp.app.accessibility

import kotlinx.coroutines.flow.StateFlow

/** 세션이 화면을 읽고 누르는 경계. 세션은 접근성 서비스·노드 객체를 알지 못한다. */
interface ScreenGateway {
    val connected: StateFlow<Boolean>

    /** 현재 활성 창이 허용된 대상 화면이면 값, 아니면 null. */
    val observation: StateFlow<ScreenObservation?>

    /** 재시도 시 현재 접근성 관찰을 다시 읽는다. */
    fun refresh() = Unit

    /** 실행 직전에 화면 버전과 대상을 다시 확인하고 한 번 누른다. */
    fun tap(target: TargetRef, observationVersion: Long): TapResult

    suspend fun perform(action: ScreenAction, target: TargetRef, observationVersion: Long): TapResult =
        if (action == ScreenAction.Click) tap(target, observationVersion) else TapResult.FAILED

    /** 접근성 글자가 그대로인 결과 목록도 화면 변화로 무효화한다. 이미지는 보관하지 않는다. */
    suspend fun refreshVisual(base: ScreenObservation): Boolean = true

    /** 구현이 없는 빌드/기기는 OCR이 없는 관찰을 반환한다. */
    suspend fun readOcr(base: ScreenObservation): ScreenObservation = base
}

/** OS에 전달한 결과일 뿐 작업 완료가 아니다. 진척은 새 관찰로 확인한다. */
enum class TapResult { SENT, SCREEN_CHANGED, FAILED }
