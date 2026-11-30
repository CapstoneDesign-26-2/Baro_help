@file:OptIn(ExperimentalCoroutinesApi::class)

package com.barohelp.app.session

import kotlinx.coroutines.delay

import com.barohelp.app.accessibility.*
import com.barohelp.app.diagnostics.DiagnosticEvent
import com.barohelp.app.diagnostics.DiagnosticPhase
import com.barohelp.app.diagnostics.SessionDiagnostics
import com.barohelp.app.engine.*
import com.barohelp.app.korail.KorailFlowRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class HelpSessionControllerTest {
    private val timing = SessionTiming(1_000, 1_000, 1_000, 100, 500, 5, screenReadRetryDelayMillis = 100,
        speechPreparationTimeoutMillis = 1_000, speechProcessingTimeoutMillis = 1_000)

    @Test
    fun `내 티켓은 예매 조건 없이 두 모드에서 진입하고 로그인은 직접 기다린다`() = runTest {
        val home = observation("어디로 떠나볼까요?", "열차 조회", "나의 티켓").copy(packageName = KorailFlowRules.PACKAGE)
        val login = observation("로그인", "비밀번호").copy(packageName = KorailFlowRules.PACKAGE)
        for (mode in HelpMode.entries) {
            val screen = FakeScreen(home.copy(nodes = home.nodes.map { it.copy(clickable = it.text == "나의 티켓") }))
            screen.onPerform = { screen.show(login) }
            val session = controller(ScriptedInterpreter { TripInterpretation(TripConditions(), task = TripTask.CHECK_TICKETS) },
                screen, KorailFlowRules())
            session.begin()
            session.submitText("내 표 보여줘")
            runCurrent()
            assertTrue(session.state.value is HelpSessionState.ConfirmGoal)
            session.confirmGoal(true)
            assertEquals(HelpSessionState.ChooseMode, session.state.value)
            session.chooseMode(mode)
            runCurrent()
            if (mode == HelpMode.GUIDE) {
                assertEquals("나의 티켓", (session.state.value as HelpSessionState.Guiding).step.target.label)
                screen.show(login)
            } else {
                advanceTimeBy(timing.actionDelayMillis + 1)
            }
            runCurrent()
            assertEquals(mode, (session.state.value as HelpSessionState.WaitingForUser).mode)
            assertEquals(if (mode == HelpMode.GUIDE) emptyList() else listOf("나의 티켓"), screen.commands.map { it.label })
            screen.show(observation("이용 가능한 티켓이 없어요").copy(packageName = KorailFlowRules.PACKAGE))
            runCurrent()
            assertFalse(session.state.value is HelpSessionState.Completed)
            screen.show(emptyTicketList())
            runCurrent()
            assertEquals(HelpSessionState.Completed(EMPTY_TICKETS), session.state.value)
            assertEquals(if (mode == HelpMode.GUIDE) 0 else 1, screen.commands.size)
        }
    }

    @Test
    fun `이미 로그인한 사용자는 두 모드에서 빈 티켓 목록에 바로 도착해 완료한다`() = runTest {
        val home = observation("어디로 떠나볼까요?", "열차 조회", "나의 티켓").let {
            it.copy(packageName = KorailFlowRules.PACKAGE, nodes = it.nodes.map { node -> node.copy(clickable = node.text == "나의 티켓") })
        }
        for (mode in HelpMode.entries) {
            val screen = FakeScreen(home)
            screen.onPerform = { screen.show(emptyTicketList()) }
            val session = controller(ScriptedInterpreter { TripInterpretation(TripConditions(), task = TripTask.CHECK_TICKETS) },
                screen, KorailFlowRules())
            session.begin()
            session.submitText("내 표 보여줘")
            runCurrent()
            session.confirmGoal(true)
            session.chooseMode(mode)
            runCurrent()
            if (mode == HelpMode.GUIDE) {
                assertTrue(session.state.value is HelpSessionState.Guiding)
                screen.show(emptyTicketList())
            } else {
                advanceTimeBy(timing.actionDelayMillis + 1)
            }
            runCurrent()
            assertEquals(HelpSessionState.Completed(EMPTY_TICKETS), session.state.value)
            assertEquals(if (mode == HelpMode.GUIDE) emptyList() else listOf("나의 티켓"), screen.commands.map { it.label })
        }
    }

    @Test
    fun `모호한 작업은 예매 조건보다 작업을 먼저 묻고 확정 뒤 새 목표를 확인한다`() = runTest {
        val interpreter = ScriptedInterpreter { request ->
            val task = if (request.answeringField == "task") TripTask.CHECK_TICKETS else null
            TripInterpretation(TripConditions(), task = task)
        }
        val session = controller(interpreter)
        session.begin()
        session.submitText("표 좀 봐줘")
        runCurrent()
        assertEquals("task", (session.state.value as HelpSessionState.Question).question.field)
        session.submitText("내 표 보여줘")
        runCurrent()
        assertTrue(session.state.value is HelpSessionState.ConfirmGoal)
        assertEquals("task", interpreter.requests.last().answeringField)
        session.confirmGoal(true)
        assertEquals(HelpSessionState.ChooseMode, session.state.value)
    }

    @Test
    fun `내 티켓 로그인 화면을 닫고 홈으로 돌아오면 대기를 끝내고 티켓을 다시 열지 않는다`() = runTest {
        val home = observation("어디로 떠나볼까요?", "열차 조회", "나의 티켓").let { home ->
            home.copy(packageName = KorailFlowRules.PACKAGE, nodes = home.nodes.map { it.copy(clickable = it.text == "나의 티켓") })
        }
        val login = observation("로그인", "비밀번호").copy(packageName = KorailFlowRules.PACKAGE)
        for (mode in HelpMode.entries) {
            val screen = FakeScreen(login)
            val session = controller(ScriptedInterpreter { TripInterpretation(TripConditions(), task = TripTask.CHECK_TICKETS) },
                screen, KorailFlowRules())
            session.begin()
            session.submitText("내 표 보여줘")
            runCurrent()
            session.confirmGoal(true)
            session.chooseMode(mode)
            runCurrent()
            assertEquals(mode, (session.state.value as HelpSessionState.WaitingForUser).mode)

            screen.show(home)
            runCurrent()
            assertEquals("로그인 화면이 닫혔어요. 내 티켓을 확인하려면 도움을 다시 시작해 주세요.",
                (session.state.value as? HelpSessionState.Failed)?.detail)
            assertTrue(screen.commands.isEmpty())
        }
    }

    @Test
    fun `결제한 승차권 반환 요청은 목표 확인과 모드 선택 없이 바로 지원하지 않음을 알린다`() = runTest {
        val menu = observation("전체 서비스", "기차 예매", "예약 승차권 조회 ∙ 취소", "확인").let { observation ->
            observation.copy(packageName = KorailFlowRules.PACKAGE, nodes = observation.nodes.map { it.copy(clickable = true) })
        }
        val screen = FakeScreen(menu)
        val session = controller(ScriptedInterpreter { TripInterpretation(TripConditions(), task = TripTask.RETURN_TICKET) },
            screen, KorailFlowRules())
        session.begin()
        session.submitText("결제한 승차권을 반환하고 싶어요")
        runCurrent()
        val failed = session.state.value as HelpSessionState.Failed
        assertEquals(FailureReason.UNSUPPORTED_REQUEST, failed.reason)
        assertFalse(failed.duringAssistance)
        assertEquals("결제한 표 반환은 아직 지원하지 않아요.", failed.detail)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `작업 질문의 선택 버튼은 AI를 다시 부르지 않고 표 취소는 결제 여부를 이어서 묻는다`() = runTest {
        val interpreter = ScriptedInterpreter { TripInterpretation(TripConditions(), task = null) }
        val session = controller(interpreter)
        session.begin()
        session.submitText("표 좀 봐줘")
        runCurrent()
        val question = (session.state.value as HelpSessionState.Question).question
        assertEquals(listOf("기차표 예매", "내 티켓 확인", "표 취소"), question.options.map { it.label })
        session.answerQuestion("표 취소")
        runCurrent()
        val payment = (session.state.value as HelpSessionState.Question).question
        assertEquals("취소하실 표를 이미 결제하셨나요?", payment.question)
        assertEquals(listOf("결제했어요", "아직 안 했어요"), payment.options.map { it.label })
        session.answerQuestion("아직 안 했어요")
        runCurrent()
        assertEquals(HelpSessionState.ChooseMode, session.state.value)
        assertEquals(TripTask.CANCEL_RESERVATION, session.task)
        assertEquals(1, interpreter.requests.size)

        val booking = controller(ScriptedInterpreter { TripInterpretation(TripConditions(), task = null) })
        booking.begin()
        booking.submitText("표 좀 봐줘")
        runCurrent()
        booking.answerQuestion("기차표 예매")
        runCurrent()
        assertEquals("departureStation", (booking.state.value as HelpSessionState.Question).question.field)
    }

    @Test
    fun `결제 여부를 말하지 않은 취소는 특정한 표를 넣어 묻고 결제했으면 반환 갈래에서 끝낸다`() = runTest {
        val ticket = TripConditions(arrivalStation = "부산", travelDate = "2026-11-06", departureAfter = "11:00")
        for (paid in listOf(true, false)) {
            val interpreter = ScriptedInterpreter { TripInterpretation(ticket, task = TripTask.CANCEL_TICKET) }
            val session = controller(interpreter)
            session.begin()
            session.submitText("내일 11시 부산 가는 표 취소해 줘")
            runCurrent()
            assertEquals("11월 6일 오전 11시 부산 가는 표를 이미 결제하셨나요?",
                (session.state.value as HelpSessionState.Question).question.question)
            session.answerQuestion(if (paid) "결제했어요" else "아직 안 했어요")
            runCurrent()
            if (paid) {
                val failed = session.state.value as HelpSessionState.Failed
                assertEquals("결제한 표 반환은 아직 지원하지 않아요.", failed.detail)
                assertFalse(failed.duringAssistance)
            } else {
                assertEquals(HelpSessionState.ChooseMode, session.state.value)
                assertEquals(TripTask.CANCEL_RESERVATION, session.task)
            }
            assertEquals(1, interpreter.requests.size)
        }
    }

    @Test
    fun `말한 표가 목록에 하나 있으면 그 표만 강조하고 없으면 직접 고르게 한다`() = runTest {
        val ticket = TripConditions(arrivalStation = "부산", travelDate = "2026-11-06", departureAfter = "11:00")
        for (found in listOf(true, false)) {
            val screen = FakeScreen(ticketList(if (found) "11:58" else "13:10", "12:02"))
            val session = controller(ScriptedInterpreter { TripInterpretation(ticket, task = TripTask.CANCEL_RESERVATION) },
                screen, KorailFlowRules())
            session.begin()
            session.submitText("아직 결제 안 한 내일 11시 부산 표 취소해 줘")
            runCurrent()
            assertEquals("11월 6일 오전 11시 부산 가는 예약을 취소할까요?", (session.state.value as HelpSessionState.ConfirmGoal).summary.summary)
            session.confirmGoal(true)
            session.chooseMode(HelpMode.AUTOMATE)
            runCurrent()
            val waiting = session.state.value as HelpSessionState.WaitingForUser
            if (found) {
                assertEquals("말씀하신 표를 찾았어요", waiting.title)
                assertEquals("11월 6일 서울 11:58 출발 표예요. 맞으면 ‘예약 취소’를 눌러 주세요.", waiting.body)
                assertEquals(ScreenBounds(900, 10, 990, 40), waiting.avoidBounds)
                assertTrue(waiting.highlight)
            } else {
                assertEquals("말씀하신 표가 목록에 없어요", waiting.title)
                assertFalse(waiting.highlight)
            }
            assertTrue(screen.commands.isEmpty())
        }
    }

    @Test
    fun `예매가 아닌 목표를 아니라고 하면 고칠 조건 대신 처음 요청을 다시 받는다`() = runTest {
        val interpreter = ScriptedInterpreter { TripInterpretation(TripConditions(), task = TripTask.CANCEL_RESERVATION) }
        val session = controller(interpreter)
        session.begin()
        session.submitText("표 취소해 줘")
        runCurrent()
        session.confirmGoal(false)
        assertEquals(HelpSessionState.Input(isRetry = true), session.state.value)
        session.submitText("내 표 보여줘")
        runCurrent()
        assertEquals(null, interpreter.requests.last().currentInterpretation)
    }

    @Test
    fun `나의 티켓 탭에서도 예약 취소를 요청하면 전체메뉴로 예약 목록을 연다`() = runTest {
        val tickets = tabBar("나의 티켓", "이용 가능한 티켓이 없어요")
        val menu = korailObservation("전체 서비스", "기차 예매", RESERVATION_MENU, clickable = setOf(RESERVATION_MENU))
        val screen = FakeScreen(tickets)
        screen.onPerform = { screen.show(if (screen.commands.size == 1) menu else emptyReservationList()) }
        val session = startCancellation(screen, HelpMode.AUTOMATE)
        repeat(2) { advanceTimeBy(timing.actionDelayMillis + 1); runCurrent() }
        assertEquals(listOf("전체메뉴", RESERVATION_MENU), screen.commands.map { it.label })
        assertEquals(HelpSessionState.Completed("취소할 결제 전 예약이 없어요."), session.state.value)
    }

    @Test
    fun `이동 편의 탭에서 내 티켓을 요청하면 하단의 나의 티켓을 연다`() = runTest {
        val screen = FakeScreen(tabBar("이동 · 편의"))
        screen.onPerform = { screen.show(emptyTicketList()) }
        val session = controller(ScriptedInterpreter { TripInterpretation(TripConditions(), task = TripTask.CHECK_TICKETS) },
            screen, KorailFlowRules())
        session.begin()
        session.submitText("내 표 보여줘")
        runCurrent()
        session.confirmGoal(true)
        session.chooseMode(HelpMode.AUTOMATE)
        runCurrent()
        advanceTimeBy(timing.actionDelayMillis + 1); runCurrent()
        assertEquals(listOf("나의 티켓"), screen.commands.map { it.label })
        assertEquals(HelpSessionState.Completed(EMPTY_TICKETS), session.state.value)
    }

    @Test
    fun `예매 조회 결과에서 예약 취소를 요청하면 기다리지 않고 뒤로 가기 복구를 안내한다`() = runTest {
        val results = korailObservation("출발 빠른 순", "가는날", "수정", clickable = setOf("가는날", "수정"))
        val screen = FakeScreen(results)
        val session = startCancellation(screen, HelpMode.AUTOMATE)
        assertEquals(RecoveryReason.SCREEN_UNKNOWN, (session.state.value as HelpSessionState.Recovering).reason)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `예약 취소 중 코레일톡 안내 창은 예매와 같은 기준으로 닫고 이어간다`() = runTest {
        val notice = korailObservation("역 공지", "확인", clickable = setOf("확인"))
        val home = korailObservation("어디로 떠나볼까요?", "열차 조회", "전체메뉴", clickable = setOf("전체메뉴"))
        val screen = FakeScreen(notice)
        screen.onPerform = { screen.show(if (screen.commands.size == 1) home else emptyReservationList()) }
        val session = startCancellation(screen, HelpMode.AUTOMATE)
        advanceTimeBy(timing.actionDelayMillis + 1); runCurrent()
        assertEquals(listOf("확인"), screen.commands.map { it.label })
        assertTrue(session.state.value is HelpSessionState.Automating)
    }

    @Test
    fun `두 모드에서 전체메뉴로 예약 목록을 열고 사용자 확인 후 빈 목록을 완료로 처리한다`() = runTest {
        val home = korailObservation("어디로 떠나볼까요?", "열차 조회", "전체메뉴", clickable = setOf("전체메뉴"))
        val menu = korailObservation("전체 서비스", "기차 예매", RESERVATION_MENU, clickable = setOf(RESERVATION_MENU))
        for (mode in HelpMode.entries) {
            val screen = FakeScreen(home)
            screen.onPerform = {
                screen.show(if (screen.commands.last().label == "전체메뉴") menu else reservationList())
            }
            val session = startCancellation(screen, mode)
            if (mode == HelpMode.GUIDE) {
                assertEquals("전체메뉴", (session.state.value as HelpSessionState.Guiding).step.target.label)
                screen.show(menu); runCurrent()
                assertEquals(RESERVATION_MENU, (session.state.value as HelpSessionState.Guiding).step.target.label)
                screen.show(reservationList()); runCurrent()
            } else {
                repeat(2) { advanceTimeBy(timing.actionDelayMillis + 1); runCurrent() }
            }
            val selection = session.state.value as HelpSessionState.WaitingForUser
            assertEquals("취소할 예약을 확인해 주세요", selection.title)
            assertEquals(reservationList().nodes.single { it.text == "예약 취소" }.bounds, selection.avoidBounds)
            screen.show(korailObservation("불러오는 중")); runCurrent()
            screen.show(reservationConfirmation()); runCurrent()
            assertEquals("취소할 예약이 맞으면 ‘네’를 눌러 주세요", (session.state.value as HelpSessionState.WaitingForUser).title)

            screen.show(korailObservation("예약된 승차권이 없어요")); runCurrent()
            assertTrue(session.state.value is HelpSessionState.WaitingForUser)
            screen.show(korailObservation("장바구니", "장바구니에 담은 티켓이 없어요")); runCurrent()
            assertTrue(session.state.value is HelpSessionState.WaitingForUser)
            screen.show(emptyReservationList()); runCurrent()

            assertEquals(HelpSessionState.Completed("예약을 취소했어요."), session.state.value)
            assertEquals(if (mode == HelpMode.GUIDE) emptyList() else listOf("전체메뉴", RESERVATION_MENU), screen.commands.map { it.label })
            assertEquals(0, screen.ocrReads)
        }
    }

    @Test
    fun `선택된 여행 탭에서 전체메뉴를 열어 결제 전 예약을 확인한다`() = runTest {
        val travel = korailObservation("여행", "홈", "나의 티켓", "전체메뉴", clickable = setOf("홈", "나의 티켓", "전체메뉴")).let {
            it.copy(nodes = it.nodes.map { node -> node.copy(checked = node.text == "여행") })
        }
        val menu = korailObservation("전체 서비스", "기차 예매", RESERVATION_MENU, clickable = setOf(RESERVATION_MENU))
        val screen = FakeScreen(travel)
        screen.onPerform = { screen.show(if (screen.commands.size == 1) menu else emptyReservationList()) }
        val session = startCancellation(screen, HelpMode.AUTOMATE)
        repeat(2) { advanceTimeBy(timing.actionDelayMillis + 1); runCurrent() }
        assertEquals(listOf("전체메뉴", RESERVATION_MENU), screen.commands.map { it.label })
        assertEquals(HelpSessionState.Completed("취소할 결제 전 예약이 없어요."), session.state.value)
    }

    @Test
    fun `예약 완료 팝업에서 명시적으로 시작한 취소는 두 모드에서 장바구니와 취소 조작을 사용자에게 맡긴다`() = runTest {
        val complete = korailObservation("승차권 예약이 완료되었습니다.", "닫기", "장바구니 담기", "결제",
            clickable = setOf("닫기", "장바구니 담기", "결제"))
        for (mode in HelpMode.entries) {
            val screen = FakeScreen(complete)
            val session = startCancellation(screen, mode)
            assertTrue((session.state.value as HelpSessionState.WaitingForUser).body.contains("장바구니 담기"))
            screen.show(korailObservation("장바구니 확인", clickable = setOf("장바구니 확인"))); runCurrent()
            assertTrue(session.state.value is HelpSessionState.WaitingForUser)
            screen.show(korailObservation("장바구니", "결제 기한", "예약취소", "결제", clickable = setOf("예약취소", "결제"))); runCurrent()
            assertTrue((session.state.value as HelpSessionState.WaitingForUser).body.contains("‘예약취소’"))
            screen.show(reservationConfirmation(cart = true)); runCurrent()
            assertEquals("취소할 예약이 맞으면 ‘네’를 눌러 주세요", (session.state.value as HelpSessionState.WaitingForUser).title)
            screen.show(korailObservation("장바구니", "장바구니에 담은 티켓이 없어요")); runCurrent()
            assertEquals(HelpSessionState.Completed("예약을 취소했어요."), session.state.value)
            assertTrue(screen.commands.isEmpty())
        }
    }

    @Test
    fun `처음 빈 장바구니를 보더라도 전체 예약 목록에서 취소할 예약을 확인한다`() = runTest {
        val screen = FakeScreen(korailObservation("장바구니", "장바구니에 담은 티켓이 없어요"))
        val session = startCancellation(screen, HelpMode.AUTOMATE)
        assertEquals("장바구니가 비었어요. 예약 목록을 확인해 주세요", (session.state.value as? HelpSessionState.WaitingForUser)?.title)
        screen.show(reservationList()); runCurrent()
        assertEquals("취소할 예약을 확인해 주세요", (session.state.value as HelpSessionState.WaitingForUser).title)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `이미 열려 있던 확인 창은 취소 근거로 사용하지 않고 처음 본 빈 목록은 예약 없음으로 표시한다`() = runTest {
        val screen = FakeScreen(reservationConfirmation())
        val session = startCancellation(screen, HelpMode.AUTOMATE)
        assertEquals("예약 목록으로 돌아가 주세요", (session.state.value as HelpSessionState.WaitingForUser).title)
        screen.show(emptyReservationList()); runCurrent()
        assertEquals(HelpSessionState.Completed("취소할 결제 전 예약이 없어요."), session.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `취소 확인 창을 놓친 빈 목록은 완료로 처리하지 않는다`() = runTest {
        val screen = FakeScreen(reservationList())
        val session = startCancellation(screen, HelpMode.AUTOMATE)
        screen.show(emptyReservationList()); runCurrent()
        advanceTimeBy(timing.transitionWaitMillis + 1); runCurrent()
        assertTrue(session.state.value is HelpSessionState.Recovering)
        session.stop()
        assertEquals(HelpSessionState.Stopped, session.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `확인 창이 닫히고 예약이 남으면 바로 다시 확인을 안내한다`() = runTest {
        val screen = FakeScreen(reservationList(twoReservations = true))
        val session = startCancellation(screen, HelpMode.AUTOMATE)
        screen.show(reservationConfirmation()); runCurrent()
        screen.show(reservationList()); runCurrent()
        assertEquals("목록에 예약이 남아 있어요", (session.state.value as? HelpSessionState.WaitingForUser)?.title)
        screen.show(reservationConfirmation()); runCurrent()
        assertEquals("취소할 예약이 맞으면 ‘네’를 눌러 주세요", (session.state.value as HelpSessionState.WaitingForUser).title)
        screen.show(emptyReservationList()); runCurrent()
        assertEquals(HelpSessionState.Completed("예약을 취소했어요."), session.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `여러 예약 중 고른 카드만 사라지면 취소 완료를 알리고 그대로면 다시 고르게 한다`() = runTest {
        val first = "서울 10:12 출발, 부산 13:35 도착"
        val second = "서울 11:58 출발, 부산 14:42 도착"
        fun list(vararg cards: String) = korailObservation(RESERVATION_TITLE, "결제 기한이 지난 예약 건은 목록에서 자동 삭제됩니다.",
            *cards.flatMap { listOf(it, "예약 취소") }.toTypedArray(), clickable = setOf("예약 취소"))
        for (pressedYes in listOf(true, false)) {
            val screen = FakeScreen(list(first, second))
            val session = startCancellation(screen, HelpMode.GUIDE)
            assertEquals("취소할 예약을 확인해 주세요", (session.state.value as HelpSessionState.WaitingForUser).title)
            screen.show(reservationConfirmation()); runCurrent()
            screen.show(if (pressedYes) list(first) else list(first, second)); runCurrent()
            if (pressedYes) {
                assertEquals(HelpSessionState.Completed("예약을 취소했어요. 다른 예약은 그대로 있어요."), session.state.value)
            } else {
                assertEquals("목록에 예약이 남아 있어요", (session.state.value as HelpSessionState.WaitingForUser).title)
            }
            assertTrue(screen.commands.isEmpty())
        }
    }

    @Test
    fun `목록을 움직여 보이는 카드가 바뀌면 새 화면을 기준으로 취소 결과를 비교한다`() = runTest {
        val cards = (1..3).map { "서울 1$it:00 출발, 부산 1${it + 3}:00 도착" }
        fun list(vararg shown: String) = korailObservation(RESERVATION_TITLE, "결제 기한이 지난 예약 건은 목록에서 자동 삭제됩니다.",
            *shown.flatMap { listOf(it, "예약 취소") }.toTypedArray(), clickable = setOf("예약 취소"))
        val screen = FakeScreen(list(cards[0], cards[1], cards[2]))
        val session = startCancellation(screen, HelpMode.GUIDE)
        // 아래로 움직여 두 카드만 보인 상태에서 확인 창을 열고 '아니오'를 눌렀다. 처음 화면과 비교하면 한 건이 빠진 것처럼 보인다.
        screen.show(list(cards[1], cards[2])); runCurrent()
        screen.show(reservationConfirmation()); runCurrent()
        screen.show(list(cards[1], cards[2])); runCurrent()
        assertEquals("목록에 예약이 남아 있어요", (session.state.value as HelpSessionState.WaitingForUser).title)
    }

    @Test
    fun `예약이 남아 다시 고르는 상태에서 새 확인 창 없이 비면 앞선 확인 창으로 완료하지 않는다`() = runTest {
        val screen = FakeScreen(reservationList())
        val session = startCancellation(screen, HelpMode.GUIDE)
        screen.show(reservationConfirmation()); runCurrent()
        screen.show(reservationList()); runCurrent()
        assertEquals("목록에 예약이 남아 있어요", (session.state.value as HelpSessionState.WaitingForUser).title)
        screen.show(emptyReservationList()); runCurrent()
        advanceTimeBy(timing.transitionWaitMillis + 1); runCurrent()
        assertTrue(session.state.value is HelpSessionState.Recovering)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `예약 조회에서 로그인 뒤 예약 목록을 받거나 홈으로 돌아오면 메뉴 조작을 반복하지 않는다`() = runTest {
        val menu = korailObservation("전체 서비스", "기차 예매", RESERVATION_MENU, clickable = setOf(RESERVATION_MENU))
        for (loggedIn in listOf(false, true)) {
            val screen = FakeScreen(menu)
            screen.onPerform = { screen.show(korailObservation("로그인", "비밀번호")) }
            val session = startCancellation(screen, HelpMode.AUTOMATE)
            advanceTimeBy(timing.actionDelayMillis + 1); runCurrent()
            assertEquals("코레일톡에 직접 로그인해 주세요", (session.state.value as HelpSessionState.WaitingForUser).title)

            screen.show(if (loggedIn) emptyReservationList() else menu); runCurrent()
            if (loggedIn) {
                assertEquals(HelpSessionState.Completed("취소할 결제 전 예약이 없어요."), session.state.value)
            } else {
                assertEquals(FailureReason.UNSUPPORTED_REQUEST, (session.state.value as HelpSessionState.Failed).reason)
            }
            assertEquals(listOf(RESERVATION_MENU), screen.commands.map { it.label })
        }
    }

    @Test
    fun `질문은 앱이 만들고 추가 답변에는 원래 해석과 필드 경로를 보낸다`() = runTest {
        val interpreter = ScriptedInterpreter { r ->
            // 형식이 틀린 시각만 앱이 다시 묻는다. 말하지 않은 시각(null)은 코레일톡에서 고른다.
            if (r.currentInterpretation == null) TripInterpretation(COMPLETE.copy(departureAfter = "오후"))
            else r.currentInterpretation.copy(conditions = r.currentInterpretation.conditions.copy(departureAfter = "00:00"))
        }
        val session = controller(interpreter)
        session.begin()
        session.submitText("  부산 표  ")
        runCurrent()
        assertTrue(session.state.value is HelpSessionState.ConfirmGoal)
        session.confirmGoal(true)
        assertEquals("departureAfter", (session.state.value as HelpSessionState.Question).question.field)
        assertEquals(1, interpreter.requests.size)
        session.answerQuestion("시간은 상관없어요")
        runCurrent()
        val request = interpreter.requests.last()
        assertEquals("departureAfter", request.answeringField)
        assertEquals("오후", request.currentInterpretation!!.conditions.departureAfter)
        assertNull(request.currentInterpretation.conditions.trainType)
        assertEquals("2026-11-05T13:20:00+09:00", request.referenceDateTime)
        val plan = (session.state.value as HelpSessionState.ConfirmPlan).plan
        assertEquals("00:00", plan.conditions.departureAfter)
        assertEquals(TrainType.ALL, plan.conditions.trainType)
        session.confirmPlan(true)
        assertEquals(HelpSessionState.ChooseMode, session.state.value)
    }

    @Test
    fun `수정은 확인을 무효화하고 기존 조건을 유지해 다시 해석한다`() = runTest {
        val interpreter = ScriptedInterpreter { r ->
            TripInterpretation(r.currentInterpretation?.conditions?.copy(arrivalStation = "대전") ?: COMPLETE)
        }
        val screen = FakeScreen(observation("부산"))
        val session = ready(interpreter, screen)
        // 모드 선택 후에는 별도 입력을 받지 않는다.
        session.submitText("무시할 글")
        assertEquals(1, interpreter.requests.size)
        session.stop()
        session.begin()
        session.submitText("부산 표")
        runCurrent()
        session.confirmGoal(true)
        session.confirmPlan(false)
        assertEquals(HelpSessionState.Input(false, editing = true), session.state.value)
        session.chooseMode(HelpMode.AUTOMATE)
        assertTrue(screen.commands.isEmpty())
        session.submitText("도착역은 대전")
        runCurrent()
        val request = interpreter.requests.last()
        assertEquals(COMPLETE, request.currentInterpretation?.conditions)
        assertNull(request.answeringField)
        assertEquals("대전", (session.state.value as HelpSessionState.ConfirmPlan).plan.conditions.arrivalStation)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `미해결 조건과 지원 밖 승객은 확인 전 실행하지 않는다`() = runTest {
        for (reply in listOf(
            TripInterpretation(COMPLETE, listOf("환승도 가능")),
            TripInterpretation(COMPLETE.copy(passengers = PassengerCounts(child = 1))),
        )) {
            val screen = FakeScreen(observation("부산"))
            val session = controller(ScriptedInterpreter { reply }, screen)
            session.begin(); session.submitText("요청"); runCurrent(); session.confirmGoal(true)
            assertTrue(session.state.value is HelpSessionState.Question)
            session.confirmPlan(true); session.chooseMode(HelpMode.AUTOMATE); settle()
            assertTrue(screen.commands.isEmpty())
            session.stop()
        }
    }

    @Test
    fun `빈 글과 없는 선택지 및 중복 제출은 해석을 추가 호출하지 않는다`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val engine = ScriptedInterpreter { gate.await(); TripInterpretation(COMPLETE.copy(passengers = null)) }
        val session = controller(engine)
        session.begin(); session.submitText(" ")
        assertEquals(HelpSessionState.Input(false), session.state.value)
        session.submitText("요청"); session.submitText("중복"); runCurrent()
        assertEquals(1, engine.requests.size)
        gate.complete(Unit); runCurrent(); session.confirmGoal(true)
        session.answerQuestion("혼자")
        assertEquals(1, engine.requests.size)
    }

    @Test
    fun `이해 확인 거절은 해석값을 가진 수정 입력으로 돌아간다`() = runTest {
        val engine = ScriptedInterpreter { TripInterpretation(COMPLETE) }
        val session = controller(engine)
        session.begin(); session.submitText("요청"); runCurrent(); session.confirmGoal(false)
        assertEquals(HelpSessionState.Input(true, editing = true), session.state.value)
        session.submitText("수정"); runCurrent()
        assertEquals(COMPLETE, engine.requests.last().currentInterpretation?.conditions)
        assertTrue(session.state.value is HelpSessionState.ConfirmGoal)
    }

    @Test
    fun `중단에 협조하지 않는 해석의 늦은 결과도 버린다`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val engine = ScriptedInterpreter {
            withContext(NonCancellable) { gate.await(); TripInterpretation(COMPLETE) }
        }
        val session = controller(engine)
        session.begin(); session.submitText("요청"); runCurrent(); session.stop()
        gate.complete(Unit); settle()
        assertEquals(HelpSessionState.Idle, session.state.value)
    }

    @Test
    fun `해석 시간 초과와 엔진 실패를 표시한다`() = runTest {
        val session = controller(ScriptedInterpreter { awaitCancellation() })
        session.begin(); session.submitText("요청"); settle()
        assertEquals(HelpSessionState.Failed(FailureReason.ENGINE_TIMEOUT, null, false), session.state.value)
        val failed = controller(object : TripInterpretationEngine {
            override suspend fun interpret(request: TripInterpretationRequest) = EngineResult.Failure(EngineError.NOT_AVAILABLE)
        })
        failed.begin(); failed.submitText("요청"); runCurrent()
        assertEquals(HelpSessionState.Failed(FailureReason.ENGINE_NOT_AVAILABLE, null, false), failed.state.value)
    }

    @Test
    fun `질문 중 음성 확정문은 답변 필드로 해석하고 다른 조건을 전달한다`() = runTest {
        val speech = ControlledSpeech()
        val engine = ScriptedInterpreter { r ->
            TripInterpretation(if (r.currentInterpretation == null) COMPLETE.copy(passengers = null) else COMPLETE)
        }
        val session = controller(engine, speech = speech)
        session.begin(); session.submitText("요청"); runCurrent(); session.confirmGoal(true)
        session.startVoice(); runCurrent()
        speech.events.emit(SpeechEvent.Partial("어른")); runCurrent()
        assertEquals(HelpSessionState.Listening("어른"), session.state.value)
        session.finishVoice(); assertEquals(1, speech.finishCount)
        speech.events.emit(SpeechEvent.Final("어른 1명")); runCurrent()
        assertEquals("passengers", engine.requests.last().answeringField)
        assertEquals("어른 1명", engine.requests.last().userText)
        assertTrue(session.state.value is HelpSessionState.ConfirmPlan)
    }

    @Test
    fun `질문 중 음성 취소와 빈 확정문은 원래 질문으로 돌아간다`() = runTest {
        val speech = ControlledSpeech()
        val session = controller(ScriptedInterpreter { TripInterpretation(COMPLETE.copy(passengers = null)) }, speech = speech)
        session.begin(); session.submitText("요청"); runCurrent(); session.confirmGoal(true)
        val question = session.state.value
        session.startVoice(); runCurrent(); session.cancelVoice()
        speech.events.emit(SpeechEvent.Final("늦은 결과")); runCurrent()
        assertEquals(question, session.state.value)
        session.startVoice(); runCurrent(); speech.events.emit(SpeechEvent.Final(" ")); runCurrent()
        assertEquals(question, session.state.value)
    }

    @Test
    fun `처음 음성으로 요청하고 인식 실패와 시간 초과도 처리한다`() = runTest {
        val speech = ControlledSpeech()
        val session = controller(speech = speech)
        session.begin(); session.startVoice(); runCurrent()
        speech.events.emit(SpeechEvent.Final("부산 표")); runCurrent()
        assertTrue(session.state.value is HelpSessionState.ConfirmGoal)
        session.stop(); session.begin(); session.startVoice(); runCurrent()
        speech.events.emit(SpeechEvent.Failed(EngineError.FAILED)); runCurrent()
        assertEquals(HelpSessionState.Failed(FailureReason.ENGINE_FAILED, null, false), session.state.value)
        session.reset(); session.begin(); session.startVoice(); settle()
        assertEquals(HelpSessionState.Failed(FailureReason.ENGINE_TIMEOUT, null, false), session.state.value)
    }

    @Test
    fun `정상 자동 수행은 AI 추가 호출 없이 규칙으로 한 번 누르고 새 관찰로 완료한다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        screen.onPerform = { screen.show(observation("부산", "도착역: 부산")) }
        val engine = ScriptedInterpreter { TripInterpretation(COMPLETE) }
        val session = ready(engine, screen, normalRules())
        session.chooseMode(HelpMode.AUTOMATE); runCurrent()
        assertTrue(session.state.value is HelpSessionState.Automating)
        assertTrue(screen.commands.isEmpty())
        settle()
        assertEquals(1, screen.commands.size)
        assertEquals(1, engine.requests.size)
        assertEquals(HelpSessionState.Completed("끝"), session.state.value)
    }

    @Test
    fun `안내는 자동 클릭 없이 강조하고 사용자 조작을 확인한다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val session = ready(screen = screen, rules = normalRules())
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        assertTrue(session.state.value is HelpSessionState.Guiding)
        assertTrue(screen.commands.isEmpty())
        screen.show(observation("부산", "도착역: 부산")); runCurrent()
        assertEquals(HelpSessionState.Completed("끝"), session.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `규칙 결정 중 바뀐 화면의 오래된 완료도 적용하지 않는다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        var calls = 0
        val rules = HelpFlowRules { _, _ ->
            calls++
            if (calls == 1) screen.show(observation("대전"))
            if (calls == 1) RuleDecision.Finished("오래된 완료") else RuleDecision.Unsupported("새 화면")
        }
        val session = ready(screen = screen, rules = rules)
        session.chooseMode(HelpMode.AUTOMATE); settle()
        assertEquals(2, calls)
        assertEquals(HelpSessionState.Failed(FailureReason.UNSUPPORTED_REQUEST, "새 화면", true), session.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `중단하면 지연 중인 클릭이 실행되지 않는다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val session = ready(screen = screen, rules = normalRules())
        session.chooseMode(HelpMode.AUTOMATE); runCurrent(); session.stop(); settle()
        assertEquals(HelpSessionState.Stopped, session.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `앱 종료는 지연 중인 클릭을 취소하고 다시 열 때 새 세션으로 시작한다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val session = ready(screen = screen, rules = normalRules())
        session.chooseMode(HelpMode.AUTOMATE); runCurrent()
        session.exit(); settle()
        assertEquals(HelpSessionState.Idle, session.state.value)
        assertTrue(screen.commands.isEmpty())
        session.begin()
        assertEquals(HelpSessionState.Input(isRetry = false), session.state.value)
    }

    @Test
    fun `실행 직전 화면 변경이면 새 화면을 재판정한다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        screen.result = TapResult.SCREEN_CHANGED
        screen.onPerform = { screen.show(observation("부산", "도착역: 부산")) }
        val session = ready(screen = screen, rules = normalRules())
        session.chooseMode(HelpMode.AUTOMATE); settle()
        assertEquals(HelpSessionState.Completed("끝"), session.state.value)
        assertEquals(1, screen.commands.size)
    }

    @Test
    fun `기대 조건이 이미 충족되거나 대상이 없거나 여러 개면 실행하지 않는다`() = runTest {
        for (observation in listOf(observation("부산", "도착역: 부산"), observation("대전"), observation("부산", "부산"))) {
            val screen = FakeScreen(observation)
            val session = ready(screen = screen, rules = HelpFlowRules { _, _ -> RuleDecision.Next(STEP) })
            session.chooseMode(HelpMode.AUTOMATE); settle()
            assertEquals(HelpSessionState.Failed(FailureReason.INVALID_PROPOSAL, null, true), session.state.value)
            assertTrue(screen.commands.isEmpty())
        }
    }

    @Test
    fun `무진척은 같은 조작을 다시 보내지 않고 결과 확인 대기로 바꾸며 늦은 결과는 받아들인다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val session = ready(screen = screen, rules = normalRules())
        session.chooseMode(HelpMode.AUTOMATE); settle()
        assertEquals(1, screen.commands.size)
        assertEquals(HelpSessionState.Recovering(HelpMode.AUTOMATE, RecoveryReason.ACTION_UNCERTAIN), session.state.value)
        // 다시 확인해도 규칙이 같은 조작을 제안하면 보내지 않는다.
        session.resumeRecovery(); settle()
        assertEquals(1, screen.commands.size)
        assertEquals(HelpSessionState.Recovering(HelpMode.AUTOMATE, RecoveryReason.ACTION_UNCERTAIN), session.state.value)
        screen.show(observation("부산", "도착역: 부산")); settle()
        assertEquals(HelpSessionState.Completed("끝"), session.state.value)
        assertEquals(1, screen.commands.size)
    }

    @Test
    fun `전달되지 않은 조작은 읽기 복구 횟수 안에서만 다시 시도하고 전달 뒤 이탈은 결과 미확인으로 구분한다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        screen.result = TapResult.FAILED
        val session = ready(screen = screen, rules = normalRules(), readTiming = timing.copy(screenReadRetryCount = 2))
        session.chooseMode(HelpMode.AUTOMATE); settle()
        assertEquals(3, screen.commands.size)
        assertEquals(HelpSessionState.Recovering(HelpMode.AUTOMATE, RecoveryReason.READ_FAILED), session.state.value)
        session.stop()
        screen.commands.clear()
        screen.result = TapResult.SENT; screen.onPerform = { screen.show(null) }
        val left = ready(screen = screen, rules = normalRules())
        left.chooseMode(HelpMode.AUTOMATE); settle()
        assertEquals(1, screen.commands.size)
        assertEquals(HelpSessionState.Recovering(HelpMode.AUTOMATE, RecoveryReason.ACTION_UNCERTAIN), left.state.value)
    }

    @Test
    fun `안내 중 이탈하면 기다렸다가 복귀 후 이어간다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val session = ready(screen = screen, rules = normalRules())
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        screen.show(null); runCurrent()
        assertEquals(HelpSessionState.WaitingForTarget(HelpMode.GUIDE), session.state.value)
        screen.show(observation("부산")); runCurrent()
        assertTrue(session.state.value is HelpSessionState.Guiding)
        session.stop()
    }

    @Test
    fun `대상 대기 시간 초과와 서비스 꺼짐 및 진행 중 해제를 처리한다`() = runTest {
        val screen = FakeScreen(null)
        val session = ready(screen = screen)
        session.chooseMode(HelpMode.GUIDE); settle()
        // 대기 시간이 지나도 실패로 끝내지 않고, 대상이 보이면 이어간다.
        assertEquals(HelpSessionState.Recovering(HelpMode.GUIDE, RecoveryReason.TARGET_AWAY), session.state.value)
        screen.show(observation("부산")); runCurrent()
        assertEquals(HelpSessionState.Completed("끝"), session.state.value)
        screen.show(null)
        screen.connected.value = false
        val off = ready(screen = screen)
        off.chooseMode(HelpMode.GUIDE)
        assertEquals(HelpSessionState.Failed(FailureReason.ACCESSIBILITY_OFF, null, false), off.state.value)
        screen.connected.value = true; screen.show(observation("부산"))
        val lost = ready(screen = screen, rules = normalRules())
        lost.chooseMode(HelpMode.AUTOMATE); runCurrent(); screen.connected.value = false; settle()
        assertEquals(HelpSessionState.Failed(FailureReason.SERVICE_LOST, null, true), lost.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `규칙이 진척을 반복하면 단계 상한에서 멈춘다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        var step = 0
        screen.onPerform = { screen.show(observation("부산", "상태${step}")) }
        val rules = HelpFlowRules { _, _ ->
            step++
            RuleDecision.Next(STEP.copy(expected = ExpectedChange("상태${step}")))
        }
        val session = ready(screen = screen, rules = rules)
        session.chooseMode(HelpMode.AUTOMATE); settle()
        assertEquals(5, screen.commands.size)
        assertEquals(HelpSessionState.Failed(FailureReason.STEP_LIMIT, null, true), session.state.value)
    }

    @Test
    fun `확인 뒤 날짜가 지나면 실행 대신 날짜를 다시 묻는다`() = runTest {
        var now = NOW
        val session = controller(ScriptedInterpreter { TripInterpretation(COMPLETE.copy(travelDate = "2026-11-05")) }, clock = { now })
        session.begin(); session.submitText("요청"); runCurrent(); session.confirmGoal(true); session.confirmPlan(true)
        now += 86_400_000L
        session.chooseMode(HelpMode.AUTOMATE)
        assertEquals("travelDate", (session.state.value as HelpSessionState.Question).question.field)
    }

    @Test
    fun `완료와 중단 뒤 새 요청은 이전 해석을 받지 않는다`() = runTest {
        val engine = ScriptedInterpreter { TripInterpretation(COMPLETE) }
        val session = ready(engine)
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        session.reset(); session.begin(); session.submitText("새 요청"); runCurrent()
        assertNull(engine.requests.last().currentInterpretation)
    }

    @Test
    fun `음성이 즉시 끝나도 이어진 해석의 작업 소유권을 잃지 않는다`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val engine = ScriptedInterpreter {
            withContext(NonCancellable) { gate.await(); TripInterpretation(COMPLETE) }
        }
        val speech = object : SpeechRecognitionEngine {
            override fun start() = object : SpeechRecognition {
                override val events = flowOf(SpeechEvent.Final("즉시 확정"))
                override fun finishSpeaking() = Unit
            }
        }
        val immediateScope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val session = HelpSessionController(immediateScope, speech, engine, normalRules(),
            FakeScreen(observation("부산")), timing, { NOW })
        session.begin(); session.startVoice(); session.stop()
        gate.complete(Unit); runCurrent()
        assertEquals(HelpSessionState.Idle, session.state.value)
    }

    @Test
    fun `자동 수행은 창 전환의 빈 관찰 뒤 새 기대 화면을 기다리고 중복 클릭하지 않는다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        screen.onPerform = {
            screen.show(null)
            backgroundScope.launch {
                delay(20)
                screen.show(observation("도착역: 부산"))
            }
        }
        val session = ready(screen = screen, rules = normalRules())
        session.chooseMode(HelpMode.AUTOMATE); settle()
        assertTrue(session.state.value is HelpSessionState.Completed)
        assertEquals(1, screen.commands.size)
    }

    @Test
    fun `후보가 없을 때 원래 조건을 보관해 다시 묻고 재확인 전에는 실행하지 않는다`() = runTest {
        val engine = ScriptedInterpreter { TripInterpretation(COMPLETE) }
        val screen = FakeScreen(observation("부산"))
        val question = ConditionQuestion("conditions", "시간을 바꿀까요?")
        val session = ready(engine, screen, HelpFlowRules { _, _ -> RuleDecision.Reconfirm(question) })
        session.chooseMode(HelpMode.AUTOMATE); runCurrent()
        assertEquals(HelpSessionState.Question(question), session.state.value)
        session.submitText("시간은 상관없어요"); runCurrent()
        assertEquals(COMPLETE, engine.requests.last().currentInterpretation!!.conditions)
        assertEquals("conditions", engine.requests.last().answeringField)
        assertTrue(session.state.value is HelpSessionState.ConfirmPlan)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `안내와 자동 수행 모두 직접 로그인 중에는 클릭하지 않고 새 완료 화면을 기다린다`() = runTest {
        for (mode in HelpMode.entries) {
            val screen = FakeScreen(observation("로그인"))
            val rules = HelpFlowRules { _, o ->
                if (o.hasText("완료")) RuleDecision.Finished("예약 완료")
                else RuleDecision.UserAction("직접 로그인", "앱에서 처리해 주세요", ExpectedChange("완료"))
            }
            val session = ready(screen = screen, rules = rules)
            session.chooseMode(mode); runCurrent()
            assertTrue(session.state.value is HelpSessionState.WaitingForUser)
            assertTrue(screen.commands.isEmpty())
            screen.show(observation("완료")); runCurrent()
            assertEquals(HelpSessionState.Completed("예약 완료"), session.state.value)
            assertTrue(screen.commands.isEmpty())
        }
    }

    @Test
    fun `말하지 않은 날짜와 시간은 화면에서 고른 값으로 채워 같은 실행에서 이어가고 해석 사본에도 남긴다`() = runTest {
        for (mode in HelpMode.entries) {
            val events = mutableListOf<DiagnosticEvent>()
            val diagnostics = SessionDiagnostics({ events += it }, monotonicMillis = { testScheduler.currentTime })
            val original = COMPLETE.copy(travelDate = null, departureAfter = null)
            val engine = ScriptedInterpreter { r -> r.currentInterpretation ?: TripInterpretation(original) }
            val screen = FakeScreen(observation("달력"))
            val seen = mutableListOf<TripConditions>()
            val question = ConditionQuestion("conditions", "조건을 바꿀까요?")
            val rules = HelpFlowRules { c, o ->
                seen += c
                when {
                    c.travelDate == null && o.hasText("적용") -> RuleDecision.ScheduleChosen("2026-11-07", "14:00")
                    c.travelDate == null -> RuleDecision.UserAction("원하는 날짜와 시간을 골라 주세요", "본문", ExpectedChange("적용"))
                    else -> RuleDecision.Reconfirm(question)
                }
            }
            val session = ready(engine, screen, rules, diagnostics = diagnostics)
            session.chooseMode(mode); runCurrent()
            assertTrue(session.state.value is HelpSessionState.WaitingForUser)
            screen.show(observation("적용")); runCurrent()
            assertEquals(HelpSessionState.Question(question), session.state.value)
            assertTrue(screen.commands.isEmpty())
            assertEquals(COMPLETE.copy(travelDate = "2026-11-07", departureAfter = "14:00"), seen.last().copy(
                trainType = null, cabinClass = null, seatPosition = null, seatDirection = null))
            assertNull(original.travelDate)
            // 다시 묻는 답변에도 고른 날짜·시간을 이전 해석으로 넘긴다.
            session.submitText("조건 유지"); runCurrent()
            assertEquals("2026-11-07", engine.requests.last().currentInterpretation!!.conditions.travelDate)
            assertEquals("14:00", engine.requests.last().currentInterpretation!!.conditions.departureAfter)
            val chosen = events.single { it.name == "schedule.chosen" }.fields
            assertEquals(true, chosen["accepted"]); assertEquals(true, chosen["dateFilled"]); assertEquals(true, chosen["timeFilled"])
            assertTrue(chosen.values.none { it.toString().contains("2026") || it.toString().contains("14:00") })
            session.stop()
        }
    }

    @Test
    fun `화면에서 읽은 날짜가 지났거나 형식이 틀리면 조회하지 않고 멈춘다`() = runTest {
        val screen = FakeScreen(observation("적용"))
        val rules = HelpFlowRules { c, _ ->
            if (c.departureAfter == null) RuleDecision.ScheduleChosen(null, "25:00") else RuleDecision.Finished("끝")
        }
        val session = ready(ScriptedInterpreter { TripInterpretation(COMPLETE.copy(departureAfter = null)) }, screen, rules)
        session.chooseMode(HelpMode.AUTOMATE); runCurrent()
        val failed = session.state.value as HelpSessionState.Failed
        assertEquals(FailureReason.UNSUPPORTED_REQUEST, failed.reason)
        assertTrue(screen.commands.isEmpty())
    }

    @Test
    fun `채울 날짜와 시간이 없는데 고른 값이 오면 같은 화면을 반복 판단하지 않고 멈춘다`() = runTest {
        val screen = FakeScreen(observation("적용"))
        var evaluations = 0
        val rules = HelpFlowRules { _, _ -> evaluations++; RuleDecision.ScheduleChosen("2026-11-07", "14:00") }
        val session = ready(screen = screen, rules = rules)
        session.chooseMode(HelpMode.AUTOMATE); runCurrent()
        assertEquals(FailureReason.UNSUPPORTED_REQUEST, (session.state.value as HelpSessionState.Failed).reason)
        assertEquals(1, evaluations)
    }

    @Test
    fun `안내 대상이 남아 있어도 다른 화면 변화가 생기면 규칙으로 다시 대조한다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val rules = HelpFlowRules { _, o -> RuleDecision.Next(if (o.hasText("대전")) STEP.copy(target = TargetRef("대전")) else STEP) }
        val session = ready(screen = screen, rules = rules)
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        screen.show(observation("부산", "대전")); runCurrent()
        assertEquals("대전", (session.state.value as HelpSessionState.Guiding).step.target.label)
        assertTrue(screen.commands.isEmpty())
        session.stop()
    }

    @Test
    fun `승객 직접 입력은 AI 없이 원본과 다른 조건을 보존하고 잘못된 합계를 거부한다`() = runTest {
        val reply = TripInterpretation(COMPLETE.copy(passengers = null))
        val engine = ScriptedInterpreter { reply }
        val session = controller(engine)
        session.begin(); session.submitText("부산 표"); runCurrent(); session.confirmGoal(true)
        for ((adult, senior) in listOf(0 to 0, -1 to 2, 10 to 0, 5 to 5)) {
            session.submitPassengers(adult, senior)
            assertTrue(session.state.value is HelpSessionState.Question)
        }
        session.submitPassengers(2, 1)
        val plan = (session.state.value as HelpSessionState.ConfirmPlan).plan
        assertEquals(PassengerCounts(adult = 2, senior = 1), plan.conditions.passengers)
        assertEquals(COMPLETE.arrivalStation, plan.conditions.arrivalStation)
        assertNull(reply.conditions.passengers)
        assertEquals(1, engine.requests.size)
        session.submitPassengers(9, 0) // 승객 질문 밖에서는 입력을 받지 않는다
        assertEquals(plan, (session.state.value as HelpSessionState.ConfirmPlan).plan)
        session.stop(); session.begin(); session.submitText("다시 요청"); runCurrent(); session.confirmGoal(true)
        session.submitPassengers(4, 5)
        assertEquals(9, (session.state.value as HelpSessionState.ConfirmPlan).plan.conditions.passengers!!.let { it.adult + it.senior })
        assertEquals(2, engine.requests.size)
    }

    @Test
    fun `미해결 출구는 AI 없이 미해결 항목만 뺀 사본으로 다음 질문에 간다`() = runTest {
        val reply = TripInterpretation(COMPLETE.copy(passengers = null), listOf("3시 전에"))
        val engine = ScriptedInterpreter { reply }
        val session = controller(engine)
        session.begin(); session.submitText("부산 3시 전에"); runCurrent(); session.confirmGoal(true)
        assertEquals("unresolved", (session.state.value as HelpSessionState.Question).question.field)
        session.dropUnresolved()
        assertEquals("passengers", (session.state.value as HelpSessionState.Question).question.field)
        session.dropUnresolved() // 미해결 질문 밖에서는 받지 않는다
        assertEquals("passengers", (session.state.value as HelpSessionState.Question).question.field)
        session.submitPassengers(1, 0)
        val plan = (session.state.value as HelpSessionState.ConfirmPlan).plan
        assertEquals(COMPLETE.arrivalStation, plan.conditions.arrivalStation)
        assertEquals(COMPLETE.departureAfter, plan.conditions.departureAfter)
        assertEquals(listOf("3시 전에"), reply.unresolved)
        assertEquals(1, engine.requests.size)
    }

    @Test
    fun `미분류 전환 뒤 빈 관찰과 정상 화면으로 복원되면 양 모드 모두 클릭 없이 이어간다`() = runTest {
        for (mode in HelpMode.entries) {
            val screen = FakeScreen(observation("전환중"))
            val rules = HelpFlowRules { _, o ->
                if (o.hasText("정상 화면")) RuleDecision.Finished("끝") else RuleDecision.Unrecognized("화면 대기")
            }
            val session = ready(screen = screen, rules = rules)
            session.chooseMode(mode); runCurrent()
            assertTrue(session.state.value is HelpSessionState.Thinking)
            advanceTimeBy(100); screen.show(null); runCurrent()
            advanceTimeBy(100); screen.show(observation("정상 화면")); runCurrent()
            assertTrue(session.state.value is HelpSessionState.Completed)
            assertTrue(screen.commands.isEmpty())
        }
    }

    @Test
    fun `미분류 관찰이 계속 바뀌어도 대기 상한은 갱신하지 않고 명시적 실패는 바로 끝낸다`() = runTest {
        val screen = FakeScreen(observation("전환중"))
        val session = ready(screen = screen, rules = HelpFlowRules { _, _ -> RuleDecision.Unrecognized("화면 대기") },
            readTiming = timing.copy(transitionWaitMillis = 500))
        session.chooseMode(HelpMode.AUTOMATE); runCurrent()
        repeat(4) { advanceTimeBy(100); screen.show(observation("전환중$it")); runCurrent() }
        assertTrue(session.state.value is HelpSessionState.Thinking)
        advanceTimeBy(101); runCurrent()
        // 안정화 시간을 다 쓰면 실패 대신 사용자 선택을 기다린다.
        assertEquals(HelpSessionState.Recovering(HelpMode.AUTOMATE, RecoveryReason.SCREEN_UNSTABLE), session.state.value)
        assertTrue(screen.commands.isEmpty())
        session.stop()
        val explicit = ready(screen = screen, rules = HelpFlowRules { _, _ -> RuleDecision.Unsupported("열차 정보를 읽지 못했어요.") })
        explicit.chooseMode(HelpMode.GUIDE); runCurrent()
        assertEquals(HelpSessionState.Failed(FailureReason.UNSUPPORTED_REQUEST, "열차 정보를 읽지 못했어요.", true), explicit.state.value)
    }

    @Test
    fun `미분류 대기 중 중단하면 늦은 정상 화면으로도 재개하지 않는다`() = runTest {
        val screen = FakeScreen(observation("전환중"))
        val session = ready(screen = screen, rules = HelpFlowRules { _, _ -> RuleDecision.Unrecognized("화면 대기") })
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        session.stop(); screen.show(observation("정상 화면")); settle()
        assertEquals(HelpSessionState.Stopped, session.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test fun `같은 화면의 OCR을 간격을 두고 다시 읽어 양 모드에서 회복한다`() = runTest {
        for (mode in HelpMode.entries) {
            val screen = FakeScreen(observation("조회"))
            screen.onReadOcr = { o -> if (screen.ocrReads < 3) o else o.copy(ocr = ScreenOcr(1, emptyList())) }
            val rules = object : HelpFlowRules {
                override fun needsOcr(observation: ScreenObservation) = true
                override fun nextStep(conditions: TripConditions, observation: ScreenObservation) =
                    if (observation.ocr == null) RuleDecision.Unrecognized("읽기 실패") else RuleDecision.Finished("끝")
            }
            val session = ready(screen = screen, rules = rules, readTiming = timing.copy(screenReadRetryDelayMillis = 100))
            session.chooseMode(mode); runCurrent()
            assertEquals(1, screen.ocrReads)
            advanceTimeBy(99); runCurrent(); assertEquals(1, screen.ocrReads)
            advanceTimeBy(102); runCurrent()
            assertEquals(3, screen.ocrReads)
            assertTrue(session.state.value is HelpSessionState.Completed)
            assertTrue(screen.commands.isEmpty())
        }
    }

    @Test fun `읽기 실패는 설정한 추가 횟수까지만 다시 읽고 다시 확인하면 새 예산으로 읽으며 중단하면 멈춘다`() = runTest {
        for (cancel in listOf(false, true)) {
            val screen = FakeScreen(observation("조회"))
            val rules = object : HelpFlowRules {
                override fun needsOcr(observation: ScreenObservation) = true
                override fun nextStep(conditions: TripConditions, observation: ScreenObservation) = RuleDecision.Unrecognized("읽기 실패")
            }
            val session = ready(screen = screen, rules = rules, readTiming = timing.copy(screenReadRetryDelayMillis = 100, screenReadRetryCount = 2))
            session.chooseMode(HelpMode.AUTOMATE); runCurrent()
            if (cancel) session.stop()
            advanceTimeBy(1000); runCurrent()
            assertEquals(if (cancel) 1 else 3, screen.ocrReads)
            if (cancel) assertEquals(HelpSessionState.Stopped, session.state.value)
            else {
                assertEquals(HelpSessionState.Recovering(HelpMode.AUTOMATE, RecoveryReason.READ_FAILED), session.state.value)
                session.resumeRecovery(); advanceTimeBy(1000); runCurrent()
                assertEquals(6, screen.ocrReads)
                session.stop()
            }
            assertTrue(screen.commands.isEmpty())
        }
    }

    @Test fun `OCR 미연결은 한 번만 읽고 재시도하지 않는다`() = runTest {
        val screen = FakeScreen(observation("조회"))
        screen.onReadOcr = { it.copy(ocrFailure = EngineError.NOT_AVAILABLE) }
        val rules = object : HelpFlowRules {
            override fun needsOcr(observation: ScreenObservation) = true
            override fun nextStep(conditions: TripConditions, observation: ScreenObservation) =
                if (observation.ocrFailure == EngineError.NOT_AVAILABLE) RuleDecision.Unsupported("미연결") else RuleDecision.Unrecognized("읽기 실패")
        }
        val session = ready(screen = screen, rules = rules)
        session.chooseMode(HelpMode.AUTOMATE); settle()
        assertEquals(1, screen.ocrReads)
        assertEquals(HelpSessionState.Failed(FailureReason.UNSUPPORTED_REQUEST, "미연결", true), session.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test fun `느린 OCR 호출은 복구 시간으로 자르지 않고 다음 시도 전에만 시간을 검사한다`() = runTest {
        val screen = FakeScreen(observation("조회"))
        screen.onReadOcr = { if (screen.ocrReads > 1) delay(10_000); it }
        val rules = object : HelpFlowRules {
            override fun needsOcr(observation: ScreenObservation) = true
            override fun nextStep(conditions: TripConditions, observation: ScreenObservation) = RuleDecision.Unrecognized("읽기 실패")
        }
        val session = ready(screen = screen, rules = rules, readTiming = timing.copy(screenReadRetryDelayMillis = 100, readEpisodeMillis = 5_000))
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        advanceTimeBy(6_000); runCurrent()
        assertEquals(2, screen.ocrReads)
        assertTrue(session.state.value is HelpSessionState.Thinking)
        advanceTimeBy(5_000); runCurrent()
        assertEquals(2, screen.ocrReads)
        assertEquals(HelpSessionState.Recovering(HelpMode.GUIDE, RecoveryReason.READ_FAILED), session.state.value)
        assertTrue(screen.commands.isEmpty())
        session.stop()
    }

    @Test fun `F03 전환 대기 뒤 새 화면의 첫 OCR은 이전 미분류 마감으로 잘리지 않는다`() = runTest {
        val transition = observation("전환")
        val results = observation("조회")
        val screen = FakeScreen(transition)
        screen.onReadOcr = { delay(1_000); it }
        val rules = object : HelpFlowRules {
            override fun needsOcr(observation: ScreenObservation) = observation.hasText("조회")
            override fun nextStep(conditions: TripConditions, observation: ScreenObservation) =
                if (observation.hasText("조회")) RuleDecision.Finished("끝") else RuleDecision.Unrecognized("전환 중")
        }
        val session = ready(screen = screen, rules = rules)
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        screen.show(results)
        settle()
        assertEquals(1, screen.ocrReads)
        assertEquals(HelpSessionState.Completed("끝"), session.state.value)
    }

    @Test fun `읽기 재시도 번호와 종료 원인은 결과 확인 뒤에도 진단에 남고 상한 설정을 따른다`() = runTest {
        for (limit in listOf(2, 4)) {
            val events = mutableListOf<DiagnosticEvent>()
            val diagnostics = SessionDiagnostics({ events += it }, monotonicMillis = { testScheduler.currentTime })
            val screen = FakeScreen(observation("조회"))
            val rules = object : HelpFlowRules {
                override fun needsOcr(observation: ScreenObservation) = true
                override fun screenKind(observation: ScreenObservation) = "results"
                override fun nextStep(conditions: TripConditions, observation: ScreenObservation) =
                    RuleDecision.Unrecognized("열차 정보를 읽지 못했어요.", "OCR_EMPTY")
            }
            val session = ready(screen = screen, rules = rules, diagnostics = diagnostics,
                readTiming = timing.copy(screenReadRetryCount = limit))
            session.chooseMode(HelpMode.AUTOMATE); runCurrent()
            val waiting = diagnostics.snapshot.value
            assertEquals(DiagnosticPhase.RETRY_WAIT, waiting.phase)
            assertEquals(1 to limit, waiting.retryIndex to waiting.retryLimit)
            assertEquals("OCR_EMPTY", waiting.reasonCode)
            settle()
            assertEquals(HelpSessionState.Recovering(HelpMode.AUTOMATE, RecoveryReason.READ_FAILED), session.state.value)
            assertEquals(DiagnosticPhase.RECOVERY, diagnostics.snapshot.value.phase)
            session.stop(); session.reset()
            assertEquals(HelpSessionState.Idle, session.state.value)
            val end = diagnostics.snapshot.value.lastEnd!!
            assertEquals(listOf("STOPPED", "USER_STOP", "results.read"), listOf(end.outcome, end.reasonCode, end.stepId))
            assertEquals(DiagnosticPhase.RECOVERY, end.phase)
            assertEquals(limit to limit, end.retryIndex to end.retryLimit)
            val reads = events.filter { it.name == "read.attempt.started" }
            assertEquals(screen.ocrReads, reads.size)
            assertEquals((0..limit).toList(), reads.map { it.fields["retryIndex"] })
            assertEquals("COUNT", events.single { it.name == "retry.exhausted" }.fields["limit"])
            assertEquals(1, events.count { it.name == DiagnosticEvent.SESSION_END })
            assertTrue(events.indexOfFirst { it.name == "result.confirmed" } > events.indexOfFirst { it.name == DiagnosticEvent.SESSION_END })
            assertEquals((1L..events.size).toList(), events.map { it.seq })
            // 반복된 Thinking 설정도 읽기 시도마다 기록한다.
            assertEquals(limit + 1, events.count { it.name == "state" && it.fields["state"] == "Thinking" })
            assertTrue(screen.commands.isEmpty())
        }
    }

    @Test fun `재시도 뒤 정상 결정이 나오면 이전 재시도 번호와 실패 코드를 표시에서 지운다`() = runTest {
        val diagnostics = SessionDiagnostics(monotonicMillis = { testScheduler.currentTime })
        val screen = FakeScreen(observation("부산"))
        var calls = 0
        val rules = object : HelpFlowRules {
            override fun needsOcr(observation: ScreenObservation) = true
            override fun nextStep(conditions: TripConditions, observation: ScreenObservation) =
                if (++calls == 1) RuleDecision.Unrecognized("읽기 실패", "OCR_EMPTY") else RuleDecision.Next(STEP)
        }
        val session = ready(screen = screen, rules = rules, diagnostics = diagnostics)
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        assertEquals("OCR_EMPTY", diagnostics.snapshot.value.reasonCode)
        advanceTimeBy(150); runCurrent()
        assertTrue(session.state.value is HelpSessionState.Guiding)
        val guiding = diagnostics.snapshot.value
        assertEquals(DiagnosticPhase.GUIDE, guiding.phase)
        assertNull(guiding.reasonCode)
        assertNull(guiding.retryIndex)
        session.stop()
    }

    @Test fun `새 세션은 새 식별자를 받고 요청·화면·안내 원문은 진단 이벤트에 남지 않는다`() = runTest {
        val events = mutableListOf<DiagnosticEvent>()
        val diagnostics = SessionDiagnostics({ events += it }, monotonicMillis = { testScheduler.currentTime })
        val screen = FakeScreen(observation("SENTINEL9 조회"))
        screen.onReadOcr = { it.copy(ocr = ScreenOcr(3, listOf(ObservedNode("SENTINEL9 KTX 001", null, true, true, ScreenBounds(0, 0, 9, 9))))) }
        val rules = object : HelpFlowRules {
            override fun needsOcr(observation: ScreenObservation) = true
            override fun nextStep(conditions: TripConditions, observation: ScreenObservation) =
                RuleDecision.Unsupported("SENTINEL9 서울역 안내", "SORT_UNVERIFIED")
        }
        val session = ready(screen = screen, rules = rules, diagnostics = diagnostics, request = "SENTINEL9 서울에서 부산")
        val first = diagnostics.snapshot.value.sessionId
        session.chooseMode(HelpMode.GUIDE); settle()
        assertEquals("SENTINEL9 서울역 안내", (session.state.value as HelpSessionState.Failed).detail)
        session.reset(); session.begin()
        assertNotEquals(first, diagnostics.snapshot.value.sessionId)
        assertEquals("SORT_UNVERIFIED", diagnostics.snapshot.value.lastEnd?.reasonCode)
        val values = events.flatMap { it.fields.values + it.name }.map { it.toString() }
        assertTrue(values.none { it.contains("SENTINEL9") || it.any { c -> c in '가'..'힣' } })
    }

    @Test fun `원문 기록을 켜면 요청·해석값·요청 단계 문구를 남기고 시간 누락은 일반 이벤트로도 보인다`() = runTest {
        val events = mutableListOf<DiagnosticEvent>()
        val diagnostics = SessionDiagnostics({ events += it }, monotonicMillis = { testScheduler.currentTime }, rawTextEnabled = { true })
        val interpreter = ScriptedInterpreter { TripInterpretation(COMPLETE.copy(departureAfter = null)) }
        val session = controller(interpreter = interpreter, diagnostics = diagnostics)
        session.begin(); session.submitText("서울에서 부산으로 가는 12시 열차"); runCurrent()
        session.confirmGoal(true)
        // 시간 누락은 질문하지 않고 최종 확인에 '코레일톡에서 고르기'로 보인다.
        assertTrue(session.state.value is HelpSessionState.ConfirmPlan)

        fun raw(name: String) = events.filter { it.name == "raw.$name" }
        assertEquals("서울에서 부산으로 가는 12시 열차", raw("interpret.input").single().fields["text"])
        val result = raw("interpret.result").single().fields
        assertEquals("null", result["departureAfter"])
        assertEquals("2026-11-06", result["travelDate"])
        assertEquals("11월 6일, 서울에서 부산까지 열차를 찾고 싶으신 거죠?", raw("display").first { it.fields["state"] == "ConfirmGoal" }.fields["text"])
        assertTrue((raw("display").last().fields["text"] as String).contains("시간은 코레일톡에서 고르기"))
        val finished = events.single { it.name == "interpret.finished" }.fields
        assertEquals(false, finished["departureAfterSet"])
        assertEquals(true, finished["travelDateSet"])
        assertEquals("ConfirmPlan", events.last { it.name == "state" }.fields["state"])
        session.stop()
    }

    @Test fun `원문 기록이 꺼져 있으면 raw 이벤트를 만들지 않는다`() = runTest {
        val events = mutableListOf<DiagnosticEvent>()
        val diagnostics = SessionDiagnostics({ events += it }, monotonicMillis = { testScheduler.currentTime })
        ready(diagnostics = diagnostics, request = "서울에서 부산")
        assertTrue(events.none { it.name.startsWith("raw.") })
        assertEquals(true, events.single { it.name == "interpret.finished" }.fields["departureAfterSet"])
    }

    @Test fun `자동 수행 중 다른 앱에 다녀오면 조작하지 않고 계속하기를 받은 뒤에만 이어간다`() = runTest {
        val screen = FakeScreen(observation("로딩"))
        val rules = HelpFlowRules { _, o ->
            when {
                o.hasText("도착역: 부산") -> RuleDecision.Finished("끝")
                o.hasText("로딩") -> RuleDecision.Unrecognized("화면 대기")
                else -> RuleDecision.Next(STEP)
            }
        }
        val session = ready(screen = screen, rules = rules, readTiming = timing.copy(targetWaitMillis = 60_000))
        session.chooseMode(HelpMode.AUTOMATE); runCurrent()
        // 도움 중(화면 안정화 대기) 다른 앱으로 이동한다.
        screen.gap.value = ScreenGap.OTHER_APP; screen.show(null)
        advanceTimeBy(30_000); runCurrent()
        assertEquals(HelpSessionState.WaitingForTarget(HelpMode.AUTOMATE), session.state.value)
        screen.gap.value = ScreenGap.NONE; screen.show(observation("부산")); runCurrent()
        assertEquals(HelpSessionState.Recovering(HelpMode.AUTOMATE, RecoveryReason.CONFIRM_RETURN), session.state.value)
        advanceTimeBy(5_000); runCurrent()
        assertTrue(screen.commands.isEmpty())
        screen.onPerform = { screen.show(observation("부산", "도착역: 부산")) }
        session.resumeRecovery(); settle()
        assertEquals(HelpSessionState.Completed("끝"), session.state.value)
        assertEquals(1, screen.commands.size)
    }

    @Test fun `자사 패널과 전환 공백은 이탈로 보지 않아 자동 수행이 그대로 이어지고 허용된 다른 앱은 진행 화면으로 쓰지 않는다`() = runTest {
        for (gap in listOf(ScreenGap.OWN_UI, ScreenGap.TRANSITION)) {
            val screen = FakeScreen(observation("부산"))
            screen.onPerform = { screen.show(observation("부산", "도착역: 부산")) }
            val session = ready(screen = screen, rules = normalRules())
            session.chooseMode(HelpMode.AUTOMATE); runCurrent()
            screen.gap.value = gap; screen.show(null); runCurrent()
            screen.gap.value = ScreenGap.NONE; screen.show(observation("부산")); settle()
            assertEquals(HelpSessionState.Completed("끝"), session.state.value)
        }
        val screen = FakeScreen(observation("부산"))
        val session = ready(screen = screen, rules = normalRules())
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        screen.show(observation("부산").copy(packageName = "other.allowed")); runCurrent()
        assertEquals(HelpSessionState.WaitingForTarget(HelpMode.GUIDE), session.state.value)
        screen.show(observation("부산")); runCurrent()
        assertTrue(session.state.value is HelpSessionState.Guiding)
        assertTrue(screen.commands.isEmpty())
        session.stop()
    }

    @Test fun `판정마다 화면이 바뀌는 노이즈는 단계 수를 쓰지 않고 별도 상한에서 복구 대기로 간다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        var calls = 0
        val rules = HelpFlowRules { _, _ -> calls++; screen.show(observation("부산", "광고$calls")); RuleDecision.Next(STEP) }
        val session = ready(screen = screen, rules = rules, readTiming = timing.copy(maxSteps = 1, maxStaleEvaluations = 20))
        session.chooseMode(HelpMode.AUTOMATE); runCurrent()
        assertEquals(HelpSessionState.Recovering(HelpMode.AUTOMATE, RecoveryReason.SCREEN_UNSTABLE), session.state.value)
        assertEquals(20, calls)
        assertTrue(screen.commands.isEmpty())
        session.stop()
    }

    @Test fun `도움 중 출발 날짜가 지나면 실패 대신 날짜를 다시 묻는다`() = runTest {
        var now = NOW
        val screen = FakeScreen(observation("조회"))
        val rules = HelpFlowRules { _, _ -> RuleDecision.Unrecognized("화면 대기") }
        val session = controller(ScriptedInterpreter { TripInterpretation(COMPLETE) }, screen, rules, clock = { now })
        session.begin(); session.submitText("요청"); runCurrent(); session.confirmGoal(true); session.confirmPlan(true)
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        now += 2 * 86_400_000L
        advanceTimeBy(600); runCurrent()
        assertEquals("travelDate", (session.state.value as HelpSessionState.Question).question.field)
    }

    @Test fun `규칙 진행은 수락한 판단과 실제 실행만 확정하고 버린 판단과 제안은 확정하지 않는다`() = runTest {
        for (mode in HelpMode.entries) {
            val screen = FakeScreen(observation("부산"))
            var commits = 0
            var executed = 0
            var calls = 0
            val rules = object : HelpFlowRules {
                override fun commit() { commits++ }
                override fun nextStep(conditions: TripConditions, observation: ScreenObservation): RuleDecision {
                    calls++
                    if (calls == 1) { screen.show(observation("부산", "광고")); return RuleDecision.Unrecognized("버릴 판단") }
                    return if (observation.hasText("도착역: 부산")) RuleDecision.Finished("끝")
                    else RuleDecision.Next(STEP.copy(onExecuted = { executed++ }))
                }
            }
            val session = ready(screen = screen, rules = rules)
            session.chooseMode(mode); runCurrent()
            // 첫 판단은 화면이 바뀌어 버렸고, 안내·실행 전의 제안은 확정하지 않는다.
            assertEquals(0, commits)
            assertEquals(0, executed)
            if (mode == HelpMode.GUIDE) {
                // 기대와 다른 화면 변화(사용자가 다른 곳을 누름)는 안내한 단계의 실행으로 확정하지 않는다.
                screen.show(observation("부산", "대전")); runCurrent()
                assertEquals(0, executed)
                screen.show(observation("부산", "도착역: 부산")); runCurrent()
            } else {
                screen.onPerform = { screen.show(observation("부산", "도착역: 부산")) }
                settle()
            }
            assertEquals(1, executed)
            assertEquals(HelpSessionState.Completed("끝"), session.state.value)
            assertEquals(1, commits)
        }
    }

    @Test fun `로그인 대기는 다른 앱 왕복 뒤에도 남은 시간만 기다리고 직접 재개 전에는 조작하지 않는다`() = runTest {
        val screen = FakeScreen(observation("로그인"))
        val rules = HelpFlowRules { _, o ->
            if (o.hasText("완료")) RuleDecision.Finished("예약 완료")
            else RuleDecision.UserAction("직접 로그인", "직접 처리", ExpectedChange("완료"))
        }
        val session = ready(screen = screen, rules = rules, readTiming = timing.copy(userActionWaitMillis = 900))
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        advanceTimeBy(400)
        screen.gap.value = ScreenGap.OTHER_APP; screen.show(null); runCurrent()
        advanceTimeBy(300)
        screen.gap.value = ScreenGap.NONE; screen.show(observation("로그인")); runCurrent()
        advanceTimeBy(201); runCurrent()
        assertEquals(HelpSessionState.Recovering(HelpMode.GUIDE, RecoveryReason.USER_WAIT_TIMEOUT), session.state.value)
        screen.show(observation("완료")); runCurrent()
        assertTrue(session.state.value is HelpSessionState.Recovering)
        session.resumeRecovery(); runCurrent()
        assertEquals(HelpSessionState.Completed("예약 완료"), session.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test fun `다른 직접 처리로 바뀌면 이전 대기 시간을 이어 쓰지 않는다`() = runTest {
        val screen = FakeScreen(observation("달력"))
        val rules = HelpFlowRules { _, o ->
            when {
                o.hasText("완료") -> RuleDecision.Finished("예약 완료")
                o.hasText("로그인") -> RuleDecision.UserAction("직접 로그인", "직접 처리", ExpectedChange("완료"))
                else -> RuleDecision.UserAction("날짜 고르기", "직접 처리", ExpectedChange("폼"))
            }
        }
        val session = ready(screen = screen, rules = rules, readTiming = timing.copy(userActionWaitMillis = 900))
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        advanceTimeBy(800)
        screen.gap.value = ScreenGap.OTHER_APP; screen.show(null); runCurrent()
        screen.gap.value = ScreenGap.NONE; screen.show(observation("로그인")); runCurrent()
        advanceTimeBy(300); runCurrent()
        assertEquals("직접 로그인", (session.state.value as HelpSessionState.WaitingForUser).title)
        advanceTimeBy(601); runCurrent()
        assertEquals(HelpSessionState.Recovering(HelpMode.GUIDE, RecoveryReason.USER_WAIT_TIMEOUT), session.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test fun `미분류 화면은 전환 안내 대신 화면 확인 실패 안내로 대기한다`() = runTest {
        val screen = FakeScreen(observation("팝업"))
        val session = ready(screen = screen, rules = HelpFlowRules { _, _ -> RuleDecision.Unrecognized("미분류", "SCREEN_UNKNOWN") })
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        advanceTimeBy(timing.transitionWaitMillis + 1); runCurrent()
        assertEquals(HelpSessionState.Recovering(HelpMode.GUIDE, RecoveryReason.SCREEN_UNKNOWN), session.state.value)
        assertTrue(screen.commands.isEmpty())
        session.stop()
    }

    @Test fun `조건 이탈은 실패로 끝내지 않고 다시 확인한 화면을 판단한다`() = runTest {
        val screen = FakeScreen(observation("다른 열차"))
        val rules = HelpFlowRules { _, o -> if (o.hasText("조회")) RuleDecision.Finished("재개")
            else RuleDecision.Recover(RecoveryReason.OFF_PATH, "TRAIN_MISMATCH") }
        val session = ready(screen = screen, rules = rules)
        session.chooseMode(HelpMode.AUTOMATE); runCurrent()
        assertEquals(HelpSessionState.Recovering(HelpMode.AUTOMATE, RecoveryReason.OFF_PATH), session.state.value)
        screen.show(observation("조회")); runCurrent()
        assertTrue(session.state.value is HelpSessionState.Recovering)
        session.resumeRecovery(); runCurrent()
        assertEquals(HelpSessionState.Completed("재개"), session.state.value)
        assertTrue(screen.commands.isEmpty())
    }

    @Test fun finalConfirmationGoesDirectlyToModeSelection() = runTest {
        val session = controller()
        session.begin(); session.submitText("synthetic"); runCurrent(); session.confirmGoal(true)
        session.confirmPlan(true)
        assertEquals(HelpSessionState.ChooseMode, session.state.value)
    }

    @Test fun expiredDateIsRecheckedAtModeSelection() = runTest {
        var now = NOW
        val session = controller(clock = { now })
        session.begin(); session.submitText("synthetic"); runCurrent(); session.confirmGoal(true)
        session.confirmPlan(true)
        now += 2 * 86_400_000L
        session.chooseMode(HelpMode.GUIDE)
        assertEquals("travelDate", (session.state.value as HelpSessionState.Question).question.field)
    }

    @Test fun explicitTargetIgnoresStaleOwnScreenUntilRequestedAppArrives() = runTest {
        val screen = FakeScreen(observation("old panel").copy(packageName = "own.app"))
        var evaluatedPackage: String? = null
        val session = ready(screen = screen, rules = HelpFlowRules { _, o ->
            evaluatedPackage = o.packageName
            RuleDecision.Finished("done")
        })
        session.chooseMode(HelpMode.GUIDE, requestedPackage = "requested.app"); runCurrent()
        assertNull(evaluatedPackage)
        screen.show(observation("new form").copy(packageName = "requested.app")); runCurrent()
        assertEquals("requested.app", evaluatedPackage)
        assertEquals(HelpSessionState.Completed("done"), session.state.value)
    }

    @Test fun `복구 뒤로 가기는 명시적으로 누를 때만 보내고 같은 화면에 재전송하지 않는다`() = runTest {
        val screen = FakeScreen(observation("팝업"))
        val session = ready(screen = screen, rules = HelpFlowRules { _, o ->
            if (o.hasText("홈")) RuleDecision.Finished("복귀") else RuleDecision.Recover(RecoveryReason.OFF_PATH, "TRAIN_MISMATCH") })
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        assertEquals(0, screen.backCount)
        session.goBackForRecovery(); runCurrent()
        assertEquals(1, screen.backCount)
        session.goBackForRecovery(); runCurrent()
        advanceTimeBy(timing.progressTimeoutMillis + 1); runCurrent()
        session.goBackForRecovery(); runCurrent()
        assertEquals(1, screen.backCount)
        session.resumeRecovery(); runCurrent()
        session.goBackForRecovery(); runCurrent()
        assertEquals(1, screen.backCount)
        screen.show(observation("홈")); session.resumeRecovery(); runCurrent()
        assertEquals(HelpSessionState.Completed("복귀"), session.state.value)
    }

    @Test fun `날짜 복구는 중간 결과에서 수정 폼으로 되돌아가지 않고 명시한 홈까지 한 단계씩 안내한다`() = runTest {
        val screen = FakeScreen(observation("수정 폼", "대전"))
        val session = ready(screen = screen, rules = HelpFlowRules { _, o ->
            if (o.hasText("홈")) RuleDecision.Finished("복귀")
            else RuleDecision.Recover(RecoveryReason.DATE_UNVERIFIED, "FORM_DATE_MISSING", ExpectedChange("홈"),
                { n -> TargetRef("대전").takeIf { n.findUnique(it) != null } }) })
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        screen.show(observation("다른 앱").copy(packageName = "other"))
        session.goBackForRecovery(); runCurrent()
        assertEquals(0, screen.backCount)
        screen.show(observation("수정 폼", "대전"))
        screen.onPerform = { screen.show(observation("중간 결과")) }
        screen.onBack = { screen.show(observation("홈")) }
        session.goBackForRecovery(); runCurrent()
        assertTrue(session.state.value is HelpSessionState.Recovering)
        assertEquals(0, screen.backCount)
        assertEquals(1, screen.commands.size)
        session.goBackForRecovery(); runCurrent()
        assertEquals(1, screen.backCount)
        assertEquals(HelpSessionState.Completed("복귀"), session.state.value)
        session.goBackForRecovery(); runCurrent()
        assertEquals(1, screen.backCount)
    }

    @Test fun `조작 결과 미확인과 로그인 대기 만료에서는 복구 뒤로 가기를 제공하지 않는다`() = runTest {
        for (reason in listOf(RecoveryReason.ACTION_UNCERTAIN, RecoveryReason.USER_WAIT_TIMEOUT, RecoveryReason.TARGET_AWAY)) {
            val screen = FakeScreen(observation("대기"))
            val session = ready(screen = screen, rules = HelpFlowRules { _, _ -> RuleDecision.Recover(reason, "WAIT") })
            session.chooseMode(HelpMode.AUTOMATE); runCurrent()
            assertFalse(recoveryCanGoBack(reason))
            session.goBackForRecovery(); runCurrent()
            assertEquals(0, screen.backCount)
            session.stop()
        }
    }

    @Test fun `복구 패널의 뒤로 가기는 우리 패널이 닫힌 뒤 대상 앱에서만 실행한다`() = runTest {
        val screen = FakeScreen(observation("팝업"))
        val session = ready(screen = screen, rules = HelpFlowRules { _, o ->
            if (o.hasText("홈")) RuleDecision.Finished("복귀") else RuleDecision.Recover(RecoveryReason.OFF_PATH, "TRAIN_MISMATCH") })
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        screen.gap.value = ScreenGap.OWN_UI; screen.show(null)
        session.goBackForRecovery(); runCurrent()
        assertEquals(0, screen.backCount)
        screen.onBack = { screen.show(observation("홈")) }
        screen.gap.value = ScreenGap.NONE; screen.show(observation("팝업")); runCurrent()
        assertEquals(1, screen.backCount)
        assertEquals(HelpSessionState.Completed("복귀"), session.state.value)
    }

    @Test fun recoveryBackKeepsDateDestinationAcrossTransitionGap() = runTest {
        val screen = FakeScreen(observation("edit", "대전"))
        val rules = HelpFlowRules { _, o ->
            if (o.hasText("home")) RuleDecision.Finished("done")
            else if (o.hasText("edit")) RuleDecision.Recover(RecoveryReason.DATE_UNVERIFIED, "FORM_DATE_MISSING",
                ExpectedChange("home"), { n -> TargetRef("대전").takeIf { n.findUnique(it) != null } })
            else RuleDecision.Unrecognized("unknown", "SCREEN_UNKNOWN")
        }
        val session = ready(screen = screen, rules = rules)
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        screen.onPerform = { screen.gap.value = ScreenGap.TRANSITION; screen.show(null) }
        session.goBackForRecovery(); runCurrent()
        assertEquals(1, screen.commands.size)
        advanceTimeBy(timing.progressTimeoutMillis - 20)
        screen.gap.value = ScreenGap.NONE; screen.show(observation("cancel-dialog", "대전")); runCurrent()
        advanceTimeBy(timing.transitionWaitMillis + 1); runCurrent()
        assertEquals(HelpSessionState.Recovering(HelpMode.GUIDE, RecoveryReason.DATE_UNVERIFIED), session.state.value)
        assertEquals(1, screen.commands.size)
        assertEquals(0, screen.backCount)

        // 다음 누름도 보존된 전용 닫기 대상을 사용한다. 새 화면마다 명시적 누름이 필요하다.
        session.goBackForRecovery(); runCurrent()
        assertEquals(2, screen.commands.size)
        assertEquals(0, screen.backCount)
        advanceTimeBy(10)
        screen.gap.value = ScreenGap.NONE; screen.show(observation("results")); runCurrent()
        assertEquals(HelpSessionState.Recovering(HelpMode.GUIDE, RecoveryReason.DATE_UNVERIFIED), session.state.value)
        screen.onBack = { screen.show(observation("home")) }
        session.goBackForRecovery(); runCurrent()
        assertEquals(1, screen.backCount)
        assertEquals(HelpSessionState.Completed("done"), session.state.value)
    }

    @Test fun recoveryBackWithOnlyTransitionGapTimesOutWithoutResending() = runTest {
        val screen = FakeScreen(observation("popup"))
        val session = ready(screen = screen, rules = HelpFlowRules { _, _ ->
            RuleDecision.Recover(RecoveryReason.DATE_UNVERIFIED, "FORM_DATE_MISSING", ExpectedChange("home")) })
        session.chooseMode(HelpMode.AUTOMATE); runCurrent()
        screen.onBack = { screen.gap.value = ScreenGap.TRANSITION; screen.show(null) }
        session.goBackForRecovery(); runCurrent()
        advanceTimeBy(timing.progressTimeoutMillis + 1); runCurrent()
        assertEquals(HelpSessionState.Recovering(HelpMode.AUTOMATE, RecoveryReason.ACTION_UNCERTAIN), session.state.value)
        assertEquals(1, screen.backCount)
        screen.gap.value = ScreenGap.NONE; screen.show(observation("popup"))
        session.goBackForRecovery(); runCurrent()
        assertEquals(1, screen.backCount)
        session.stop()
    }

    @Test fun stoppingRecoveryBackDuringTransitionGapCancelsContinuation() = runTest {
        val screen = FakeScreen(observation("popup"))
        val session = ready(screen = screen, rules = HelpFlowRules { _, _ ->
            RuleDecision.Recover(RecoveryReason.DATE_UNVERIFIED, "FORM_DATE_MISSING", ExpectedChange("home")) })
        session.chooseMode(HelpMode.GUIDE); runCurrent()
        screen.onBack = { screen.gap.value = ScreenGap.TRANSITION; screen.show(null) }
        session.goBackForRecovery(); runCurrent()
        session.stop()
        screen.gap.value = ScreenGap.NONE; screen.show(observation("home"))
        advanceTimeBy(timing.progressTimeoutMillis + 1); runCurrent()
        assertEquals(HelpSessionState.Stopped, session.state.value)
        assertEquals(1, screen.backCount)
    }

    private fun TestScope.controller(
        interpreter: TripInterpretationEngine = ScriptedInterpreter { TripInterpretation(COMPLETE) },
        screen: FakeScreen = FakeScreen(observation("부산")),
        rules: HelpFlowRules = HelpFlowRules { _, _ -> RuleDecision.Finished("끝") },
        speech: SpeechRecognitionEngine = ControlledSpeech(),
        clock: () -> Long = { NOW },
        readTiming: SessionTiming = timing,
        diagnostics: SessionDiagnostics = SessionDiagnostics(monotonicMillis = { testScheduler.currentTime }),
    ) = HelpSessionController(backgroundScope, speech, interpreter, rules, screen, readTiming, clock,
        monotonicMillis = { testScheduler.currentTime }, diagnostics = diagnostics)

    private fun TestScope.ready(
        interpreter: TripInterpretationEngine = ScriptedInterpreter { TripInterpretation(COMPLETE) },
        screen: FakeScreen = FakeScreen(observation("부산")),
        rules: HelpFlowRules = HelpFlowRules { _, _ -> RuleDecision.Finished("끝") },
        readTiming: SessionTiming = timing,
        diagnostics: SessionDiagnostics = SessionDiagnostics(monotonicMillis = { testScheduler.currentTime }),
        request: String = "요청",
    ): HelpSessionController {
        val session = controller(interpreter, screen, rules, readTiming = readTiming, diagnostics = diagnostics)
        session.begin(); session.submitText(request); runCurrent(); session.confirmGoal(true); session.confirmPlan(true)
        assertEquals(HelpSessionState.ChooseMode, session.state.value)
        return session
    }

    private fun TestScope.startCancellation(screen: FakeScreen, mode: HelpMode): HelpSessionController {
        val session = controller(ScriptedInterpreter { TripInterpretation(TripConditions(), task = TripTask.CANCEL_RESERVATION) },
            screen, KorailFlowRules())
        session.begin()
        session.submitText("결제 전 예약을 취소해 줘")
        runCurrent()
        assertEquals("결제 전 예약 취소를 도와드릴까요?", (session.state.value as HelpSessionState.ConfirmGoal).summary.summary)
        session.confirmGoal(true)
        assertEquals(HelpSessionState.ChooseMode, session.state.value)
        session.chooseMode(mode)
        runCurrent()
        return session
    }

    private fun TestScope.settle() { advanceTimeBy(10_000); runCurrent() }
    private fun normalRules() = HelpFlowRules { _, observation ->
        if (observation.hasText("도착역: 부산")) RuleDecision.Finished("끝") else RuleDecision.Next(STEP)
    }
    private class ScriptedInterpreter(val reply: suspend (TripInterpretationRequest) -> TripInterpretation) : TripInterpretationEngine {
        val requests = mutableListOf<TripInterpretationRequest>()
        override suspend fun interpret(request: TripInterpretationRequest): EngineResult<TripInterpretation> {
            requests += request
            return EngineResult.Success(reply(request))
        }
    }
    private class ControlledSpeech : SpeechRecognitionEngine {
        val events = MutableSharedFlow<SpeechEvent>()
        var finishCount = 0
        override fun start() = object : SpeechRecognition {
            override val events: Flow<SpeechEvent> = this@ControlledSpeech.events
            override fun finishSpeaking() { finishCount++ }
        }
    }
    private class FakeScreen(initial: ScreenObservation?) : ScreenGateway {
        override val connected = MutableStateFlow(true)
        override val gap = MutableStateFlow(ScreenGap.NONE)
        private val observed = MutableStateFlow(initial)
        override val observation: StateFlow<ScreenObservation?> = observed
        val commands = mutableListOf<TargetRef>()
        var ocrReads = 0
        var onReadOcr: suspend (ScreenObservation) -> ScreenObservation = { it }
        override suspend fun readOcr(base: ScreenObservation): ScreenObservation { ocrReads++; return onReadOcr(base) }
        var result = TapResult.SENT
        var onPerform: () -> Unit = {}
        var backCount = 0
        var onBack: () -> Unit = {}
        override fun goBack(observationVersion: Long): TapResult {
            if (observed.value?.version != observationVersion) return TapResult.SCREEN_CHANGED
            backCount++
            onBack()
            return TapResult.SENT
        }
        private var version = initial?.version ?: 0
        fun show(next: ScreenObservation?) { observed.value = next?.copy(version = ++version) }
        override fun tap(target: TargetRef, observationVersion: Long): TapResult {
            commands += target
            onPerform()
            return result
        }
    }
    companion object {
        private val NOW = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("Asia/Seoul")
        }.parse("2026-11-05 13:20:00")!!.time
        private val COMPLETE = TripConditions("서울", "부산", "2026-11-06", "09:30", PassengerCounts(adult = 1))
        private val STEP = HelpStep(TargetRef("부산"), "제목", "본문", ExpectedChange("도착역: 부산"))
        private fun observation(vararg labels: String) = ScreenObservation(1, "test", labels.mapIndexed { i, label ->
            ObservedNode(label, null, label == "부산" || label == "대전", true, ScreenBounds(i * 10, 0, i * 10 + 5, 5))
        })
        private const val RESERVATION_MENU = "예약 승차권 조회 ∙ 취소"
        private const val EMPTY_TICKETS = "이용할 수 있는 표가 없어요. 결제 전 예약은 전체메뉴 ‘예약 승차권 조회 ∙ 취소’에 있어요."
        private const val RESERVATION_TITLE = "예약 승차권 조회 · 취소"
        private fun korailObservation(vararg labels: String, clickable: Set<String> = emptySet()) =
            observation(*labels).let {
                it.copy(packageName = KorailFlowRules.PACKAGE, nodes = it.nodes.map { n -> n.copy(clickable = n.text in clickable) })
            }
        private fun reservationList(twoReservations: Boolean = false) = korailObservation(
            RESERVATION_TITLE, "결제 기한 15:00", "예약 취소",
            *(if (twoReservations) arrayOf("결제 기한 16:00", "예약 취소") else emptyArray()),
            clickable = setOf("예약 취소"),
        )
        private fun reservationConfirmation(cart: Boolean = false) = korailObservation(
            if (cart) "예약을 취소하시겠습니까?" else "예약된 승차권을 취소 하시겠습니까?",
            "아니오", "네", clickable = setOf("아니오", "네"),
        )
        private fun emptyReservationList() = korailObservation(RESERVATION_TITLE, "예약된 승차권이 없어요")
        /** 실기기 카드 구조: 카드 영역에 구간 설명, 그 안에 날짜 글자와 '예약 취소' 버튼(2026-11-30 SM-X520). */
        private fun ticketList(vararg departures: String) = ScreenObservation(1, KorailFlowRules.PACKAGE,
            listOf(
                ObservedNode(RESERVATION_TITLE, null, false, true, ScreenBounds(0, 300, 100, 310)),
                ObservedNode("결제 기한이 지난 예약 건은 목록에서 자동 삭제됩니다.", null, false, true, ScreenBounds(0, 320, 100, 330)),
            ) + departures.flatMapIndexed { i, time ->
                val top = i * 110
                listOf(
                    ObservedNode(null, "서울 $time 출발, 부산 16:54 도착", true, true, ScreenBounds(0, top, 1000, top + 100)),
                    ObservedNode("2026.11.06 (금)", null, true, true, ScreenBounds(10, top + 10, 100, top + 20)),
                    ObservedNode(null, "예약 취소", true, true, ScreenBounds(900, top + 10, 990, top + 40)),
                )
            },
        )
        /** 2026-11-30 SM-X520의 하단 탭 구성. 선택된 탭만 checked이고 나머지는 눌린다. */
        private fun tabBar(selected: String, vararg labels: String) =
            korailObservation(*labels, "홈", "이동 · 편의", "여행", "나의 티켓", "전체메뉴").let { o ->
                o.copy(nodes = o.nodes.map { n ->
                    val tab = n.text in setOf("홈", "이동 · 편의", "여행", "나의 티켓", "전체메뉴")
                    n.copy(clickable = tab && n.text != selected, checked = n.text == selected)
                })
            }
        private fun emptyTicketList() = observation("나의 티켓", "이용 가능한 티켓이 없어요").let {
            it.copy(packageName = KorailFlowRules.PACKAGE, nodes = it.nodes.map { node -> node.copy(checked = node.text == "나의 티켓") })
        }
    }
}
