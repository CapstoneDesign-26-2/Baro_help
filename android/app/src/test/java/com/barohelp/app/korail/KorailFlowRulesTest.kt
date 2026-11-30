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
    @Test fun `예약 취소 확인 창을 일반 안내로 닫지 않는다`() {
        val rules = KorailFlowRules { now }
        for (prompt in listOf("예약된 승차권을 취소 하시겠습니까?", "예약을 취소하시겠습니까?")) {
            val partial = screen(prompt, "확인")
            assertEquals("reservation_cancel_confirmation", rules.screenKind(partial))
            assertTrue(rules.step(c, partial) is RuleDecision.Unrecognized)
            assertTrue(rules.nextStep(TripTask.CANCEL_RESERVATION, TripConditions(), partial) is RuleDecision.Unrecognized)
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
    @Test fun `말하지 않은 날짜와 시간은 달력을 연 뒤 사용자가 고르고 바뀐 적용 표시만 바로 읽는다`() {
        val rules = KorailFlowRules { now }
        val open = c.copy(travelDate = null, departureAfter = null)
        // 현재 시각 표시(기본값)에서 달력을 열고, 앱은 달력의 날짜·시각을 누르지 않고 사용자를 기다린다.
        val first = rules.step(open, scheduleForm("2026년 11월 6일 (금) 13:20")) as RuleDecision.Next
        assertEquals("출발 날짜와 시간 고르기", first.step.title)
        assertTrue(first.step.expected.isMetBy(screen("가는날 선택")))
        val wait = rules.step(open, CALENDAR) as RuleDecision.UserAction
        assertEquals("원하는 날짜와 시간을 골라 주세요", wait.title)
        assertFalse(wait.body.contains("B를 누르면"))
        assertFalse(wait.expected.isMetBy(CALENDAR))
        assertTrue(wait.expected.isMetBy(scheduleForm("2026년 11월 20일 (금) 14시 이후")))
        assertEquals(RuleDecision.ScheduleChosen("2026-11-20", "14:00"), rules.step(open, scheduleForm("2026년 11월 20일 (금) 14시 이후")))
        // 반영 뒤에는 기존 대조로 이어 간다.
        val chosen = open.copy(travelDate = "2026-11-20", departureAfter = "14:00")
        assertFalse(rules.step(chosen, scheduleForm("2026년 11월 20일 (금) 14시 이후")).let { it is RuleDecision.ScheduleChosen || it is RuleDecision.Recover })
        // 다음 날의 0시 적용도 그대로 읽는다(실기기 관찰: 다음날 선택 시 0시).
        val zero = KorailFlowRules { now }
        zero.step(open, scheduleForm("2026년 11월 6일 (금) 13:20")); zero.step(open, CALENDAR)
        assertEquals(RuleDecision.ScheduleChosen("2026-11-21", "00:00"), zero.step(open, scheduleForm("2026년 11월 21일 (토) 0시 이후")))
    }
    @Test fun `이전에 적용된 표시가 그대로면 바로 받지 않고 닫힘을 기다린 뒤 사용자 확인을 받는다`() {
        val rules = KorailFlowRules { now }
        val open = c.copy(travelDate = null, departureAfter = null)
        val stale = scheduleForm("2026년 11월 7일 (토) 9시 이후")
        // 요청 전의 적용 표시(이전 사용)는 이번 선택으로 보지 않고 달력부터 연다.
        assertEquals("출발 날짜와 시간 고르기", (rules.step(open, stale) as RuleDecision.Next).step.title)
        rules.step(open, CALENDAR)
        repeat(2) { assertEquals("SCHEDULE_SETTLING", (rules.step(open, stale) as RuleDecision.Unrecognized).code) }
        val confirm = rules.step(open, stale) as RuleDecision.Recover
        assertEquals(RecoveryReason.SCHEDULE_CONFIRM, confirm.reason)
        assertEquals("SCHEDULE_UNCHANGED", confirm.code)
        // 확인 카드에서 다시 확인하면 보이는 표시를 받는다.
        assertEquals(RuleDecision.ScheduleChosen("2026-11-07", "09:00"), rules.step(open, stale))
        // 달력이 이미 열린 상태에서 시작해 이전 표시를 모르면 바뀐 것처럼 보여도 확인을 받는다.
        val unknown = KorailFlowRules { now }
        unknown.step(open, CALENDAR)
        val picked = scheduleForm("2026년 11월 20일 (금) 14시 이후")
        repeat(2) { unknown.step(open, picked) }
        assertEquals("SCHEDULE_BEFORE_UNKNOWN", (unknown.step(open, picked) as RuleDecision.Recover).code)
        // 확인 중 달력에서 새로 고르면 바뀐 표시를 받는다.
        val changedAfterConfirm = KorailFlowRules { now }
        changedAfterConfirm.step(open, stale); changedAfterConfirm.step(open, CALENDAR)
        repeat(3) { changedAfterConfirm.step(open, stale) }
        assertEquals(RuleDecision.ScheduleChosen("2026-11-20", "14:00"), changedAfterConfirm.step(open, picked))
    }
    @Test fun `고르지 않고 달력을 닫으면 다시 열지 않고 사용자의 다시 확인 뒤에 달력부터 안내한다`() {
        val rules = KorailFlowRules { now }
        val open = c.copy(travelDate = null, departureAfter = null)
        val untouched = scheduleForm("2026년 11월 6일 (금) 13:20")
        rules.step(open, untouched); rules.step(open, CALENDAR)
        // 닫히는 중의 이전 표시는 두 번 더 읽는다. 그동안 바뀐 표시가 보이면 받는다.
        assertEquals("SCHEDULE_SETTLING", (rules.step(open, untouched) as RuleDecision.Unrecognized).code)
        assertEquals(RuleDecision.ScheduleChosen("2026-11-07", "15:00"), rules.step(open, scheduleForm("2026년 11월 7일 (토) 15시 이후")))
        val closed = KorailFlowRules { now }
        closed.step(open, untouched); closed.step(open, CALENDAR)
        repeat(2) { closed.step(open, untouched) }
        val notChosen = closed.step(open, untouched) as RuleDecision.Recover
        assertEquals(RecoveryReason.SCHEDULE_NOT_CHOSEN, notChosen.reason)
        assertNull(notChosen.backTarget)
        assertEquals("출발 날짜와 시간 고르기", (closed.step(open, untouched) as RuleDecision.Next).step.title)
        // reset 뒤에는 이전 세션의 요청을 재사용하지 않는다.
        closed.reset()
        assertTrue(closed.step(open, scheduleForm("2026년 11월 20일 (금) 14시 이후")) is RuleDecision.Next)
    }
    @Test fun `말한 날짜만 있으면 날짜는 앱이 맞추고 시간만 사용자가 고르며 말한 시간만 있으면 날짜를 고르게 한다`() {
        val rules = KorailFlowRules { now }
        val calendar = screen("가는날 선택", "2026년 11월", "11월 7일 (토)", "9시", "선택 완료")
        val noTime = c.copy(departureAfter = null)
        assertEquals("11월 7일 (토)", (rules.step(noTime, calendar) as RuleDecision.Next).step.target.label)
        val dateChecked = calendar.copy(nodes = calendar.nodes.map { if (it.text == "11월 7일 (토)") it.copy(checked = true) else it })
        val wait = rules.step(noTime, dateChecked) as RuleDecision.UserAction
        assertEquals("원하는 시간을 골라 주세요", wait.title)
        assertTrue(wait.body.startsWith("11월 7일은 맞춰 두었어요."))
        assertEquals("원하는 날짜를 골라 주세요", (rules.step(c.copy(travelDate = null), calendar) as RuleDecision.UserAction).title)
    }
    @Test fun `실기기 조회 조건 수정처럼 날짜 항목이 없는 폼에서는 이전 날짜로 조회하지 않는다`() {
        val rules = KorailFlowRules { now }
        val form = screen("조회 조건 수정", "수정 취소", "출발역 서울 선택됨", "도착역 부산 선택됨",
            "인원, 어른 1명, 버튼", "좌석, 일반 좌석, 버튼", "열차 조회")
        val decision = rules.nextStep(c, form) as RuleDecision.Recover
        assertEquals(RecoveryReason.DATE_UNVERIFIED, decision.reason)
        assertEquals("FORM_DATE_MISSING", decision.code)
        rules.commit()
        // 홈으로 돌아오면 기존 날짜와 요청을 대조해 달력부터 안내한다.
        val home = form.copy(nodes = form.nodes + ObservedNode(null, "가는날, 2026년 11월 6일 (금) 13:20, 버튼",
            true, true, ScreenBounds(0, 500, 200, 530)))
        assertEquals("출발 날짜와 시간 설정", (rules.nextStep(c, home) as RuleDecision.Next).step.title)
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
        assertTrue(rules.step(c, screen("KTX 024", "좌석 선택", "바로 예매")) is RuleDecision.Recover)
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
    @Test fun `여러 유형 승객은 조회 화면이 합계만 보여도 인원 화면에서 확인한 뒤에는 다시 열지 않는다`() {
        // 실기기: 어른 1·경로 1을 적용하면 조회 화면 인원 칸은 '인원, 2명, 버튼'처럼 합계만 보인다(2026-11-23 SM-X520).
        val rules = KorailFlowRules { now }
        val mixed = TripConditionPolicy.plan(TripConditions("서울", "부산", "2026-11-07", "09:30",
            PassengerCounts(adult = 1, senior = 1))).conditions
        fun form(people: String) = screen("출발역 서울 선택됨", "도착역 부산 선택됨", "가는날, 2026년 11월 7일 (토) 9시 이후, 버튼",
            people, "좌석, 일반 좌석, 버튼", "열차 조회")
        // 인원 화면에서 확인하기 전에는 합계만으로 인정하지 않고 인원 화면을 연다.
        assertEquals("인원, 2명, 버튼", (rules.step(mixed, form("인원, 2명, 버튼")) as RuleDecision.Next).step.target.label)
        val names = listOf("어른", "어린이", "유아", "경로", "중증장애인", "경증장애인")
        val sheet = screen("인원 선택", "선택 완료").let { base ->
            base.copy(nodes = base.nodes + names.flatMapIndexed { i, name ->
                val y = 300 + i * 100
                listOf(
                    ObservedNode("$name 인원증가", null, true, true, ScreenBounds(180, y, 210, y + 30)),
                    ObservedNode(if (name == "어른" || name == "경로") "1" else "0", null, false, true, ScreenBounds(140, y, 170, y + 30)),
                )
            })
        }
        val apply = (rules.step(mixed, sheet) as RuleDecision.Next).step
        assertEquals("선택 완료", apply.target.label)
        assertTrue(apply.expected.isMetBy(form("인원, 2명, 버튼")))
        assertFalse(apply.expected.isMetBy(form("인원, 3명, 버튼")))
        // 확인한 구성의 합계가 보이면 인원 화면을 다시 열지 않고 다음 단계로 간다(전에는 여기서 인원 화면을 끝없이 다시 열었다).
        assertEquals("열차 조회", (rules.nextStep(mixed, form("인원, 2명, 버튼")) as RuleDecision.Next).step.target.label)
        // 합계가 다르면 다시 인원 화면부터 확인한다.
        assertEquals("인원, 3명, 버튼", (rules.nextStep(mixed, form("인원, 3명, 버튼")) as RuleDecision.Next).step.target.label)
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

    @Test fun `복구의 확인 버튼은 관찰한 조회 수정 취소 창에서만 제공한다`() {
        val rules = KorailFlowRules { now }
        // 실제 debug 구성과 같은 nextStep 전달 래퍼를 지나도 판단 결과에 복구 대상이 남는다.
        val wrapped = HelpFlowRules { conditions, o -> rules.nextStep(conditions, o) }
        val decision = wrapped.nextStep(c, screen("출발역 서울 선택됨", "도착역 부산 선택됨", "좌석, 일반 좌석, 버튼", "수정 취소")) as RuleDecision.Recover
        val target = decision.backTarget!!
        val notice = screen("수정 취소 확인", "조회 조건 수정을 취소하시겠습니까? 수정을 취소하면 수정 중이던 내용은 반영되지 않습니다.", "네", "아니오")
        assertEquals("네", target(notice)?.label)
        assertNull(target(screen("결제 확인", "네")))
        assertNull(target(screen("수정 취소 확인", "네")))
        assertNull(target(notice.copy(packageName = "other")))
    }

    @Test fun `이미 맞는 선택은 어느 탭으로 돌아가도 적용 버튼을 안내한다`() {
        val rules = KorailFlowRules { now }
        val tabs = listOf(
            screen("전체 열차", "환승 여부", "조회옵션"),
            screen("직통", "환승", "열차 종류", "조회옵션"),
            screen("인접역 포함 설정", "서울·용산 - 수서 함께 보기 포함 설정", "열차 종류", "환승 여부"),
        )
        // 전체 → 직통 → 전체, 조회옵션 → 전체 모두 같은 현재 선택값을 유지한다.
        for (index in listOf(0, 1, 0, 2, 0)) {
            val step = (rules.step(c, withOptionSummary(tabs[index])) as RuleDecision.Next).step
            assertEquals("선택 완료", step.target.label)
            assertTrue(step.title.contains("이미 맞아요"))
            assertFalse(step.expected.isMetBy(withOptionSummary(tabs[index])))
            assertTrue(step.expected.isMetBy(screen("출발 빠른 순", "가는날", "수정")))
        }
    }

    @Test fun `직통은 이미 맞고 포함 옵션만 다르면 직통 탭을 반복하지 않는다`() {
        val rules = KorailFlowRules { now }
        val o = withOptionSummary(screen("전체 열차", "환승 여부", "조회옵션"), adjacent = "인접역 포함")
        assertEquals("조회옵션", (rules.step(c, o) as RuleDecision.Next).step.target.label)
    }

    @Test fun `앞 탭에서 실제 선택을 바꾸면 다음 판단은 바뀐 결과를 다시 대조한다`() {
        val rules = KorailFlowRules { now }
        assertEquals("선택 완료", (rules.step(c, withOptionSummary(screen("조회옵션", "열차 종류", "환승 여부"))) as RuleDecision.Next).step.target.label)
        val changedTrain = withOptionSummary(screen("조회옵션", "열차 종류", "환승 여부"), type = "KTX")
        assertEquals("열차 종류", (rules.step(c, changedTrain) as RuleDecision.Next).step.target.label)
        val changedDirect = withOptionSummary(screen("전체 열차", "조회옵션", "환승 여부"), direct = "환승")
        assertEquals("환승 여부", (rules.step(c, changedDirect) as RuleDecision.Next).step.target.label)
        val changedToggle = withOptionSummary(screen("전체 열차", "조회옵션", "환승 여부"), suseo = "서울·용산 - 수서 함께 보기 포함")
        assertEquals("조회옵션", (rules.step(c, changedToggle) as RuleDecision.Next).step.target.label)
    }

    @Test fun `화면 위쪽의 후보 글자와 불완전 요약은 완료 근거가 아니다`() {
        val o = withOptionSummary(screen("전체 열차", "직통", "조회옵션", "환승 여부"))
        val incomplete = o.copy(nodes = o.nodes.filterNot { it.text == "인접역 미포함" })
        val decision = KorailFlowRules { now }.nextStep(c, incomplete)
        assertNotEquals("선택 완료", (decision as? RuleDecision.Next)?.step?.target?.label)
        val ambiguous = o.copy(nodes = o.nodes + ObservedNode("KTX", null, false, true, ScreenBounds(200, 540, 250, 570)))
        assertNotEquals("선택 완료", (KorailFlowRules { now }.nextStep(c, ambiguous) as? RuleDecision.Next)?.step?.target?.label)
    }

    @Test fun `미확정 판단과 reset 뒤에는 과거 옵션 완료를 재사용하지 않는다`() {
        val rules = KorailFlowRules { now }
        rules.nextStep(c, withOptionSummary(screen("전체 열차", "조회옵션", "환승 여부")))
        val changed = withOptionSummary(screen("전체 열차", "조회옵션", "환승 여부"), direct = "환승")
        assertEquals("환승 여부", (rules.nextStep(c, changed) as RuleDecision.Next).step.target.label)
        rules.reset()
        assertEquals("환승 여부", (rules.nextStep(c, changed) as RuleDecision.Next).step.target.label)
        assertEquals("KTX", (rules.nextStep(c.copy(trainType = TrainType.KTX), withOptionSummary(screen("전체 열차", "KTX", "조회옵션", "환승 여부"))) as RuleDecision.Next).step.target.label)
    }

    @Test fun `요약과 실제 토글이 충돌하면 적용하지 않는다`() {
        val toggles = screen("인접역 포함 설정", "서울·용산 - 수서 함께 보기 포함 설정").let { o ->
            o.copy(nodes = o.nodes.map { if (it.text == "인접역 포함 설정") it.copy(checked = true) else it })
        }
        val decision = KorailFlowRules { now }.nextStep(c, withOptionSummary(toggles))
        assertEquals("OPTIONS_STATE_CONFLICT", (decision as RuleDecision.Unrecognized).code)
    }

    @Test fun `안내 창은 문구가 아니라 버튼 구성으로 알아보고 보지 않기가 아닌 확인을 누른다`() {
        val rules = KorailFlowRules { now }
        assertEquals("notice_popup", rules.screenKind(JEONJU_NOTICE))
        val step = (rules.nextStep(c, JEONJU_NOTICE) as RuleDecision.Next).step
        assertEquals("확인", step.target.label)
        assertEquals("코레일톡 안내 확인", step.title)
        assertFalse(step.expected.isMetBy(JEONJU_NOTICE))
        assertTrue(step.expected.isMetBy(screen("출발 빠른 순", "가는날", "수정")))
        // 닫은 뒤 다른 안내 창이 이어 떠도 이 창은 닫힌 것이다.
        assertTrue(step.expected.isMetBy(notice("오늘의 이벤트", "확인")))
        // 확인이 없으면 닫기를 누른다. 배너처럼 이름 없는 눌림 항목은 판단에서 빼고 누르지 않는다.
        val event = notice("이벤트 안내", "오늘 하루 보지 않기", "닫기").let {
            it.copy(nodes = it.nodes + ObservedNode(null, null, true, true, ScreenBounds(0, 300, 500, 600)))
        }
        assertEquals("닫기", (rules.nextStep(c, event) as RuleDecision.Next).step.target.label)
    }
    @Test fun `여러 줄 설명이 붙은 눌림 이미지가 있는 첫 화면 안내 창도 닫기를 누른다`() {
        // 2026-11-30 SM-X520 코레일톡 첫 화면: 안내 이미지가 여러 줄 설명을 가진 눌림 항목이었다. 예매·승차권 작업이 같은 판별을 쓴다.
        val strike = ScreenObservation(1, KorailFlowRules.PACKAGE, listOf(
            ObservedNode(null, null, false, true, ScreenBounds(0, 53, 2304, 1356), scrollable = true),
            ObservedNode("오늘 하루 보지 않기", null, true, true, ScreenBounds(28, 1150, 2276, 1234)),
            ObservedNode("닫기", null, true, true, ScreenBounds(35, 1244, 2269, 1342)),
            ObservedNode(null, "철도노조 준법투쟁 열차 운행 지연 안내\n일부 열차 운행이 지연되고 있습니다.", true, true,
                ScreenBounds(824, 53, 1480, 1146)),
        ))
        val rules = KorailFlowRules { now }
        assertEquals("notice_popup", rules.screenKind(strike))
        assertEquals("닫기", (rules.nextStep(c, strike) as RuleDecision.Next).step.target.label)
        assertEquals("닫기", (rules.nextStep(TripTask.CANCEL_RESERVATION, TripConditions(), strike) as RuleDecision.Next).step.target.label)
    }
    @Test fun `고르는 창과 닫기만 보이는 화면과 기존 안내는 일반 안내 창으로 보지 않는다`() {
        val rules = KorailFlowRules { now }
        for (o in listOf(notice("변경 안내", "확인", "취소"), notice("변경 안내", "닫기"), notice("변경 안내", "다시 보지 않기"),
                notice("변경 안내", "확인").let { it.copy(nodes = it.nodes + ObservedNode("", null, true, true, ScreenBounds(0, 0, 10, 10), editable = true)) })) {
            assertEquals("unknown", rules.screenKind(o))
            assertTrue(rules.nextStep(c, o) is RuleDecision.Unrecognized)
        }
        // 2026-11-23 SM-X520: 제목이 같은 '이용 안내'여도 아니오·네가 있는 질문 창(직통 없음 → 환승 조회)은 누르지 않는다.
        val transfer = ScreenObservation(1, KorailFlowRules.PACKAGE, listOf(
            ObservedNode("이용 안내", null, false, true, ScreenBounds(98, 556, 215, 594)),
            ObservedNode(null, "닫기", true, true, ScreenBounds(2148, 535, 2232, 617)),
            ObservedNode("직통 열차는 없습니다. 환승 열차로 조회하시겠습니까?", null, false, true, ScreenBounds(91, 621, 672, 655)),
            ObservedNode("아니오", null, true, true, ScreenBounds(84, 778, 1148, 862)),
            ObservedNode("네", null, true, true, ScreenBounds(1155, 778, 2220, 862)),
        ))
        assertEquals("unknown", rules.screenKind(transfer))
        assertTrue(rules.nextStep(c, transfer) is RuleDecision.Unrecognized)
        assertEquals("notice_companion", rules.screenKind(notice("이 좌석은 4인 동반석 입니다.", "닫기", "확인")))
        assertEquals("notice_train", rules.screenKind(notice("서대구정차 열차입니다.", "확인")))
    }
    @Test fun `열차 조회 뒤 안내 창이 뜨면 조회를 확정하고 닫은 뒤 결과 목록을 이어 처리한다`() {
        val rules = KorailFlowRules { now }
        val search = (rules.nextStep(c, QUERY_FORM) as RuleDecision.Next).step
        assertEquals("확인한 조건으로 열차 조회", search.title)
        // 안내 모드에서는 기대 화면이 처음 보일 때 확정한다. 안내 창이 기대 화면 대신 떠도 조회한 것으로 확정해야 한다.
        assertTrue(search.expected.isMetBy(JEONJU_NOTICE))
        search.onExecuted!!.invoke()
        assertEquals("확인", (rules.step(c, JEONJU_NOTICE) as RuleDecision.Next).step.target.label)
        val results = screen("출발 빠른 순", "가는날", "2026년 11월 7일 (토) 9시 이후", "열차 종류")
        assertEquals("열차와 조회 옵션 설정", (rules.step(c, results) as RuleDecision.Next).step.title)
    }
    @Test fun `같은 안내 창은 새 조회를 거쳐도 두 번까지만 닫고 세 번째는 사용자에게 넘긴다`() {
        val rules = KorailFlowRules { now }
        repeat(2) {
            assertEquals("열차 조회", (rules.step(c, QUERY_FORM) as RuleDecision.Next).step.target.label)
            assertEquals("확인", (rules.step(c, JEONJU_NOTICE) as RuleDecision.Next).step.target.label)
        }
        assertEquals("열차 조회", (rules.step(c, QUERY_FORM) as RuleDecision.Next).step.target.label)
        val stop = rules.step(c, JEONJU_NOTICE) as RuleDecision.Recover
        assertEquals(RecoveryReason.SCREEN_UNKNOWN, stop.reason)
        assertEquals("NOTICE_REPEATED", stop.code)
        // 다른 안내 창은 따로 센다. 새 도움 실행(reset)은 처음부터 센다.
        assertTrue(rules.step(c, notice("오늘의 이벤트", "확인")) is RuleDecision.Next)
        rules.reset()
        assertTrue(rules.step(c, JEONJU_NOTICE) is RuleDecision.Next)
    }
    @Test fun `안내 창 닫기를 제안만 한 판단은 횟수에 남지 않는다`() {
        val rules = KorailFlowRules { now }
        repeat(3) { assertTrue(rules.nextStep(c, JEONJU_NOTICE) is RuleDecision.Next) }
    }

    private fun withOptionSummary(
        tab: ScreenObservation, type: String = "전체 열차", direct: String = "직통",
        adjacent: String = "인접역 미포함", suseo: String = "서울·용산 - 수서 함께 보기 미포함",
    ): ScreenObservation = tab.copy(nodes = tab.nodes + listOf(
        ObservedNode("선택된 옵션", null, false, true, ScreenBounds(0, 500, 100, 530)),
        *listOf(type, direct, adjacent, suseo).mapIndexed { i, text ->
            ObservedNode(text, null, false, true, ScreenBounds(i * 100, 540, (i + 1) * 100, 570))
        }.toTypedArray(),
        ObservedNode("선택 완료", null, true, true, ScreenBounds(0, 600, 300, 650)),
    ))

    private val QUERY_FORM get() = scheduleForm("2026년 11월 7일 (토) 9시 이후")
    /** 2026-11-23 SM-X520 전주 출발 '열차 조회' 뒤 덤프(노드 12개). 본문은 줄였다. 버튼마다 같은 영역의 이름 없는 눌림 틀이 있다. */
    private val JEONJU_NOTICE get() = ScreenObservation(60, KorailFlowRules.PACKAGE, listOf(
        ObservedNode("이용 안내", null, false, true, ScreenBounds(98, 408, 215, 446)),
        ObservedNode(null, null, true, true, ScreenBounds(2148, 387, 2232, 469)),
        ObservedNode(null, null, true, true, ScreenBounds(84, 927, 2220, 1011)),
        ObservedNode(null, "닫기", true, true, ScreenBounds(2148, 387, 2232, 469)),
        ObservedNode(null, null, true, true, ScreenBounds(2148, 387, 2232, 469)),
        ObservedNode("<전주역 주차장 운영변경 안내>\n\n전주역 증축공사로 인해 역사 전면 주차장 이용이 중단됩니다.", null, false, true,
            ScreenBounds(91, 469, 1082, 785)),
        ObservedNode(null, null, true, true, ScreenBounds(91, 822, 306, 906)),
        ObservedNode("확인", null, true, true, ScreenBounds(84, 927, 2220, 1011)),
        ObservedNode(null, null, true, true, ScreenBounds(84, 927, 2220, 1011)),
        ObservedNode(null, null, true, true, ScreenBounds(91, 822, 306, 906)),
        ObservedNode("다시 보지 않기", null, true, true, ScreenBounds(91, 822, 306, 906)),
        ObservedNode(null, null, true, true, ScreenBounds(91, 822, 306, 906)),
    ), 11855, ScreenBounds(0, 53, 2304, 1356))
    /** 제목·본문(누르지 않음)과 버튼들로 된 창. */
    private fun notice(body: String, vararg buttons: String) = ScreenObservation(1, KorailFlowRules.PACKAGE,
        listOf(ObservedNode(body, null, false, true, ScreenBounds(0, 0, 500, 200))) + buttons.mapIndexed { i, s ->
            ObservedNode(s, null, true, true, ScreenBounds(i * 200, 220, i * 200 + 180, 260))
        })
    private fun scheduleForm(date: String) = screen("출발역 서울 선택됨", "도착역 부산 선택됨", "가는날, $date, 버튼",
        "인원, 어른 1명, 버튼", "좌석, 일반 좌석, 버튼", "열차 조회")
    private val CALENDAR get() = screen("가는날 선택", "2026년 11월", "11월 7일 (토)", "9시", "선택 완료")

    private fun screen(vararg labels: String) = ScreenObservation(1, KorailFlowRules.PACKAGE, labels.mapIndexed { i, s ->
        ObservedNode(s, null, true, true, ScreenBounds(0, i * 40, 200, i * 40 + 30))
    })

    /** 판단한 단계를 실행·수락한 것으로 확정한다. 세션의 SENT·안내 관찰·수락과 같다. */
    private fun KorailFlowRules.step(c: TripConditions, o: ScreenObservation) = nextStep(c, o).also { d ->
        if (d is RuleDecision.Next) d.step.onExecuted?.invoke() else commit()
    }
}
