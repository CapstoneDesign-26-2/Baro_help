package com.barohelp.app.korail

import com.barohelp.app.accessibility.*
import com.barohelp.app.engine.*
import com.barohelp.app.session.*
import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class KorailReservationRulesTest {
    private val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("Asia/Seoul")
    }.parse("2026-11-06 13:20")!!.time
    private val c = TripConditionPolicy.plan(TripConditions("서울", "부산", "2026-11-20", "00:00", PassengerCounts(adult = 1))).conditions

    @Test fun `열차 객실 좌석을 대조한 뒤 예매하고 예약 완료 팝업에서 결제 없이 끝낸다`() {
        val rules = primed()
        val seat = seatMap(false)
        val choose = (rules.step(c, seat) as RuleDecision.Next).step
        assertEquals("내측 역방향 15B", choose.target.label)
        assertFalse(choose.expected.isMetBy(seat))
        assertTrue(choose.expected.isMetBy(seatMap(true)))
        val booking = (rules.step(c, seatMap(true)) as RuleDecision.Next).step
        assertEquals("예매", booking.target.label)
        assertFalse(booking.expected.isMetBy(seatMap(true)))
        assertTrue(booking.expected.isMetBy(completed()))
        assertTrue(rules.step(c, completed()) is RuleDecision.Finished)
        rules.reset()
        assertTrue(rules.step(c, completed()) is RuleDecision.Unsupported)
    }
    @Test fun `로그인은 두 모드 모두 사용자 직접 처리하고 완료 화면을 기다린다`() {
        val rules = primed()
        rules.step(c, seatMap(true))
        val login = screen("로그인", "비밀번호")
        val manual = rules.step(c, login) as RuleDecision.UserAction
        assertFalse(manual.expected.isMetBy(login))
        assertTrue(manual.expected.isMetBy(completed()))
        assertTrue(rules.step(c, completed()) is RuleDecision.Finished)
    }
    @Test fun `로그인 취소 뒤 같은 좌석 화면에 돌아오더라도 예매를 재시도하지 않는다`() {
        val rules = primed()
        rules.step(c, seatMap(true))
        rules.step(c, screen("로그인", "비밀번호"))
        assertTrue(rules.step(c, seatMap(true)) is RuleDecision.Unsupported)
    }
    @Test fun `요청 밖 좌석 유형이나 승객 수를 버리고 예매하지 않는다`() {
        val windowOnly = c.copy(seatPosition = SeatPosition.WINDOW)
        assertEquals("SEAT_MISMATCH", (primed().step(windowOnly, seatMap(true)) as RuleDecision.Recover).code)
        assertEquals("SEAT_MISMATCH", (primed().step(windowOnly, seatMap(true, displayed = 0)) as RuleDecision.Recover).code)
        assertTrue(primed().step(c, seatMap(true, total = 2)) is RuleDecision.Recover)
        assertTrue(KorailFlowRules(nowMillis = { now }).step(c, seatMap(false)) is RuleDecision.Recover)
    }

    @Test fun `좌석 체크와 선택 수가 다른 순서로 바뀌어도 모두 맞을 때만 예매를 안내한다`() {
        for ((checked, displayed) in listOf(true to 0, false to 1)) {
            val rules = primed()
            val decision = rules.nextStep(c, seatMap(checked, displayed = displayed))
            assertEquals("SEAT_COUNT_SETTLING", (decision as RuleDecision.Unrecognized).code)
            rules.commit()
            assertEquals("예매", (rules.nextStep(c, seatMap(true)) as RuleDecision.Next).step.target.label)
        }
    }

    @Test fun `선택 수가 맞지 않은 관찰의 체크는 다음 호차에서 확인된 좌석으로 세지 않는다`() {
        val rules = primed()
        assertTrue(rules.nextStep(c, seatMap(true, displayed = 0)) is RuleDecision.Unrecognized)
        rules.commit()
        val otherCar = seatMap(false, displayed = 1).let { o ->
            o.copy(nodes = o.nodes.map {
                if (it.description == "9호차") it.copy(description = "10호차") else it
            })
        }
        assertTrue(rules.nextStep(c, otherCar) is RuleDecision.Unrecognized)
    }

    @Test fun `예매 실행 뒤 조회 폼이나 모르는 화면으로 돌아가도 다시 조회하지 않는다`() {
        for (o in listOf(screen("모르는 팝업"), screen("출발역 서울 선택됨", "좌석, 일반 좌석, 버튼", "열차 조회"))) {
            val rules = primed()
            val booking = (rules.nextStep(c, seatMap(true)) as RuleDecision.Next).step
            booking.onExecuted!!.invoke()
            assertEquals("BOOKING_RESULT_UNKNOWN", (rules.nextStep(c, o) as RuleDecision.Unsupported).code)
        }
    }
    @Test fun `예매 뒤 뜬 안내 창은 닫지 않고 결과 미확인으로 멈춘다`() {
        val rules = primed()
        val notice = ScreenObservation(2, KorailFlowRules.PACKAGE, listOf(
            ObservedNode("이용 안내", null, false, true, ScreenBounds(0, 0, 500, 40)), line("확인", 0, 100), line("다시 보지 않기", 0, 140)))
        assertEquals("notice_popup", rules.screenKind(notice))
        val booking = (rules.nextStep(c, seatMap(true)) as RuleDecision.Next).step
        // 예매의 기대 변화는 안내 창으로 채우지 않는다(결과 미확인 대기를 유지).
        assertFalse(booking.expected.isMetBy(notice))
        booking.onExecuted!!.invoke()
        assertEquals("BOOKING_RESULT_UNKNOWN", (rules.nextStep(c, notice) as RuleDecision.Unsupported).code)
    }
    @Test fun `선택 불가 좌석을 제외하고 위치와 방향에 맞는 좌석만 안내한다`() {
        val o = seatMap(false).let { it.copy(nodes = it.nodes +
            ObservedNode(null, "창측 순방향 8A", true, false, ScreenBounds(200, 500, 250, 550)) +
            ObservedNode(null, "창측 순방향 8D", true, true, ScreenBounds(300, 500, 350, 550))) }
        val preferred = c.copy(seatPosition = SeatPosition.WINDOW, seatDirection = SeatDirection.FORWARD)
        val step = (primed().nextStep(preferred, o) as RuleDecision.Next).step
        assertEquals("창측 순방향 8D", step.target.label)
    }

    @Test fun `예매를 제안만 하면 같은 좌석 화면에서 다시 제안하고 실행한 뒤에는 결과 없이 다시 누르지 않는다`() {
        val rules = primed()
        val proposed = (rules.nextStep(c, seatMap(true)) as RuleDecision.Next).step
        assertEquals("예매", proposed.target.label)
        // 화면 변화로 버리거나 안내만 하고 실행되지 않은 판단은 예매 시도로 남지 않는다.
        assertEquals("예매", (rules.nextStep(c, seatMap(true)) as RuleDecision.Next).step.target.label)
        assertTrue(rules.nextStep(c, completed()) is RuleDecision.Unsupported)
        proposed.onExecuted!!.invoke()
        val again = rules.nextStep(c, seatMap(true))
        assertEquals("BOOKING_RESULT_UNKNOWN", (again as RuleDecision.Unsupported).code)
        assertTrue(rules.nextStep(c, completed()) is RuleDecision.Finished)
    }
    @Test fun `열차 선택을 제안만 한 판단은 좌석 화면의 열차 맥락으로 쓰지 않는다`() {
        val r = KorailFlowRules(nowMillis = { now })
        r.step(c, screen("출발역 서울 선택됨", "도착역 부산 선택됨", "가는날, 2026년 11월 20일 (금) 0시 이후, 버튼",
            "인원, 어른 1명, 버튼", "좌석, 일반 좌석, 버튼", "열차 조회"))
        r.step(c, screen("선택된 옵션", "인접역 포함 설정", "서울·용산 - 수서 함께 보기 포함 설정", "선택 완료"))
        val lines = listOf(line("KTX 001", 0, 300), line("05:13", 0, 340), line("07:50", 150, 340),
            line("서울", 0, 370), line("부산", 150, 370), line("일반실", 700, 410), line("53,900원", 800, 410))
        val result = screen("출발 빠른 순", "가는날", "2026년 11월 20일 (금) 00:00시 이후").copy(ocr = ScreenOcr(42, lines))
        assertTrue(r.nextStep(c, result) is RuleDecision.Next)
        val panel = checked(screen("KTX 001", "일반실", "좌석 선택", "바로 예매"), "일반실")
        assertEquals("TRAIN_CONTEXT_MISSING", (r.nextStep(c, panel) as RuleDecision.Recover).code)
    }
    @Test fun recoveredTrainSelectionDoesNotReuseSeatsFromPreviousTrain() {
        val r = primed()
        val preferred = c.copy(seatPosition = SeatPosition.WINDOW)
        assertEquals("SEAT_MISMATCH", (r.step(preferred, seatMap(true)) as RuleDecision.Recover).code)
        val train = (r.step(preferred, nextTrainResults()) as RuleDecision.Next).step
        assertEquals("002 열차 선택", train.title)
        val panel = checked(screen("KTX 002", "일반실", "좌석 선택", "바로 예매"), "일반실")
        assertEquals("좌석 선택", (r.step(preferred, panel) as RuleDecision.Next).step.target.label)
        val freshSeatMap = seatMap(false).let { o -> o.copy(nodes = o.nodes.map {
            if (it.description == "9호차") it.copy(description = "10호차") else it
        }) }
        val withWindowSeat = freshSeatMap.copy(nodes = freshSeatMap.nodes +
            ObservedNode(null, "창측 순방향 8D", true, true, ScreenBounds(300, 500, 350, 550)))
        assertEquals("창측 순방향 8D", (r.step(preferred, withWindowSeat) as RuleDecision.Next).step.target.label)
    }

    @Test fun discardedTrainSelectionKeepsPreviousSeatContext() {
        val r = primed()
        // 001의 선택 좌석을 확정하고 다른 열차 선택은 제안만 한다.
        val oneSelected = seatMap(true, total = 2)
        val twoPeople = c.copy(passengers = PassengerCounts(adult = 2))
        r.nextStep(twoPeople, oneSelected)
        r.commit()
        assertTrue(r.nextStep(twoPeople, nextTrainResults()) is RuleDecision.Next)
        // 제안을 버리면 001의 화면에서 앞 호차의 선택을 계속 대조할 수 있어야 한다.
        val otherCar = seatMap(false, total = 2).let { o -> o.copy(nodes = o.nodes.map {
            when {
                it.description == "9호차" -> it.copy(description = "10호차")
                it.text == "2석 중 0석 선택됨" -> it.copy(text = "2석 중 1석 선택됨")
                else -> it
            }
        }) }
        assertEquals("내측 역방향 15B", (r.nextStep(twoPeople, otherCar) as RuleDecision.Next).step.target.label)
    }

    private fun nextTrainResults(): ScreenObservation {
        val lines = listOf(line("KTX 002", 0, 300), line("05:13", 0, 340), line("07:50", 150, 340),
            line("서울", 0, 370), line("부산", 150, 370), line("일반실", 700, 410), line("53,900원", 800, 410))
        return screen("출발 빠른 순", "가는날", "2026년 11월 20일 (금) 00:00시 이후").copy(ocr = ScreenOcr(43, lines))
    }

    private fun primed(): KorailFlowRules {
        val r = KorailFlowRules(nowMillis = { now })
        r.step(c, screen("출발역 서울 선택됨", "도착역 부산 선택됨", "가는날, 2026년 11월 20일 (금) 0시 이후, 버튼",
            "인원, 어른 1명, 버튼", "좌석, 일반 좌석, 버튼", "열차 조회"))
        r.step(c, checked(screen("선택된 옵션", "전체 열차", "환승 여부"), "전체 열차"))
        r.step(c, checked(screen("선택된 옵션", "직통", "조회옵션"), "직통"))
        r.step(c, screen("선택된 옵션", "인접역 포함 설정", "서울·용산 - 수서 함께 보기 포함 설정", "선택 완료"))
        val lines = listOf(line("KTX 001", 0, 300), line("05:13", 0, 340), line("07:50", 150, 340),
            line("서울", 0, 370), line("부산", 150, 370), line("일반실", 700, 410), line("53,900원", 800, 410))
        val result = screen("출발 빠른 순", "가는날", "2026년 11월 20일 (금) 00:00시 이후").copy(ocr = ScreenOcr(42, lines))
        assertTrue(r.step(c, result) is RuleDecision.Next)
        val panel = checked(screen("KTX 001", "일반실", "좌석 선택", "바로 예매"), "일반실")
        assertEquals("좌석 선택", (r.step(c, panel) as RuleDecision.Next).step.target.label)
        return r
    }
    private fun completed() = screen("승차권 예약이 완료되었습니다.\n즉시 결제하시거나, 장바구니에 담아 나중에 결제하실 수 있습니다.", "결제", "장바구니 담기")
    private fun seatMap(selected: Boolean, total: Int = 1, displayed: Int = if (selected) 1 else 0): ScreenObservation {
        val car = ScreenBounds(0, 0, 200, 100)
        val nodes = listOf("9호차", "일반 좌석", "60석 중 잔여 43석").map { ObservedNode("", it, true, true, car, checked = true) }
        return screen("좌석 선택", "${total}석 중 ${displayed}석 선택됨", "예매").let {
            it.copy(nodes = it.nodes + nodes + ObservedNode(null, "내측 역방향 15B", true, true, ScreenBounds(200, 300, 250, 350), checked = selected))
        }
    }
    private fun checked(o: ScreenObservation, s: String) = o.copy(nodes = o.nodes.map { if (it.text == s) it.copy(checked = true) else it })
    private fun screen(vararg text: String) = ScreenObservation(1, KorailFlowRules.PACKAGE, text.mapIndexed { i, s -> line(s, 0, i * 30) },
        7, ScreenBounds(0, 0, 1000, 2000))
    private fun line(s: String, x: Int, y: Int) = ObservedNode(s, null, true, true, ScreenBounds(x, y, x + 90, y + 20))

    /** 판단한 단계를 실행·수락한 것으로 확정한다. 세션의 SENT·안내 관찰·수락과 같다. */
    private fun KorailFlowRules.step(c: TripConditions, o: ScreenObservation) = nextStep(c, o).also { d ->
        if (d is RuleDecision.Next) d.step.onExecuted?.invoke() else commit()
    }
}
