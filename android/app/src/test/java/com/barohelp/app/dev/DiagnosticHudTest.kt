package com.barohelp.app.dev

import com.barohelp.app.diagnostics.DiagnosticEnd
import com.barohelp.app.diagnostics.DiagnosticPhase
import com.barohelp.app.diagnostics.DiagnosticSnapshot
import org.junit.Assert.*
import org.junit.Test

class DiagnosticHudTest {
    @Test fun `재시도 번호와 상한은 스냅샷 값을 그대로 쓴다`() {
        val reading = DiagnosticSnapshot(sessionId = "p-1", active = true, phase = DiagnosticPhase.ENGINE, phaseStartedAt = 1_000,
            stepId = "results.read", retryIndex = 1, retryLimit = 5, frameId = 7, captureRequested = 2, captureSucceeded = 2,
            engineStarted = 2, engineFinished = 1)
        val text = DiagnosticHud.format(reading, now = 3_400, engineKind = "FAKE")!!.lines()
        assertEquals("재시도 1/5 · OCR 대기 · 2.4초", text[0])
        assertTrue(text[1].contains("results.read") && text[1].contains("캡처 2/2") && text[1].contains("인식 1/2") && text[1].contains("FAKE"))
        assertTrue(DiagnosticHud.format(reading.copy(retryLimit = 2), 3_400)!!.startsWith("재시도 1/2 · "))
    }

    @Test fun `최초 읽기와 재시도 밖 단계에는 재시도 번호를 붙이지 않고 제한 시간을 함께 보인다`() {
        val first = DiagnosticSnapshot(active = true, phase = DiagnosticPhase.CAPTURE, phaseStartedAt = 0, retryIndex = 0, retryLimit = 2)
        assertEquals("화면 캡처 중 · 0.5초", DiagnosticHud.format(first, 500)!!.lines()[0])
        val waiting = DiagnosticSnapshot(active = true, phase = DiagnosticPhase.ACTION_CONFIRM, phaseStartedAt = 0,
            phaseLimitMillis = 15_000, retryIndex = 2, retryLimit = 2)
        assertEquals("동작 전달 완료 · 결과 확인 중 · 6.0/15.0초", DiagnosticHud.format(waiting, 6_000)!!.lines()[0])
    }

    @Test fun `원문 기록 중이면 세션이 없어도 항상 표시한다`() {
        assertNull(DiagnosticHud.format(DiagnosticSnapshot(), 0))
        assertEquals("원문 기록 중", DiagnosticHud.format(DiagnosticSnapshot(), 0, rawText = true))
        val active = DiagnosticSnapshot(active = true, phase = DiagnosticPhase.REQUEST, phaseStartedAt = 0)
        assertEquals("원문 기록 중", DiagnosticHud.format(active, 1_000, rawText = true)!!.lines().last())
    }

    @Test fun `끝난 뒤에는 직전 종료 원인을 남기고 로그 실패를 함께 알린다`() {
        val ended = DiagnosticSnapshot(lastEnd = DiagnosticEnd("p-1", "FAILED", "OCR_EMPTY", DiagnosticPhase.READ, "results.read", 2, 2))
        assertEquals("직전 종료 FAILED · OCR_EMPTY · results.read · 재시도 2/2", DiagnosticHud.format(ended, 0))
        assertTrue(DiagnosticHud.format(ended, 0, logFailed = true)!!.endsWith("로그 기록 실패"))
        assertNull(DiagnosticHud.format(DiagnosticSnapshot(), 0))
    }
}
