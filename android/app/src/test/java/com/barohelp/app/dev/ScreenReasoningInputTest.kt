package com.barohelp.app.dev

import com.barohelp.app.accessibility.ObservedNode
import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.accessibility.ScreenOcr
import com.barohelp.app.dev.ScreenReasoningInput.Kind
import com.barohelp.app.dev.ScreenReasoningInput.Step
import com.barohelp.app.dev.ScreenReasoningInput.StepResult
import com.barohelp.app.dev.ScreenReasoningInput.Task
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import org.junit.Assert.*
import org.junit.Test

class ScreenReasoningInputTest {
    private fun b(l: Int, t: Int, r: Int, bt: Int) = ScreenBounds(l, t, r, bt)
    private fun node(text: String?, bounds: ScreenBounds, clickable: Boolean = false, enabled: Boolean = true,
                     checked: Boolean = false, editable: Boolean = false, scrollable: Boolean = false, description: String? = null) =
        ObservedNode(text, description, clickable, enabled, bounds, checked, editable, scrollable)
    private fun observation(vararg nodes: ObservedNode, ocr: ScreenOcr? = null, ocrFailure: EngineError? = null) =
        ScreenObservation(42, "com.korail.talk", nodes.toList(), ocr = ocr, ocrFailure = ocrFailure)

    @Test fun `같은 영역의 조작 노드는 한 요소로 묶고 글자를 읽은 순서로 잇는다`() {
        val dep = b(0, 100, 540, 200)
        val screen = ScreenReasoningInput.screen(observation(
            node(null, dep, clickable = true),
            node("출발", dep, clickable = true),
            node("서울", dep, clickable = true, description = "서울"),
        ), truncated = false)
        assertEquals(1, screen.elements.size)
        assertEquals("e1", screen.elements[0].id)
        assertEquals(Kind.BUTTON, screen.elements[0].kind)
        assertEquals("출발 · 서울", screen.elements[0].label)
        assertEquals(dep, screen.elements[0].bounds)
    }

    @Test fun `종류는 입력·누르기·스크롤 순으로 정하고 ID는 위에서 아래, 왼쪽에서 오른쪽 순서다`() {
        val screen = ScreenReasoningInput.screen(observation(
            node(null, b(0, 0, 1080, 2000), scrollable = true, description = "목록"),
            node("도착", b(540, 100, 1080, 200), clickable = true),
            node("출발", b(0, 100, 540, 200), clickable = true),
            node("역 이름", b(0, 50, 1080, 90), editable = true, clickable = true),
        ), truncated = true)
        assertEquals(listOf("목록", "역 이름", "출발", "도착"), screen.elements.map { it.label })
        assertEquals(listOf("e1", "e2", "e3", "e4"), screen.elements.map { it.id })
        assertEquals(listOf(Kind.SCROLL, Kind.INPUT, Kind.BUTTON, Kind.BUTTON), screen.elements.map { it.kind })
        assertTrue(screen.truncated)
        assertEquals("v42", screen.observationId)
    }

    @Test fun `이름 없는 요소는 빼고 개수를 세며 비활성·선택 상태를 남긴다`() {
        val screen = ScreenReasoningInput.screen(observation(
            node(null, b(0, 0, 100, 100), clickable = true),
            node("어른 1명", b(0, 200, 500, 300), clickable = true, checked = true),
            node("열차 조회", b(0, 400, 1080, 500), clickable = true, enabled = false),
        ), truncated = false)
        assertEquals(1, screen.omittedEmpty)
        assertEquals(listOf("e1", "e2"), screen.elements.map { it.id })
        assertTrue(screen.elements[0].selected)
        assertTrue(screen.elements[0].enabled)
        assertFalse(screen.elements[1].enabled)
    }

    @Test fun `조작할 수 없는 글자는 문맥으로 보내고 공백을 정리하며 요소와 겹치는 글자는 뺀다`() {
        val button = b(0, 300, 1080, 400)
        val screen = ScreenReasoningInput.screen(observation(
            node("11월 20일\n(금)", b(0, 200, 500, 250)),
            node("승차권 예매", b(0, 0, 1080, 80)),
            node("열차 조회", button, clickable = true),
            node("열차 조회", button),
            node("   ", b(0, 500, 10, 510)),
        ), truncated = false)
        assertEquals(listOf("승차권 예매", "11월 20일 (금)"), screen.texts.map { it.text })
        assertTrue(screen.texts.all { it.source == "a11y" })
        assertEquals("none", screen.ocr)
    }

    @Test fun `OCR 글자는 가장 작은 포함 요소의 ocrLabel로, 밖이면 문맥으로 보낸다`() {
        val list = b(0, 200, 1080, 2000)
        val card = b(0, 300, 1080, 450)
        val ocr = ScreenOcr(7, listOf(
            node("11:30", b(150, 340, 240, 360)),
            node("KTX 101", b(0, 310, 90, 330)),
            node("조회 결과", b(0, 100, 300, 140)),
        ))
        val screen = ScreenReasoningInput.screen(observation(
            node(null, list, scrollable = true, description = "결과 목록"),
            node(null, card, clickable = true),
            ocr = ocr,
        ), truncated = false)
        assertEquals("ok", screen.ocr)
        assertEquals(listOf("결과 목록", ""), screen.elements.map { it.label })
        assertNull(screen.elements[0].ocrLabel)
        assertEquals("KTX 101 · 11:30", screen.elements[1].ocrLabel)
        assertEquals(0, screen.omittedEmpty)
        assertEquals(listOf("조회 결과"), screen.texts.map { it.text })
        assertEquals("ocr", screen.texts.single().source)
    }

    @Test fun `이름 없는 스크롤 목록은 남기고 이름 없는 버튼만 뺀다`() {
        // 2026-11-17 SM-X520 코레일톡 결과 목록: 목록과 카드 모두 글자·설명이 없었다.
        val screen = ScreenReasoningInput.screen(observation(
            node(null, b(0, 477, 2304, 1356), scrollable = true),
            node(null, b(28, 498, 2276, 674), clickable = true),
            node("수정", b(2000, 60, 2200, 140), clickable = true),
        ), truncated = false)
        assertEquals(listOf("수정", ""), screen.elements.map { it.label })
        assertEquals(Kind.SCROLL, screen.elements[1].kind)
        assertEquals(1, screen.omittedEmpty)
    }

    @Test fun `같은 줄은 위쪽 좌표가 조금 달라도 왼쪽부터 번호를 붙인다`() {
        // 2026-11-17 SM-X520 홈: 바꾸기 버튼 top 291, 역 버튼 top 292.
        val screen = ScreenReasoningInput.screen(observation(
            node("출발역 서울 선택됨", b(63, 292, 1113, 376), clickable = true),
            node("출발역과 도착역 바꾸기", b(1110, 291, 1194, 375), clickable = true),
            node("도착역 부산 선택됨", b(1191, 292, 2241, 376), clickable = true),
            node("가는날", b(63, 400, 2241, 500), clickable = true),
        ), truncated = false)
        assertEquals(listOf("출발역 서울 선택됨", "출발역과 도착역 바꾸기", "도착역 부산 선택됨", "가는날"),
            screen.elements.map { it.label })
    }

    @Test fun `카드 경계를 조금 넘는 OCR 글자도 중심으로 카드에 붙이고 같은 줄은 왼쪽부터 잇는다`() {
        // 2026-11-17 SM-X520 결과 목록 OCR: 열차 이름 상자 left 25(카드 28), 출발 14:58 top 553·도착 17:47 top 551.
        val card = b(28, 948, 2276, 1124)
        val ocr = ScreenOcr(9, listOf(
            node("17:47", b(213, 1001, 312, 1033)),
            node("KTX 049", b(25, 950, 253, 979)),
            node("14:58", b(31, 1003, 131, 1033)),
            node("매진", b(2231, 1001, 2274, 1030)),
        ))
        val screen = ScreenReasoningInput.screen(observation(
            node(null, b(0, 477, 2304, 1356), scrollable = true),
            node(null, card, clickable = true),
            ocr = ocr,
        ), truncated = false)
        val cardElement = screen.elements.single { it.kind == Kind.BUTTON }
        assertEquals("KTX 049 · 14:58 · 17:47 · 매진", cardElement.ocrLabel)
        assertNull(screen.elements.single { it.kind == Kind.SCROLL }.ocrLabel)
    }

    @Test fun `요소 label이나 겹치는 접근성 글자와 같은 OCR 글자는 빼고 다른 글자만 남긴다`() {
        val ocr = ScreenOcr(4, listOf(
            node("수정", b(2010, 70, 2190, 130)),
            node("인원1명 일반 좌석", b(0, 300, 600, 340)),
            node("C무", b(900, 300, 960, 340)),
        ))
        val screen = ScreenReasoningInput.screen(observation(
            node("수정", b(2000, 60, 2200, 140), clickable = true),
            node("인원1명 일반  좌석", b(0, 300, 620, 340)),
            ocr = ocr,
        ), truncated = false)
        assertNull(screen.elements.single().ocrLabel)
        assertEquals(listOf("인원1명 일반 좌석" to "a11y", "C무" to "ocr"), screen.texts.map { it.text to it.source })
    }

    @Test fun `OCR 실패면 failed로 표시한다`() {
        val screen = ScreenReasoningInput.screen(observation(node("확인", b(0, 0, 100, 100), clickable = true),
            ocrFailure = EngineError.TIMEOUT), truncated = false)
        assertEquals("failed", screen.ocr)
    }

    @Test fun `사례 JSON은 정해진 조건만 쓰고 입력 A는 진행 기록 없이, 입력 B는 최근 3개까지 쓴다`() {
        val screen = ScreenReasoningInput.screen(observation(
            node("열차 \"조회\"", b(0, 0, 100, 100), clickable = true, enabled = false),
            node("승차권 예매", b(0, 200, 100, 300)),
        ), truncated = false)
        val conditions = TripConditions(departureStation = "서울", arrivalStation = "부산", travelDate = "2026-11-20",
            passengers = PassengerCounts(adult = 1, senior = 1), trainType = TrainType.KTX)
        val a = ScreenReasoningInput.caseJson("normal-001", Task.RESERVE, conditions, screen)
        assertTrue(a.contains("\"task\": \"reserve\","))
        assertTrue(a.contains("\"conditions\": {\"departureStation\": \"서울\", \"arrivalStation\": \"부산\", \"travelDate\": \"2026-11-20\", \"passengers\": {\"adult\": 1, \"senior\": 1}, \"trainType\": \"KTX\"}"))
        assertFalse(a.contains("departureAfter"))
        assertTrue(a.contains("{\"id\": \"e1\", \"kind\": \"button\", \"label\": \"열차 \\\"조회\\\"\", \"enabled\": false}"))
        assertTrue(a.contains("{\"text\": \"승차권 예매\", \"source\": \"a11y\"}"))
        assertFalse(a.contains("history"))
        assertFalse(a.contains("bounds"))

        val steps = (1..4).map { Step("click e$it", "단계 $it", StepResult.CHANGED) }
        val bJson = ScreenReasoningInput.caseJson("normal-001", Task.CHECK_TICKET, conditions, screen, steps)
        assertTrue(bJson.contains("\"task\": \"check-ticket\","))
        assertTrue(bJson.contains("{\"sent\": \"click e3\", \"label\": \"단계 3\", \"result\": \"changed\"}"))
        assertFalse(bJson.contains("click e4"))
    }

    @Test fun `덤프용 화면 JSON은 뺀 요소 수와 빈 목록을 쓴다`() {
        val json = ScreenReasoningInput.dumpJson(ScreenReasoningInput.screen(observation(
            node(null, b(0, 0, 100, 100), clickable = true)), truncated = false))
        assertTrue(json.contains("\"omittedEmptyElements\": 1,"))
        assertTrue(json.contains("\"elements\": [],"))
        assertTrue(json.contains("\"texts\": []"))
    }
}
