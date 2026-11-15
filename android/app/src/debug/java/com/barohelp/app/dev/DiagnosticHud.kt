package com.barohelp.app.dev

import com.barohelp.app.diagnostics.DiagnosticPhase
import com.barohelp.app.diagnostics.DiagnosticSnapshot
import java.util.Locale

/**
 * debug 앱 패널·오버레이의 현재 상태 표시 문구. 세션 스냅샷의 값만 옮기며 따로 세거나 재지 않는다.
 * 재시도 i/N에서 N은 최초 읽기를 뺀 추가 재시도 상한이다(SessionTiming.screenReadRetryCount).
 */
object DiagnosticHud {
    /** [rawText]가 참이면 요청·모델 원문을 기록 중임을 세션 여부와 관계없이 항상 표시한다. */
    fun format(
        snapshot: DiagnosticSnapshot,
        now: Long,
        logFailed: Boolean = false,
        engineKind: String? = null,
        rawText: Boolean = false,
    ): String? {
        val lines = mutableListOf<String>()
        if (snapshot.active) {
            val progress = mutableListOf<String>()
            val retry = snapshot.retryIndex
            val limit = snapshot.retryLimit
            if (retry != null && limit != null && retry > 0 && snapshot.phase in RETRY_PHASES) progress += "재시도 $retry/$limit"
            progress += label(snapshot.phase)
            progress += seconds(now - snapshot.phaseStartedAt, snapshot.phaseLimitMillis)
            lines += progress.joinToString(" · ")
            lines += listOfNotNull(
                snapshot.stepId,
                snapshot.reasonCode,
                snapshot.observationVersion?.let { "v$it" },
                snapshot.frameId?.let { "f$it" },
                "캡처 ${snapshot.captureSucceeded}/${snapshot.captureRequested}",
                "인식 ${snapshot.engineFinished}/${snapshot.engineStarted}",
                engineKind,
            ).joinToString(" · ")
        } else snapshot.lastEnd?.let { end ->
            val retry = if (end.retryIndex != null && end.retryLimit != null && end.retryIndex > 0) " · 재시도 ${end.retryIndex}/${end.retryLimit}" else ""
            lines += "직전 종료 ${end.outcome} · ${end.reasonCode ?: "-"} · ${end.stepId ?: end.phase.name}$retry"
        }
        if (logFailed) lines += "로그 기록 실패"
        if (rawText) lines += "원문 기록 중"
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    private fun label(phase: DiagnosticPhase): String = when (phase) {
        DiagnosticPhase.IDLE, DiagnosticPhase.FINISHED -> "종료"
        DiagnosticPhase.REQUEST -> "요청 확인 중"
        DiagnosticPhase.WAIT_TARGET -> "대상 화면 기다림"
        DiagnosticPhase.EVALUATE -> "화면 판단 중"
        DiagnosticPhase.READ -> "화면 읽기"
        DiagnosticPhase.CAPTURE -> "화면 캡처 중"
        DiagnosticPhase.ENGINE -> "OCR 대기"
        DiagnosticPhase.RETRY_WAIT -> "다시 읽기 대기"
        DiagnosticPhase.GUIDE -> "사용자 조작 기다림"
        DiagnosticPhase.VISUAL_CHECK -> "화면 변화 확인 중"
        DiagnosticPhase.ACTION_DELAY -> "동작 전달 전 대기"
        DiagnosticPhase.ACTION_CONFIRM -> "동작 전달 완료 · 결과 확인 중"
        DiagnosticPhase.WAIT_USER -> "직접 조작 대기"
        DiagnosticPhase.STABILIZE -> "화면 안정화 중"
        DiagnosticPhase.RECOVERY -> "복구 대기(사용자 선택)"
    }

    private fun seconds(elapsedMillis: Long, limitMillis: Long?): String {
        val elapsed = String.format(Locale.ROOT, "%.1f", elapsedMillis.coerceAtLeast(0) / 1000.0)
        return if (limitMillis == null) "${elapsed}초" else "$elapsed/${String.format(Locale.ROOT, "%.1f", limitMillis / 1000.0)}초"
    }

    private val RETRY_PHASES = setOf(DiagnosticPhase.READ, DiagnosticPhase.CAPTURE, DiagnosticPhase.ENGINE, DiagnosticPhase.RETRY_WAIT)
}
