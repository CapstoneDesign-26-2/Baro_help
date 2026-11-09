package com.barohelp.app.korail

import com.barohelp.app.accessibility.*
import com.barohelp.app.engine.*
import com.barohelp.app.session.*
import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class KorailFlowRulesTest {
    private val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("Asia/Seoul")
    }.parse("2026-11-06 13:20")!!.time
    private val c = TripConditionPolicy.plan(TripConditions("서울", "부산", "2026-11-07", "09:30", PassengerCounts(adult = 1))).conditions

    @Test fun `다른 패키지 미확인 화면과 예약 이후 화면에서 임의 조작하지 않는다`() {
        val rules = KorailFlowRules { now }
        for (o in listOf(screen("로그인"), screen("결제하기"), screen("서울").copy(packageName = "other"))) {
            val decision = rules.step(c, o)
            assertTrue(decision is RuleDecision.Unsupported || decision is RuleDecision.Unrecognized)
        }
    }
    @Test fun `실제 폼과 요청의 역이 다르면 역 선택부터 진행한다`() {
        val o = screen("출발역 부산 선택됨", "도착역 서울 선택됨", "좌석, 일반 좌석, 버튼", "인원, 어른 1명, 버튼", "열차 조회")
        val step = (KorailFlowRules { now }.step(c, o) as RuleDecision.Next).step
        assertEquals("출발역 부산 선택됨", step.target.label)
        assertFalse(step.expected.isMetBy(o))
        assertTrue(step.expected.isMetBy(screen("출발역 선택")))
    }
    @Test fun `달력은 요청한 날짜와 정수 시각을 선택한 뒤 적용한다`() {
        val rules = KorailFlowRules { now }
        val o = screen("가는날 선택", "2026년 11월", "11월 7일 (토)", "9시", "선택 완료")
        val date = (rules.step(c, o) as RuleDecision.Next).step
        assertEquals("11월 7일 (토)", date.target.label)
        val selectedDate = o.copy(nodes = o.nodes.map { if (it.text == "11월 7일 (토)") it.copy(checked = true) else it })
        assertEquals("9시", (rules.step(c, selectedDate) as RuleDecision.Next).step.target.label)
        val both = selectedDate.copy(nodes = selectedDate.nodes.map { if (it.text == "9시") it.copy(checked = true) else it })
        assertEquals("선택 완료", (rules.step(c, both) as RuleDecision.Next).step.target.label)
        assertEquals("09:30", c.departureAfter)
    }
    @Test fun `F29 달력이 닫히는 중 일부 항목만 보이면 지원 불가로 끝내지 않고 다시 읽는다`() {
        val rules = KorailFlowRules { now }
        val closing = listOf(
            screen("가는날 선택") to "CALENDAR_MONTH_UNKNOWN",
            screen("가는날 선택", "2026년 11월") to "DATE_UNAVAILABLE",
            screen("가는날 선택", "2026년 10월") to "TARGET_MISSING",
        )
        for ((o, code) in closing) assertEquals(code, (rules.step(c, o) as RuleDecision.Unrecognized).code)
        val dayAndHour = screen("가는날 선택", "2026년 11월", "11월 7일 (토)", "9시").let { s ->
            s.copy(nodes = s.nodes.map { if (it.text == "11월 7일 (토)" || it.text == "9시") it.copy(checked = true) else it })
        }
        assertEquals("TARGET_MISSING", (rules.step(c, dayAndHour) as RuleDecision.Unrecognized).code)
        // 같은 달력이 다 보이면 기존 판단 그대로 진행한다.
        assertEquals("선택 완료", (rules.step(c, dayAndHour.copy(nodes = dayAndHour.nodes + screen("", "", "", "", "선택 완료").nodes.last())) as RuleDecision.Next).step.target.label)
    }
    @Test fun `새 세션에서 기존 결과나 선택 패널을 완료로 재사용하지 않는다`() {
        val rules = KorailFlowRules { now }
        assertEquals("수정", (rules.step(c, screen("출발 빠른 순", "가는날", "수정")) as RuleDecision.Next).step.target.label)
        assertTrue(rules.step(c, screen("KTX 024", "좌석 선택", "바로 예매")) is RuleDecision.Unsupported)
        rules.reset()
        assertFalse(rules.needsOcr(screen("출발 빠른 순", "가는날")))
    }
    @Test fun `역 검색창에 입력한 글자를 실제 역 검색 결과로 착각하지 않는다`() {
        val input = ObservedNode("부산", null, true, true, ScreenBounds(0, 0, 100, 30), editable = true)
        val result = ObservedNode("부산", null, true, true, ScreenBounds(0, 40, 100, 80))
        val o = screen("도착역 선택").copy(nodes = screen("도착역 선택").nodes + input + result)
        val step = (KorailFlowRules { now }.step(c, o) as RuleDecision.Next).step
        assertEquals(result.bounds, step.target.bounds)
    }
    @Test fun `울산 검색 결과의 통도사 표기는 선택하고 북울산은 선택하지 않는다`() {
        val conditions = c.copy(departureStation = "울산")
        val base = screen("출발역 선택")
        val input = ObservedNode("울산", null, true, true, ScreenBounds(0, 40, 100, 70), editable = true)
        val result = ObservedNode("울산(통도사)", null, true, true, ScreenBounds(0, 80, 100, 110))
        val other = ObservedNode("북울산", null, true, true, ScreenBounds(0, 120, 100, 150))
        val searching = (KorailFlowRules { now }.step(conditions, base.copy(nodes = base.nodes + input + result + other)) as RuleDecision.Next).step
        assertEquals(result.bounds, searching.target.bounds)
        assertFalse(searching.expected.isMetBy(base.copy(nodes = base.nodes + input + other)))
        assertTrue(searching.expected.isMetBy(screen("출발역 울산(통도사) 선택됨")))
    }
    @Test fun `통도사 표기로 선택된 울산역을 다시 선택하지 않는다`() {
        val conditions = c.copy(departureStation = "울산")
        val form = screen("출발역 울산(통도사) 선택됨", "도착역 부산 선택됨", "가는날, 2026년 11월 7일 (토) 9시 이후, 버튼",
            "인원, 어른 1명, 버튼", "좌석, 일반 좌석, 버튼", "열차 조회")
        val step = (KorailFlowRules { now }.step(conditions, form) as RuleDecision.Next).step
        assertNotEquals("출발역 울산(통도사) 선택됨", step.target.label)
    }
    @Test fun `이미 선택돼 클릭 불가인 라디오 항목도 상태로 읽고 다음 옵션으로 진행한다`() {
        val o = screen("선택된 옵션", "전체 열차", "환승 여부").let { s ->
            s.copy(nodes = s.nodes.map { if (it.text == "전체 열차") it.copy(clickable = false, checked = true) else it })
        }
        val step = (KorailFlowRules { now }.step(c, o) as RuleDecision.Next).step
        assertEquals("환승 여부", step.target.label)
    }

    @Test fun `인원이 맞으면 화면 밖 적용 버튼을 찾아 스크롤하고 복귀한 승객 구성을 확인한다`() {
        val rules = KorailFlowRules { now }
        val names = listOf("어른", "어린이", "유아", "경로", "중증장애인", "경증장애인")
        val people = screen("인원 선택").copy(nodes = screen("인원 선택").nodes + names.flatMapIndexed { i, name ->
            val y = 100 + i * 100
            listOf(
                ObservedNode("$name 인원증가", null, true, true, ScreenBounds(180, y, 210, y + 30)),
                ObservedNode(if (name == "어른") "1" else "0", null, false, true, ScreenBounds(140, y, 170, y + 30)),
            )
        } + ObservedNode(null, null, false, true, ScreenBounds(0, 50, 300, 750), scrollable = true),
            windowBounds = ScreenBounds(0, 0, 300, 800))
        val searching = (rules.step(c, people) as RuleDecision.Next).step
        assertTrue(searching.action is ScreenAction.Scroll)
        // 스크롤 후에는 위쪽 인원 행이 가려져도 적용 버튼을 찾아 진행한다.
        val apply = (rules.step(c, screen("인원 선택", "선택 완료")) as RuleDecision.Next).step
        assertEquals("선택 완료", apply.target.label)
        assertFalse(apply.expected.isMetBy(screen("인원, 어른 2명, 버튼")))
        assertTrue(apply.expected.isMetBy(screen("인원, 어른 1명, 버튼")))
        rules.reset()
        // 새 세션은 이전 인원 확인을 재사용하지 않고 인원 버튼부터 다시 읽는다(적용 버튼을 누르지 않음).
        assertEquals("TARGET_MISSING", (rules.step(c, screen("인원 선택", "선택 완료")) as RuleDecision.Unrecognized).code)
    }
    @Test fun `인원이 맞았는데 적용 버튼과 스크롤 대상이 모두 안 보이면 끝내지 않고 다시 읽는다`() {
        val rules = KorailFlowRules { now }
        val names = listOf("어른", "어린이", "유아", "경로", "중증장애인", "경증장애인")
        val people = screen("인원 선택").copy(nodes = screen("인원 선택").nodes + names.flatMapIndexed { i, name ->
            val y = 100 + i * 100
            listOf(
                ObservedNode("$name 인원증가", null, true, true, ScreenBounds(180, y, 210, y + 30)),
                ObservedNode(if (name == "어른") "1" else "0", null, false, true, ScreenBounds(140, y, 170, y + 30)),
            )
        }, windowBounds = ScreenBounds(0, 0, 300, 800))
        assertEquals("SCROLL_TARGET_MISSING", (rules.step(c, people) as RuleDecision.Unrecognized).code)
    }
    @Test fun `안내 제안만으로 옵션 탭을 앞당기지 않고 실제 전환 전에는 같은 안내를 유지한다`() {
        val rules = KorailFlowRules { now }
        val o = screen("선택된 옵션", "전체 열차", "환승 여부").let { s ->
            s.copy(nodes = s.nodes.map { if (it.text == "전체 열차") it.copy(checked = true) else it })
        }
        repeat(2) { assertEquals("환승 여부", (rules.step(c, o) as RuleDecision.Next).step.target.label) }
        val transit = screen("선택된 옵션", "직통", "환승", "조회옵션").let { s ->
            s.copy(nodes = s.nodes.map { if (it.text == "직통") it.copy(checked = true) else it })
        }
        repeat(2) { assertEquals("조회옵션", (rules.step(c, transit) as RuleDecision.Next).step.target.label) }
    }

    @Test fun `조회 옵션 전환은 두 토글이 모두 보일 때까지 기다린다`() {
        val rules = KorailFlowRules { now }
        val partial = screen("선택된 옵션", "인접역 포함 설정", "선택 완료")
        assertTrue(rules.step(c, partial) is RuleDecision.Unrecognized)
        val complete = screen("선택된 옵션", "인접역 포함 설정", "서울·용산 - 수서 함께 보기 포함 설정", "선택 완료")
        assertEquals("선택 완료", (rules.step(c, complete) as RuleDecision.Next).step.target.label)
    }

    private fun screen(vararg labels: String) = ScreenObservation(1, KorailFlowRules.PACKAGE, labels.mapIndexed { i, s ->
        ObservedNode(s, null, true, true, ScreenBounds(0, i * 40, 200, i * 40 + 30))
    })

    /** 판단한 단계를 실행·수락한 것으로 확정한다. 세션의 SENT·안내 관찰·수락과 같다. */
    private fun KorailFlowRules.step(c: TripConditions, o: ScreenObservation) = nextStep(c, o).also { d ->
        if (d is RuleDecision.Next) d.step.onExecuted?.invoke() else commit()
    }
}
