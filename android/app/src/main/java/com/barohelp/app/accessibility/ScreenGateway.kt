package com.barohelp.app.accessibility

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 세션이 화면을 읽고 누르는 경계. 세션은 접근성 서비스·노드 객체를 알지 못한다. */
interface ScreenGateway {
    val connected: StateFlow<Boolean>

    /** 현재 활성 창이 허용된 대상 화면이면 값, 아니면 null. */
    val observation: StateFlow<ScreenObservation?>

    /** [observation]이 null인 이유. 대상 밖 앱의 내용·이름은 담지 않는다. 구현이 모르면 UNKNOWN. */
    val gap: StateFlow<ScreenGap> get() = UNKNOWN_GAP

    /** 재시도 시 현재 접근성 관찰을 다시 읽는다. */
    fun refresh() = Unit

    /** 실행 직전에 화면 버전과 대상을 다시 확인하고 한 번 누른다. */
    fun tap(target: TargetRef, observationVersion: Long): TapResult

    /** 복구 카드에서 사용자가 직접 요청한 한 번의 뒤로 가기. 최신 허용 창을 확인한 구현만 실행한다. */
    fun goBack(observationVersion: Long): TapResult = TapResult.FAILED

    suspend fun perform(action: ScreenAction, target: TargetRef, observationVersion: Long): TapResult =
        if (action == ScreenAction.Click) tap(target, observationVersion) else TapResult.FAILED

    /** 접근성 글자가 그대로인 결과 목록도 화면 변화로 무효화한다. 이미지는 보관하지 않는다. */
    suspend fun refreshVisual(base: ScreenObservation): Boolean = true

    /** 스크롤 등으로 움직이던 화면이 멈출 때까지 짧게 기다린다. 끝내 멈추지 않아도 진행을 막지 않는다. */
    suspend fun awaitStill(base: ScreenObservation) = Unit

    /** 구현이 없는 빌드/기기는 OCR이 없는 관찰을 반환한다. */
    suspend fun readOcr(base: ScreenObservation): ScreenObservation = base
}

/** 관찰이 없는 이유. 자사 패널·전환 중 공백을 사용자 이탈과 구분한다. */
enum class ScreenGap { NONE, TRANSITION, OWN_UI, OTHER_APP, NO_SERVICE, UNKNOWN }

private val UNKNOWN_GAP: StateFlow<ScreenGap> = MutableStateFlow(ScreenGap.UNKNOWN)

/** OS에 전달한 결과일 뿐 작업 완료가 아니다. 진척은 새 관찰로 확인한다. */
enum class TapResult { SENT, SCREEN_CHANGED, FAILED }
