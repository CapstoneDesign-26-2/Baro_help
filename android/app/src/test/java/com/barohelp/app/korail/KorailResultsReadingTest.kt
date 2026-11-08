package com.barohelp.app.korail

import com.barohelp.app.accessibility.*
import com.barohelp.app.engine.*
import com.barohelp.app.session.*
import org.junit.Assert.*
import org.junit.Test

class KorailResultsReadingTest {
    private val c = TripConditionPolicy.plan(TripConditions("서울", "부산", "2030-11-20", "00:00", PassengerCounts(adult = 1))).conditions
    private fun screen(vararg labels: String) = ScreenObservation(1, KorailFlowRules.PACKAGE,
        labels.mapIndexed { i, s -> line(s, 0, i * 30) } + ObservedNode(null, null, false, true, ScreenBounds(0, 100, 1000, 1900), scrollable = true),
        7, ScreenBounds(0, 0, 1000, 2000))
    private fun line(s: String, x: Int, y: Int) = ObservedNode(s, null, true, true, ScreenBounds(x, y, x + 90, y + 20))
    private fun card(status: String) = ScreenOcr(42, listOf(line("KTX 031", 0, 300), line("11:58", 0, 340), line("14:42", 150, 340),
        line("서울", 0, 370), line("부산", 150, 370), line("일반실", 700, 410), line(status, 800, 410)))
    private fun top() = screen("수정", "출발 빠른 순", "가는날", "2030년 11월 20일 00:00시 이후")
    private fun primed(): KorailFlowRules {
        val r = KorailFlowRules(nowMillis = { 0 })
        r.step(c, screen("출발역 서울 선택됨", "도착역 부산 선택됨", "가는날, 2030년 11월 20일 0시 이후",
            "인원, 어른 1명", "좌석, 일반 좌석", "열차 조회"))
        r.step(c, screen("선택된 옵션", "인접역 포함 설정", "서울·용산 - 수서 함께 보기 포함 설정", "선택 완료"))
        return r
    }
    @Test fun `검증한 목록을 스크롤해 헤더가 없어져도 OCR과 후보 선택을 이어간다`() {
        val r = primed()
        val scroll = (r.step(c, top().copy(ocr = card("매진"))) as RuleDecision.Next).step
        val lower = screen("수정").copy(version = 2)
        assertTrue(scroll.expected.isMetBy(lower))
        assertTrue(r.needsOcr(lower))
        assertEquals("031 열차 선택", (r.step(c, lower.copy(ocr = card("53,700원"))) as RuleDecision.Next).step.title)
    }
    @Test fun `새 세션 다른 창 변경 조건과 별도 화면에는 조회 맥락을 재사용하지 않는다`() {
        val r = primed()
        r.step(c, top().copy(ocr = card("매진")))
        val lower = screen("수정")
        assertFalse(r.needsOcr(lower.copy(windowId = 8)))
        assertFalse(r.needsOcr(screen("수정", "좌석 선택")))
        assertFalse(r.needsOcr(screen("다른 화면")))
        assertTrue(r.step(c.copy(arrivalStation = "대전"), lower) is RuleDecision.Unrecognized)
        assertFalse(r.needsOcr(lower))
        r.step(c, top().copy(ocr = card("매진")))
        r.reset()
        assertFalse(r.needsOcr(lower))
        assertFalse(KorailFlowRules(nowMillis = { 0 }).needsOcr(lower))
    }
    @Test fun `다시 보이는 날짜가 다르면 저장된 조회 조건을 폐기한다`() {
        val r = primed()
        r.step(c, top().copy(ocr = card("매진")))
        val changed = screen("수정", "출발 빠른 순", "가는날", "2030년 11월 21일 00:00시 이후")
        assertEquals("가는날", (r.step(c, changed) as RuleDecision.Next).step.target.label)
        assertFalse(r.needsOcr(screen("수정")))
    }
    @Test fun `정렬 헤더가 다시 보이는데 출발 빠른 순이 아니면 검증 맥락을 폐기한다`() {
        val r = primed()
        r.step(c, top().copy(ocr = card("매진")))
        assertTrue(r.step(c, screen("수정", "가는날", "2030년 11월 20일 00:00시 이후")) is RuleDecision.Unsupported)
        assertFalse(r.needsOcr(screen("수정")))
    }
    @Test fun `빈 인식과 읽기 오류는 재시도하고 미연결은 즉시 구분한다`() {
        val r = primed()
        assertTrue(r.step(c, top()) is RuleDecision.Unrecognized)
        assertTrue(r.step(c, top().copy(ocrFailure = EngineError.TIMEOUT)) is RuleDecision.Unrecognized)
        assertTrue(r.step(c, top().copy(ocrFailure = EngineError.NOT_AVAILABLE)) is RuleDecision.Unsupported)
    }
    @Test fun `스크롤 뒤 앞 페이지와 겹치는 카드가 없으면 뒤 열차를 고르지 않는다`() {
        val r = primed()
        val first = ScreenOcr(41, card("매진").nodes.map { if (it.text == "KTX 031") it.copy(text = "KTX 031") else it })
        r.step(c, top().copy(ocr = first))
        fun later(number: String) = ScreenOcr(43, listOf(line("KTX $number", 0, 300), line("15:00", 0, 340), line("17:42", 150, 340),
            line("서울", 0, 370), line("부산", 150, 370), line("일반실", 700, 410), line("53,700원", 800, 410)))
        val jumped = screen("수정").copy(version = 2, ocr = later("099"))
        assertEquals("CARD_GAP", (r.nextStep(c, jumped) as RuleDecision.Unrecognized).code)
        val overlapping = screen("수정").copy(version = 3, ocr = ScreenOcr(44, card("매진").nodes.map { it.copy(bounds = it.bounds.copy(top = it.bounds.top - 200, bottom = it.bounds.bottom - 200)) } + later("099").nodes))
        assertEquals("099 열차 선택", (r.nextStep(c, overlapping) as RuleDecision.Next).step.title)
    }

    @Test fun `F09 같은 매진 관찰을 실제 스크롤 없이 반복 평가해도 탐색 횟수를 소비하지 않는다`() {
        val r = primed()
        val same = top().copy(ocr = card("매진"))
        val decisions = (1..21).map { r.nextStep(c, same) }
        assertTrue(decisions.all { it is RuleDecision.Next && it.step.title == "다음 열차 확인" })
        val shifted = (1..21).map { r.nextStep(c, same.copy(version = 1L + it)) }
        assertTrue(shifted.all { it is RuleDecision.Next && it.step.title == "다음 열차 확인" })
    }

    /** 판단한 단계를 실행·수락한 것으로 확정한다. 세션의 SENT·안내 관찰·수락과 같다. */
    private fun KorailFlowRules.step(c: TripConditions, o: ScreenObservation) = nextStep(c, o).also { d ->
        if (d is RuleDecision.Next) d.step.onExecuted?.invoke() else commit()
    }
}
