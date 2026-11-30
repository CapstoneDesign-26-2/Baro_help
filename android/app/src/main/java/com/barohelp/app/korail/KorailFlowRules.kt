package com.barohelp.app.korail

import com.barohelp.app.accessibility.*
import com.barohelp.app.engine.*
import com.barohelp.app.session.*

/** 코레일톡이 화면에 표시하는 역명 중 실기기에서 확인한 동일 역 표기. */
internal fun stationMatches(wanted: String?, displayed: String): Boolean =
    displayed == wanted || (wanted == "울산" && displayed == "울산(통도사)")

/** 취소할 표의 출발 시각을 말했는지. '시간 상관없음'(00:00)과 형식이 다른 값은 시각으로 보지 않는다. */
private fun timeSpecified(t: TripConditions) = t.departureAfter?.matches(Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")) == true &&
    t.departureAfter != "00:00"

/** 관찰한 코레일톡 정상 화면만 처리한다. 좌표 상수와 AI 화면 판단은 사용하지 않는다. */
class KorailFlowRules(
    private val diagnostic: (String) -> Unit = {},
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : HelpFlowRules {
    /**
     * 화면 진행 맥락. 판단은 확정본의 사본([p])에서 하고, 세션이 수락([commit])하거나
     * 실행한 단계([HelpStep.onExecuted])만 [committed]에 반영한다. 버린 판단은 다음 판단에 남지 않는다.
     */
    private class Progress {
        var passengerCountsReady = false
        var queried = false
        var optionsReady = false
        var resultsContext: Pair<TripConditions, Int>? = null
        var train: KorailTrain? = null
        var pages = 0
        var partialLastNumber: String? = null
        /** 직전에 스크롤한 페이지의 열차 번호. 다음 페이지와 겹쳐야 사이 카드를 건너뛰지 않았다고 본다. */
        var lastPageNumbers: List<String> = emptyList()
        val chosenSeats = linkedMapOf<String, KorailSeat>()
        val scannedSeatViews = mutableSetOf<String>()
        val checkedCars = mutableSetOf<String>()
        var bookingRequested = false
        /** 예매 조작을 실제로 실행(전달·사용자 조작 관찰)했다. 제안만으로는 참이 되지 않는다. */
        var bookingPrepared = false
        var loginSeen = false
        var cancellationList: ReservationList? = null
        var cancellationConfirmationSeen = false
        /** 사용자에게 취소 대상을 고르게 한 목록에 보인 예약 카드(구간·시각 설명). 확인 창 뒤 일부만 사라졌는지 비교한다. */
        var cancellationCards: List<String> = emptyList()
        var pendingSeat: ExpectedChange? = null
        val scannedCarViews = mutableSetOf<String>()
        var carScrollForward = false
        var seatMapOpened = false
        /** 말하지 않은 날짜·시간을 달력에서 고르도록 이번 세션에서 요청했다. 그 전의 폼 표시는 사용자의 선택으로 보지 않는다. */
        var schedulePickAsked = false
        /** 고르기 위해 달력을 열기 직전 폼의 가는날 표시. 모르면 null이며 그때는 사용자 확인을 받는다. */
        var scheduleLabelBefore: String? = null
        /** 바뀌지 않은 표시로 찾을지 사용자에게 물었다. 다시 확인하면 그 표시를 선택으로 받는다. */
        var scheduleConfirmAsked = false
        /** 달력을 닫은 직후 바뀌지 않은 표시를 다시 읽은 횟수. 닫히는 중의 이전 표시를 결론으로 쓰지 않는다(F29). */
        var scheduleSettleReads = 0
        /** 이번 실행에서 닫은 안내 창(라벨 묶음 지문)과 닫은 횟수. 새 조회로 진행을 비워도 이어 센다. */
        val noticesDismissed = mutableMapOf<Int, Int>()

        fun copy(): Progress = Progress().also { n ->
            n.passengerCountsReady = passengerCountsReady; n.queried = queried; n.optionsReady = optionsReady
            n.resultsContext = resultsContext; n.train = train; n.pages = pages; n.partialLastNumber = partialLastNumber
            n.lastPageNumbers = lastPageNumbers
            n.chosenSeats.putAll(chosenSeats); n.scannedSeatViews.addAll(scannedSeatViews); n.checkedCars.addAll(checkedCars)
            n.bookingRequested = bookingRequested; n.bookingPrepared = bookingPrepared; n.loginSeen = loginSeen
            n.cancellationList = cancellationList; n.cancellationConfirmationSeen = cancellationConfirmationSeen
            n.cancellationCards = cancellationCards
            n.pendingSeat = pendingSeat; n.scannedCarViews.addAll(scannedCarViews); n.carScrollForward = carScrollForward
            n.seatMapOpened = seatMapOpened; n.schedulePickAsked = schedulePickAsked
            n.scheduleLabelBefore = scheduleLabelBefore; n.scheduleConfirmAsked = scheduleConfirmAsked
            n.scheduleSettleReads = scheduleSettleReads
            n.noticesDismissed.putAll(noticesDismissed)
        }
    }

    private var committed = Progress()
    private var p = Progress()

    override fun reset() {
        committed = Progress()
        p = Progress()
    }

    override fun commit() {
        committed = p.copy()
    }

    private fun recoveryBackTarget(observation: ScreenObservation): TargetRef? {
        if (observation.packageName != PACKAGE) return null
        if (labels(observation).any { it.startsWith("출발역 ") } && labels(observation).none { it.startsWith("가는날,") }) {
            return node(observation) { it.label() == "수정 취소" }?.let { TargetRef(it.label(), it.bounds, it.resourceId) }
        }
        val title = observation.hasText("수정 취소 확인")
        val notice = observation.hasText("조회 조건 수정을 취소하시겠습니까? 수정을 취소하면 수정 중이던 내용은 반영되지 않습니다.")
        val yes = observation.nodes.filter { it.label() == "네" }
        diagnostic("recoveryCancel title=$title notice=$notice yes=${yes.size} clickable=${yes.count { it.clickable }} enabled=${yes.count { it.enabled }}")
        if (!title || !notice) return null
        return node(observation) { it.label() == "네" }?.let { TargetRef(it.label(), it.bounds, it.resourceId) }
    }

    override fun needsOcr(observation: ScreenObservation): Boolean {
        draftFromCommitted()
        return results(observation) && p.optionsReady && p.queried &&
            !observation.hasText("좌석 선택") && !observation.hasText("선택된 옵션")
    }

    override fun screenKind(observation: ScreenObservation): String {
        draftFromCommitted()
        return classify(observation).code
    }

    /** 확정본의 사본에서 판단한다. 실행 단계에는 그 판단의 진행 변경을 확정하는 동작을 붙인다. */
    override fun nextStep(conditions: TripConditions, observation: ScreenObservation): RuleDecision {
        draftFromCommitted()
        val decision = offPathDecision(evaluate(conditions, observation))
        if (decision !is RuleDecision.Next) return decision
        val executed = p.copy()
        return decision.copy(step = decision.step.copy(onExecuted = { committed = executed.copy() }))
    }

    override fun nextStep(task: TripTask, ticket: TripConditions, observation: ScreenObservation): RuleDecision {
        if (observation.packageName != PACKAGE) return unsupported("코레일톡 화면을 열어 주세요.", "OTHER_APP")
        draftFromCommitted()
        val decision = when (task) {
            TripTask.CHECK_TICKETS -> checkTickets(observation)
            TripTask.CANCEL_RESERVATION -> cancelReservation(observation, ticket)
            // 결제한 표 반환의 진입점. 반환 화면을 관찰해 구현하기 전까지 세션이 이 갈래를 보내지 않으며, 와도 조작하지 않는다.
            TripTask.RETURN_TICKET -> unsupported("결제한 표 반환은 아직 지원하지 않아요.", "RETURN_PATH_UNVERIFIED")
            else -> unsupported("이 화면에서는 요청하신 도움을 제공할 수 없어요.", "TICKET_TASK_UNAVAILABLE")
        }
        // 예매 경로와 같이 실행한 단계(안내 창 닫기 횟수 등)만 진행으로 확정한다.
        if (decision !is RuleDecision.Next) return decision
        val executed = p.copy()
        return decision.copy(step = decision.step.copy(onExecuted = { committed = executed.copy() }))
    }

    /**
     * 승차권 작업에서 시작·이동 화면이 아닌 코레일톡 화면. 안내 창은 예매와 같은 기준으로 닫고,
     * 예매 진행 화면(조회 결과·좌석 등)은 기다리지 않고 바로 뒤로 가기 복구를 안내한다. 모르는 화면은 null이다.
     */
    private fun ticketTaskDetour(o: ScreenObservation): RuleDecision? = when (classify(o)) {
        Screen.NOTICE -> notice(o)
        Screen.CALENDAR, Screen.DEPARTURE, Screen.ARRIVAL, Screen.PASSENGERS, Screen.OPTIONS, Screen.FORM, Screen.SEATS,
        Screen.SELECTED_TRAIN, Screen.RESULTS, Screen.SEAT_TYPE, Screen.COMPANION_NOTICE, Screen.TRAIN_NOTICE ->
            RuleDecision.Recover(RecoveryReason.SCREEN_UNKNOWN, "TICKET_TASK_OFF_PATH", backTarget = ::recoveryBackTarget)
        else -> null
    }

    private fun checkTickets(observation: ScreenObservation): RuleDecision {
        if (isTicketLogin(observation)) {
            p.loginSeen = true
            return RuleDecision.UserAction(
                "코레일톡에 직접 로그인해 주세요",
                "로그인이 끝나면 승차권 화면을 다시 확인할게요.",
                ExpectedChange("로그인 화면 닫힘") { next ->
                    next.packageName == PACKAGE && next.nodes.isNotEmpty() && !isTicketLogin(next)
                },
            )
        }
        if (isEmptyTicketList(observation)) return RuleDecision.Finished(EMPTY_TICKETS)
        if (!hasTicketEntry(observation) || tabSelected(observation, "나의 티켓")) {
            if (reservationList(observation) != null) {
                return RuleDecision.Recover(RecoveryReason.SCREEN_UNKNOWN, "TICKET_TASK_OFF_PATH")
            }
            return ticketTaskDetour(observation) ?: missing("이용 가능한 승차권 화면을 확인하지 못했어요.", "SCREEN_UNKNOWN")
        }
        if (p.loginSeen) {
            return unsupported("로그인 화면이 닫혔어요. 내 티켓을 확인하려면 도움을 다시 시작해 주세요.", "TICKET_LOGIN_RETURNED_TO_ENTRY")
        }
        val entry = observation.findUnique(TargetRef("나의 티켓"))?.takeIf { it.clickable }
            ?: return missing("‘나의 티켓’ 버튼을 확인할 수 없어요.", "TICKET_ENTRY_MISSING")
        return step(entry, "나의 티켓 열기", { isTicketLogin(it) || isEmptyTicketList(it) }, acceptNotice = false)
    }

    private fun cancelReservation(o: ScreenObservation, ticket: TripConditions): RuleDecision {
        val list = reservationList(o)
        val handedOffList = p.cancellationList
        if (hasReservationCancelPrompt(o)) {
            val promptList = ReservationList.entries.singleOrNull { o.hasText(it.confirmPrompt) }
                ?: return missing("예약 취소 확인 창을 구분할 수 없어요.", "RESERVATION_CONFIRM_MISSING")
            val no = o.findUnique(TargetRef("아니오"))?.takeIf { it.clickable }
            val yes = o.findUnique(TargetRef("네"))?.takeIf { it.clickable }
            if (no == null || yes == null) {
                return missing("예약 취소 확인 버튼을 확인할 수 없어요.", "RESERVATION_CONFIRM_MISSING")
            }
            val choices = actionBounds(listOf(no, yes))
            if (handedOffList != promptList) {
                p.cancellationList = null
                p.cancellationConfirmationSeen = false
                return RuleDecision.UserAction("예약 목록으로 돌아가 주세요",
                    "‘아니오’를 누르면 목록에서 취소할 예약을 다시 확인할 수 있어요.",
                    ExpectedChange("예약 목록") { it.version != o.version && reservationList(it) == promptList },
                    avoidBounds = choices)
            }
            p.cancellationConfirmationSeen = true
            return RuleDecision.UserAction("취소할 예약이 맞으면 ‘네’를 눌러 주세요",
                "예약이 맞는지 먼저 확인해 주세요. 목록이 바뀌면 취소 결과를 확인할게요.",
                ExpectedChange("취소 후 예약 목록") { it.version != o.version && reservationList(it) == promptList },
                avoidBounds = choices)
        }
        if (p.cancellationConfirmationSeen) {
            if (list == null || list != handedOffList) {
                return missing("예약 취소 결과를 확인하지 못했어요. 코레일톡에서 예약 목록을 확인해 주세요.", "RESERVATION_CANCEL_RESULT_PENDING")
            }
            if (list.isEmpty(o)) return RuleDecision.Finished("예약을 취소했어요.")
            // 확인 창 전에 보인 카드 중 일부만 사라지고 새 카드가 없으면 사용자가 고른 예약이 취소된 것이다(2026-11-30 SM-X520: 2건 중 1건 '네').
            // 카드가 그대로거나 다른 카드가 보이면(스크롤 등) 누른 응답을 알 수 없으므로 완료로 보지 않는다.
            if (removedOnly(p.cancellationCards, reservationCards(o))) {
                return RuleDecision.Finished("예약을 취소했어요. 다른 예약은 그대로 있어요.")
            }
            // 실제로 누른 응답은 알 수 없다. 다음 취소 결과에는 새 확인 창이 필요하다.
            p.cancellationConfirmationSeen = false
            return reservationSelection(o, list, afterConfirmation = true)
        }
        if (list != null) {
            if (list.isEmpty(o)) {
                if (list == handedOffList) {
                    return missing("취소 확인 화면을 보지 못했어요. 코레일톡에서 예약 목록을 확인해 주세요.", "RESERVATION_CONFIRM_NOT_OBSERVED")
                }
                if (list == ReservationList.RESERVATIONS) return RuleDecision.Finished("취소할 결제 전 예약이 없어요.")
                p.cancellationList = null
                return RuleDecision.UserAction("장바구니가 비었어요. 예약 목록을 확인해 주세요",
                    "‘전체메뉴’의 ‘예약 승차권 조회 ∙ 취소’에서 다른 결제 전 예약을 확인할 수 있어요.",
                    ExpectedChange("전체 예약 목록 경로") { next ->
                        next.version != o.version &&
                            (hasReservationMenuEntry(next) || isReservationMenu(next) || reservationList(next) == ReservationList.RESERVATIONS)
                    })
            }
            p.cancellationList = list
            return reservationSelection(o, list, ticket = ticket)
        }
        // 창 전환 중 읽기가 비어도 이전 목록을 잊지 않는다. 확인된 다른 경로에서만 연결을 끊는다.
        if (isTicketLogin(o)) {
            p.cancellationList = null
            p.loginSeen = true
            return RuleDecision.UserAction("코레일톡에 직접 로그인해 주세요",
                "로그인이 끝나면 예약 목록을 다시 확인할게요.",
                ExpectedChange("로그인 화면 닫힘") { next ->
                    next.packageName == PACKAGE && next.nodes.isNotEmpty() && !isTicketLogin(next)
                })
        }
        if (reservationComplete(o)) {
            p.cancellationList = null
            return RuleDecision.UserAction("장바구니에서 방금 예약한 승차권을 열어 주세요",
                "‘장바구니 담기’를 누른 뒤 ‘장바구니 확인’을 눌러 주세요.",
                ExpectedChange("장바구니 또는 예약 목록") { next ->
                    next.packageName == PACKAGE && next.version != o.version &&
                        (reservationList(next) != null || isReservationMenu(next) || hasReservationMenuEntry(next))
                })
        }
        val entryLabel = when {
            isReservationMenu(o) -> RESERVATION_MENU
            hasReservationMenuEntry(o) -> "전체메뉴"
            else -> return ticketTaskDetour(o)
                ?: missing("결제 전 예약 목록을 찾지 못했어요. 코레일톡 홈이나 예약 목록을 열어 주세요.", "SCREEN_UNKNOWN")
        }
        p.cancellationList = null
        if (p.loginSeen) {
            return unsupported("로그인 화면이 닫혔어요. 예약 취소 도움을 다시 시작해 주세요.", "RESERVATION_LOGIN_RETURNED_TO_ENTRY")
        }
        val entry = o.findUnique(TargetRef(entryLabel))?.takeIf { it.clickable }
            ?: return missing("‘${entryLabel}’ 버튼을 확인할 수 없어요.", "RESERVATION_ENTRY_MISSING")
        return if (entryLabel == RESERVATION_MENU) {
            step(entry, "결제 전 예약 목록 열기", { isTicketLogin(it) || reservationList(it) == ReservationList.RESERVATIONS },
                acceptNotice = false)
        } else {
            step(entry, "전체메뉴 열기", ::isReservationMenu, acceptNotice = false)
        }
    }

    private fun reservationSelection(
        o: ScreenObservation, list: ReservationList, afterConfirmation: Boolean = false, ticket: TripConditions = TripConditions(),
    ): RuleDecision {
        // 사용자가 표를 특정했으면 카드의 날짜·구간·시각과 대조한다. 카드를 읽지 못하면(예: 장바구니 표기 미관찰) 기존처럼 고르게 한다.
        val parsed = if (afterConfirmation || !specifiesTicket(ticket)) emptyList() else ticketCards(o, list)
        val matches = parsed.filter { it.matches(ticket) }
        val match = matches.singleOrNull()
        val title = when {
            afterConfirmation -> "목록에 예약이 남아 있어요"
            match != null -> "말씀하신 표를 찾았어요"
            parsed.isNotEmpty() && matches.isEmpty() -> "말씀하신 표가 목록에 없어요"
            else -> "취소할 예약을 확인해 주세요"
        }
        val body = when {
            afterConfirmation -> "취소할 예약이 남아 있다면 해당 예약의 ‘${list.cancelButton}’를 눌러 주세요. 마치려면 ‘그만하기’를 눌러 주세요."
            match != null -> "${match.spoken()} 표예요. 맞으면 ‘${list.cancelButton}’를 눌러 주세요."
            parsed.isNotEmpty() && matches.isEmpty() -> "목록에서 취소할 표를 골라 ‘${list.cancelButton}’를 눌러 주세요."
            else -> "날짜, 구간, 좌석을 확인한 뒤 해당 예약의 ‘${list.cancelButton}’를 눌러 주세요."
        }
        val cards = reservationCards(o)
        p.cancellationCards = cards
        return RuleDecision.UserAction(title, body, ExpectedChange("예약 취소 확인") { next ->
            if (next.packageName != PACKAGE || next.version == o.version) return@ExpectedChange false
            val nextList = reservationList(next)
            // 같은 목록에서 보이는 카드가 바뀌면(스크롤) 다시 판단해 비교 기준과 카드 배치를 새 화면으로 바꾼다.
            hasReservationCancelPrompt(next) || (nextList != null && (nextList != list || nextList.isEmpty(next) ||
                reservationCards(next) != cards)) ||
                isTicketLogin(next) || reservationComplete(next) || isReservationMenu(next) || hasReservationMenuEntry(next)
        }, avoidBounds = match?.bounds ?: actionBounds(cancelButtons(o, list)), highlight = match != null)
    }

    /** 결제 전 예약 카드 한 장. 실기기 표기: '2026.12.01 (화)', '서울 11:58 출발, 부산 14:42 도착'과 카드 안의 취소 버튼. */
    private class TicketCard(
        val bounds: ScreenBounds, val date: String?, val departure: String, val departureTime: String, val arrival: String,
    ) {
        fun matches(t: TripConditions): Boolean =
            (t.travelDate == null || date == t.travelDate) &&
                (t.departureStation.isNullOrBlank() || stationMatches(t.departureStation.trim(), departure)) &&
                (t.arrivalStation.isNullOrBlank() || stationMatches(t.arrivalStation.trim(), arrival)) &&
                (!timeSpecified(t) || departureTime.substringBefore(':').toInt() == t.departureAfter!!.take(2).toInt())

        fun spoken(): String {
            val day = date?.split('-')?.let { "${it[1].toInt()}월 ${it[2].toInt()}일 " }.orEmpty()
            return "$day$departure $departureTime 출발"
        }
    }

    private fun specifiesTicket(t: TripConditions) = t.travelDate != null || !t.departureStation.isNullOrBlank() ||
        !t.arrivalStation.isNullOrBlank() || timeSpecified(t)

    /** 구간 설명이 있는 카드마다 그 안의 날짜와 취소 버튼을 묶는다. 취소 버튼이 하나로 정해지지 않는 카드는 뺀다. */
    private fun ticketCards(o: ScreenObservation, list: ReservationList): List<TicketCard> {
        val buttons = cancelButtons(o, list)
        return o.nodes.mapNotNull { n ->
            val route = listOfNotNull(n.text, n.description).firstNotNullOfOrNull { RESERVATION_ROUTE.matchEntire(it) }
                ?: return@mapNotNull null
            val area = n.bounds
            val button = buttons.filter { area.contains(it.bounds) }.distinctBy { it.bounds }.singleOrNull() ?: return@mapNotNull null
            val date = o.nodes.filter { area.contains(it.bounds) }.flatMap { listOfNotNull(it.text, it.description) }
                .firstNotNullOfOrNull { CARD_DATE.find(it) }?.let { "${it.groupValues[1]}-${it.groupValues[2]}-${it.groupValues[3]}" }
            val (from, time, to) = route.destructured
            TicketCard(button.bounds, date, from, time, to)
        }.distinctBy { it.bounds }
    }

    private fun ScreenBounds.contains(other: ScreenBounds) =
        other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom

    /** 예약 카드의 구간·시각 설명. 실기기 예: '서울 10:12 출발, 부산 13:35 도착'. 같은 표기가 여럿이면 모두 센다. */
    private fun reservationCards(o: ScreenObservation): List<String> =
        o.nodes.mapNotNull { n -> listOfNotNull(n.text, n.description).firstOrNull { RESERVATION_CARD.matches(it) } }.sorted()

    /** [after]가 [before]에서 카드 일부만 빠진 결과인지. 새 카드가 하나라도 있으면 아니다. */
    private fun removedOnly(before: List<String>, after: List<String>): Boolean {
        if (before.isEmpty() || after.size >= before.size) return false
        val remaining = before.toMutableList()
        return after.all { remaining.remove(it) }
    }

    private enum class ReservationList(
        val title: String, val cancelButton: String, val emptyText: String, val confirmPrompt: String,
    ) {
        RESERVATIONS("예약 승차권 조회 · 취소", "예약 취소", "예약된 승차권이 없어요", "예약된 승차권을 취소 하시겠습니까?"),
        CART("장바구니", "예약취소", "장바구니에 담은 티켓이 없어요", "예약을 취소하시겠습니까?");

        fun isEmpty(o: ScreenObservation) = o.hasText(emptyText) && !o.hasText(cancelButton)
    }

    private fun hasReservationCancelPrompt(o: ScreenObservation) = ReservationList.entries.any { o.hasText(it.confirmPrompt) }

    private fun cancelButtons(o: ScreenObservation, list: ReservationList): List<ObservedNode> =
        o.nodes.filter { it.enabled && it.clickable && TargetRef(list.cancelButton).matches(it) }

    private fun actionBounds(nodes: List<ObservedNode>): ScreenBounds? = if (nodes.isEmpty()) null else ScreenBounds(
        nodes.minOf { it.bounds.left }, nodes.minOf { it.bounds.top },
        nodes.maxOf { it.bounds.right }, nodes.maxOf { it.bounds.bottom },
    )

    private fun reservationList(o: ScreenObservation): ReservationList? {
        if (o.packageName != PACKAGE || hasReservationCancelPrompt(o) || isTicketLogin(o) || reservationComplete(o)) return null
        return ReservationList.entries.singleOrNull { list ->
            o.hasText(list.title) && (list.isEmpty(o) || (!o.hasText(list.emptyText) &&
                labels(o).any { it.startsWith("결제 기한") } && cancelButtons(o, list).isNotEmpty()))
        }
    }

    private fun hasReservationMenuEntry(o: ScreenObservation) = isTicketHome(o) || hasTabBar(o)

    private fun hasTicketEntry(o: ScreenObservation): Boolean = isTicketHome(o) || isTicketMenu(o) || hasTabBar(o)

    /**
     * 코레일톡 하단 탭. 2026-11-30 SM-X520에서 홈·이동 · 편의·여행·나의 티켓·전체메뉴 탭 모두 같은 다섯 항목이 보였고
     * 선택된 탭만 checked였다. 이동에 쓰는 세 항목과 선택된 탭이 보이면 어느 탭에서 요청해도 '전체메뉴'·'나의 티켓'으로 간다.
     */
    private fun hasTabBar(o: ScreenObservation) = o.packageName == PACKAGE &&
        listOf("홈", "나의 티켓", "전체메뉴").all { label -> o.nodes.any { (it.clickable || it.checked) && TargetRef(label).matches(it) } } &&
        o.nodes.any { node -> node.checked && TAB_BAR.any { TargetRef(it).matches(node) } }

    private fun tabSelected(o: ScreenObservation, label: String) =
        hasTabBar(o) && o.nodes.any { it.checked && TargetRef(label).matches(it) }

    private fun isTicketHome(o: ScreenObservation) =
        o.packageName == PACKAGE && o.hasText("어디로 떠나볼까요?") && o.hasText("열차 조회")

    private fun isTicketMenu(o: ScreenObservation) =
        o.packageName == PACKAGE && o.hasText("전체 서비스") && o.hasText("기차 예매")

    private fun isReservationMenu(o: ScreenObservation) = isTicketMenu(o) && o.hasText(RESERVATION_MENU)

    private fun isTicketLogin(o: ScreenObservation): Boolean =
        o.packageName == PACKAGE && o.hasText("로그인") && o.hasText("비밀번호")

    private fun isEmptyTicketList(o: ScreenObservation): Boolean =
        o.packageName == PACKAGE && o.hasText("이용 가능한 티켓이 없어요") &&
            o.nodes.any { it.checked && TargetRef("나의 티켓").matches(it) }

    /** 이전 판단이 확정되지 않았으면 버린다. */
    private fun draftFromCommitted() {
        p = committed.copy()
    }

    /** 조건 불일치와 미분류 화면의 판단 진입점. 화면을 추측해 조작하지 않으며 이후 판단 방식 교체도 여기서 다룬다. */
    private fun offPathDecision(decision: RuleDecision): RuleDecision {
        if (p.bookingPrepared || p.bookingRequested) return decision
        return if (decision is RuleDecision.Unsupported && decision.code in setOf(
                "TRAIN_CONTEXT_MISSING", "TRAIN_MISMATCH", "TRAIN_DEPARTED", "SEATMAP_UNVERIFIED",
                "PASSENGER_MISMATCH", "SEAT_MISMATCH", "SORT_UNVERIFIED", "LOGIN_BEFORE_BOOKING",
            )) RuleDecision.Recover(RecoveryReason.OFF_PATH, decision.code)
        else decision
    }

    private fun evaluate(conditions: TripConditions, observation: ScreenObservation): RuleDecision {
        val o = observation
        val c = conditions
        if (p.resultsContext?.first != c) p.resultsContext = null
        val screen = classify(o)
        if (screen == Screen.OTHER_APP) return unsupported("코레일톡 화면을 열어 주세요.", "OTHER_APP")
        if ((p.bookingPrepared || p.bookingRequested) && screen !in setOf(
                Screen.RESERVATION_COMPLETE, Screen.LOGIN, Screen.COMPANION_NOTICE, Screen.TRAIN_NOTICE,
            )) return unsupported("예매 결과를 확인하지 못해 다시 누르지 않고 멈췄어요. 코레일톡에서 예약 내역을 직접 확인해 주세요.", "BOOKING_RESULT_UNKNOWN")
        if (TripConditionPolicy.question(TripInterpretation(c), nowMillis()) != null) return unsupported("요청 조건을 다시 확인해 주세요.", "CONDITIONS_INVALID")
        if (p.bookingPrepared && (screen == Screen.RESERVATION_COMPLETE || screen == Screen.LOGIN)) p.bookingRequested = true
        when (screen) {
            Screen.RESERVATION_COMPLETE -> return if (p.bookingRequested) RuleDecision.Finished("승차권 예약 완료 안내를 확인했어요. 결제는 진행하지 않았어요.")
                else unsupported("이번 도움에서 확인한 예약 흐름이 아니어서 완료로 처리하지 않았어요.", "COMPLETE_NOT_THIS_SESSION")
            Screen.LOGIN -> {
                if (!p.bookingRequested) return unsupported("로그인은 직접 처리한 뒤 조회 화면에서 시작해 주세요.", "LOGIN_BEFORE_BOOKING")
                p.loginSeen = true
                return RuleDecision.UserAction("코레일톡에 직접 로그인해 주세요", "로그인이 끝나면 예약 완료 안내를 확인할게요. B 버튼에서 도움을 멈출 수 있어요.",
                    ExpectedChange("로그인 이후 화면") { n -> reservationComplete(n) || (!n.hasText("비밀번호") && KorailSeats.count(n) != null) })
            }
            Screen.COMPANION_NOTICE -> return click(o, "확인", "동반석 이용 안내 확인", { n -> p.pendingSeat?.isMetBy(n) == true })
            Screen.TRAIN_NOTICE -> return click(o, "확인", "열차 이용 안내 확인", { n -> KorailSeats.count(n) != null || n.hasText("바로 예매") })
            Screen.NOTICE -> return notice(o)
            else -> Unit
        }
        diagnostic("nodes=${o.nodes.size} labels=${labels(o).count { it.isNotBlank() }} form=${labels(o).any { it.startsWith("좌석,") }} calendar=${o.hasText("가는날 선택")} results=${results(o)}")
        return when (screen) {
            Screen.CALENDAR -> date(c, o)
            Screen.DEPARTURE -> station(c.departureStation!!, "출발역", o)
            Screen.ARRIVAL -> station(c.arrivalStation!!, "도착역", o)
            Screen.PASSENGERS -> passengers(c.passengers!!, o)
            Screen.OPTIONS -> options(c, o)
            Screen.FORM -> form(c, o)
            Screen.SEATS -> seats(c, o)
            Screen.SELECTED_TRAIN -> selectedTrain(c, o)
            Screen.RESULTS -> results(c, o)
            Screen.SEAT_TYPE -> seatType(o)
            else -> RuleDecision.Unrecognized("현재 코레일톡 화면을 확인하지 못했어요.", "SCREEN_UNKNOWN")
        }
    }

    /** 화면 분류만 한다. 진행 상태를 바꾸지 않으며 nextStep과 진단이 같은 우선순위를 쓴다. */
    private fun classify(o: ScreenObservation): Screen = when {
        o.packageName != PACKAGE -> Screen.OTHER_APP
        hasReservationCancelPrompt(o) -> Screen.RESERVATION_CANCEL_CONFIRMATION
        reservationComplete(o) -> Screen.RESERVATION_COMPLETE
        o.hasText("로그인") && o.hasText("비밀번호") -> Screen.LOGIN
        labels(o).any { it.contains("4인 동반석") || it.contains("4인동반석") } -> Screen.COMPANION_NOTICE
        trainNotice(o) -> Screen.TRAIN_NOTICE
        o.hasText("가는날 선택") -> Screen.CALENDAR
        o.hasText("출발역 선택") -> Screen.DEPARTURE
        o.hasText("도착역 선택") -> Screen.ARRIVAL
        o.hasText("인원 선택") -> Screen.PASSENGERS
        o.hasText("선택된 옵션") -> Screen.OPTIONS
        labels(o).any { it.startsWith("좌석,") } && labels(o).any { it.startsWith("출발역 ") } -> Screen.FORM
        KorailSeats.count(o) != null -> Screen.SEATS
        o.hasText("좌석 선택") && labels(o).any { Regex("KTX|무궁화|ITX|새마을").containsMatchIn(it) } -> Screen.SELECTED_TRAIN
        results(o) -> Screen.RESULTS
        labels(o).any { Regex("(?:창측|내측)\\s*(?:순방향|역방향)\\s*\\d+").containsMatchIn(it) } -> Screen.SEATS
        o.hasText("좌석 유형 선택") || o.hasText("좌석 선택") -> Screen.SEAT_TYPE
        // 알려진 화면이 모두 아닐 때만 본다. 동반석·서대구 정차 안내는 위에서 따로 처리한다.
        noticeButton(o) != null -> Screen.NOTICE
        else -> Screen.UNKNOWN
    }

    private enum class Screen(val code: String) {
        OTHER_APP("other_app"), RESERVATION_COMPLETE("reservation_complete"), LOGIN("login"),
        RESERVATION_CANCEL_CONFIRMATION("reservation_cancel_confirmation"),
        COMPANION_NOTICE("notice_companion"), TRAIN_NOTICE("notice_train"), CALENDAR("calendar"),
        DEPARTURE("station_departure"), ARRIVAL("station_arrival"), PASSENGERS("passengers"),
        OPTIONS("options"), FORM("form"), SEATS("seats"), SELECTED_TRAIN("selected_train"),
        RESULTS("results"), SEAT_TYPE("seat_type"), NOTICE("notice_popup"), UNKNOWN("unknown"),
    }

    private fun form(c: TripConditions, o: ScreenObservation): RuleDecision {
        for ((prefix, wanted) in listOf("출발역" to c.departureStation, "도착역" to c.arrivalStation)) {
            val actual = node(o) { it.label().startsWith("$prefix ") && it.label().endsWith(" 선택됨") }
                ?: return missing("$prefix 버튼을 확인할 수 없어요.", "TARGET_MISSING")
            val selectedName = actual.label().removePrefix("$prefix ").removeSuffix(" 선택됨")
            if (!stationMatches(wanted, selectedName)) return step(actual, "$prefix 선택", { n -> n.hasText("$prefix 선택") })
        }
        val date = node(o) { it.label().startsWith("가는날,") }
            ?: return RuleDecision.Recover(RecoveryReason.DATE_UNVERIFIED, "FORM_DATE_MISSING",
                ExpectedChange("날짜가 보이는 조회 화면") { n -> labels(n).any { it.startsWith("가는날,") } &&
                    labels(n).any { it.startsWith("출발역 ") } },
                ::recoveryBackTarget)
        if (TripConditionPolicy.picksScheduleOnScreen(c)) return scheduleOnForm(date)
        if (!dateMatches(date.label(), c)) return step(date, "출발 날짜와 시간 설정", { it.hasText("가는날 선택") })
        val people = node(o) { it.label().startsWith("인원,") } ?: return missing("승객 버튼을 확인할 수 없어요.", "TARGET_MISSING")
        if (!passengersShown(people.label(), desiredCounts(c.passengers!!), verified = p.passengerCountsReady)) {
            p.passengerCountsReady = false
            return step(people, "승객 구성 설정", { it.hasText("인원 선택") })
        }
        val seat = node(o) { it.label().startsWith("좌석,") } ?: return missing("좌석 유형을 확인할 수 없어요.", "TARGET_MISSING")
        if (!seat.label().contains("일반 좌석")) return step(seat, "일반 좌석 설정", { it.hasText("일반 좌석") && !labels(it).any { s -> s.startsWith("출발역 ") } })
        val search = node(o) { it.label() == "열차 조회" } ?: return missing("열차 조회 버튼을 확인할 수 없어요.", "TARGET_MISSING")
        // 예매 전 새 조회는 이전 열차·좌석 탐색 맥락을 재사용하지 않는다.
        p = Progress().also { it.queried = true; it.noticesDismissed.putAll(p.noticesDismissed) }
        return step(search, "확인한 조건으로 열차 조회", ::results)
    }

    private fun station(wanted: String, prefix: String, o: ScreenObservation): RuleDecision {
        fun stationItem(n: ObservedNode) = !n.editable && stationMatches(wanted, n.label().trim().removeSuffix(" 가까운 역"))
        val found = node(o, ::stationItem)
        if (found != null) return step(found, "$wanted 역 선택", { n -> labels(n).any { label ->
            label.startsWith("$prefix ") && label.endsWith(" 선택됨") &&
                stationMatches(wanted, label.removePrefix("$prefix ").removeSuffix(" 선택됨"))
        } })
        val input = o.nodes.filter { it.editable && it.enabled }.distinctBy { it.bounds }.singleOrNull()
            ?: return missing("역 검색 입력란을 확인할 수 없어요.", "TARGET_MISSING")
        return step(input, "$wanted 역 검색", { n -> node(n, ::stationItem) != null }, ScreenAction.SetText(wanted))
    }

    /**
     * 달력이 닫히거나 열리는 중에는 일부 항목만 보일 수 있다(F29, 2026-11-09 실기기).
     * 필요한 항목이 안 보이면 지원 불가로 끝내지 않고 다시 읽는다. 성공 경로의 판단은 바꾸지 않는다.
     */
    private fun date(c: TripConditions, o: ScreenObservation): RuleDecision {
        fun partial(d: RuleDecision) = if (d is RuleDecision.Unsupported) RuleDecision.Unrecognized(d.reason, d.code) else d
        if (c.travelDate == null) return pickSchedule(
            if (c.departureAfter == null) "원하는 날짜와 시간을 골라 주세요" else "원하는 날짜를 골라 주세요",
            if (c.departureAfter == null) "달력에서 날짜와 시간을 누른 뒤 ‘선택 완료’를 눌러 주세요." else "달력에서 날짜를 누른 뒤 ‘선택 완료’를 눌러 주세요.",
        )
        val parts = c.travelDate.split('-').map(String::toInt)
        val month = labels(o).mapNotNull { Regex("^(\\d{4})년 (\\d{1,2})월$").matchEntire(it) }.firstOrNull()
            ?: return RuleDecision.Unrecognized("달력의 연월을 확인할 수 없어요.", "CALENDAR_MONTH_UNKNOWN")
        val showing = month.groupValues[1].toInt() * 12 + month.groupValues[2].toInt()
        val wanted = parts[0] * 12 + parts[1]
        if (showing != wanted) return partial(click(o, if (showing < wanted) "다음달" else "이전달", "출발 월 선택", { n -> labels(n).any { it != month.value && Regex("^\\d{4}년 \\d{1,2}월$").matches(it) } }))
        val day = node(o) { it.label().startsWith("${parts[1]}월 ${parts[2]}일 (") }
            ?: return RuleDecision.Unrecognized("선택할 수 있는 출발 날짜가 없어요.", "DATE_UNAVAILABLE")
        if (!day.checked) return step(day, "출발 날짜 선택", { n -> node(n) { it.label() == day.label() }?.checked == true })
        if (c.departureAfter == null) return pickSchedule("원하는 시간을 골라 주세요",
            "${parts[1]}월 ${parts[2]}일은 맞춰 두었어요. 시간을 누른 뒤 ‘선택 완료’를 눌러 주세요.")
        val hour = TripConditionPolicy.queryTime(c, nowMillis())!!.queryHour
        val time = node(o) { it.label() == "${hour}시" }
        if (time == null) return partial(scroll(o, "시간 목록에서 ${hour}시 찾기", hour >= 12, horizontal = true))
        fun selected(n: ScreenObservation): Boolean = node(n) { it.label() == "${hour}시" }?.checked == true &&
            labels(n).filter { Regex("^\\d{2}:\\d{2}$").matches(it) }.all { it == "%02d:00".format(hour) }
        if (!selected(o)) return step(time, "${hour}시 이후로 조회", ::selected)
        return partial(click(o, "선택 완료", "날짜와 시간 적용", { n -> !n.hasText("가는날 선택") && labels(n).any { dateMatches(it, c) } }))
    }

    private fun passengers(counts: PassengerCounts, o: ScreenObservation): RuleDecision {
        val wanted = desiredCounts(counts)
        if (p.passengerCountsReady) return applyPassengers(wanted, o)
        val current = wanted.keys.associateWith { name ->
            val add = node(o) { it.label() == "$name 인원증가" } ?: return missing("$name 인원 버튼을 확인할 수 없어요.", "TARGET_MISSING")
            val numbers = o.nodes.filter { n -> n.text?.matches(Regex("[0-9]")) == true &&
                kotlin.math.abs((n.bounds.top + n.bounds.bottom) - (add.bounds.top + add.bounds.bottom)) <= add.bounds.height }
                .map { it.text!!.toInt() }.distinct()
            numbers.singleOrNull() ?: return missing("$name 인원을 확실히 읽지 못했어요.", "PASSENGER_COUNT_UNREADABLE")
        }
        // 총 9명 상한을 넘지 않도록 줄일 유형을 먼저 처리한다.
        val name = wanted.keys.firstOrNull { current.getValue(it) > wanted.getValue(it) }
            ?: wanted.keys.firstOrNull { current.getValue(it) < wanted.getValue(it) }
        if (name != null) {
            val adding = current.getValue(name) < wanted.getValue(name)
            return click(o, "$name 인원${if (adding) "증가" else "감소"}", "$name 인원 맞추기", { n -> n.nodes != o.nodes })
        }
        p.passengerCountsReady = true
        return applyPassengers(wanted, o)
    }

    private fun applyPassengers(wanted: Map<String, Int>, o: ScreenObservation): RuleDecision {
        // 적용 버튼도 스크롤 대상도 안 보이면 전환·가림 중일 수 있으므로 끝내지 않고 다시 읽는다.
        if (node(o) { it.label() == "선택 완료" } == null) return scroll(o, "인원 선택 완료 버튼 찾기", true).let {
            if (it is RuleDecision.Unsupported) RuleDecision.Unrecognized(it.reason, it.code) else it
        }
        // 이 단계는 인원 화면에서 요청 구성을 확인한 뒤에만 온다([passengers]). 그래서 합계만 보이는 적용 결과도 인정한다.
        return click(o, "선택 완료", "승객 구성 적용", { n ->
            !n.hasText("인원 선택") && labels(n).any { it.startsWith("인원,") && passengersShown(it, wanted, verified = true) }
        })
    }

    private fun seatType(o: ScreenObservation): RuleDecision {
        val normal = node(o) { it.label() == "일반 좌석" } ?: return missing("일반 좌석 항목을 확인할 수 없어요.", "TARGET_MISSING")
        if (!normal.checked) return step(normal, "일반 좌석 선택", { n -> node(n) { it.label() == "일반 좌석" }?.checked == true })
        return click(o, "선택 완료", "좌석 유형 적용", { labels(it).any { s -> s.startsWith("좌석, 일반 좌석") } })
    }

    private fun options(c: TripConditions, o: ScreenObservation): RuleDecision {
        val type = when (c.trainType) {
            TrainType.KTX -> "KTX"
            TrainType.SAEMAEUL_ITX -> "새마을 / ITX-마음"
            TrainType.MUGUNGHWA -> "무궁화호"
            TrainType.ITX_CHEONGCHUN -> "ITX-청춘"
            else -> "전체 열차"
        }
        // 안내 제안만으로 단계를 앞당기지 않는다. 사용자가 실제로 연 탭의 항목을 보고 판단한다.
        val adjacent = node(o) { it.label() == "인접역 포함 설정" }
        val suseo = node(o) { it.label() == "서울·용산 - 수서 함께 보기 포함 설정" }
        // 모든 탭에 남는 현재 선택 요약을 우선한다. 탭 방문 순서나 과거 선택을 완료 근거로 쓰지 않는다.
        val selected = selectedOptions(o)
        if (selected != null) {
            p.optionsReady = false
            if (type !in selected) {
                if (node(o) { it.label() == type } == null) {
                    return click(o, "열차 종류", "열차 종류가 요청과 달라요. 열차 종류를 눌러 바꿔 주세요.", { n ->
                        node(n) { it.label() == type } != null
                    })
                }
                return click(o, type, "요청한 열차 종류로 바꿔 주세요.", { n -> selectedOptions(n)?.contains(type) == true })
            }
            if ("직통" !in selected) {
                if (node(o) { it.label() == "직통" } == null) {
                    return click(o, "환승 여부", "열차 종류는 맞아요. 환승 여부에서 직통으로 바꿔 주세요.", { n ->
                        node(n) { it.label() == "직통" } != null
                    })
                }
                return click(o, "직통", "직통으로 바꿔 주세요.", { n -> selectedOptions(n)?.contains("직통") == true })
            }
            if ("인접역 미포함" in selected && "서울·용산 - 수서 함께 보기 미포함" in selected) {
                if (adjacent?.checked == true || suseo?.checked == true) {
                    return RuleDecision.Unrecognized("조회 옵션의 선택 상태를 다시 확인할게요.", "OPTIONS_STATE_CONFLICT")
                }
                p.optionsReady = true
                return click(o, "선택 완료", "설정은 이미 맞아요. 선택 완료를 눌러 다음으로 넘어가 주세요.", {
                    results(it) && !it.hasText("선택된 옵션")
                })
            }
            if (adjacent == null && suseo == null) {
                return click(o, "조회옵션", "열차 종류와 직통은 맞아요. 조회옵션에서 포함 설정을 확인해 주세요.", { n ->
                    node(n) { it.label() == "인접역 포함 설정" } != null &&
                        node(n) { it.label() == "서울·용산 - 수서 함께 보기 포함 설정" } != null
                })
            }
        }
        if (adjacent != null || suseo != null) {
            if (adjacent == null || suseo == null) return RuleDecision.Unrecognized("조회 옵션 화면을 확인하지 못했어요.", "OPTIONS_PARTIAL")
            for (toggle in listOf(adjacent, suseo)) {
                if (toggle.checked) return step(toggle, "${toggle.label()} 끄기", { n -> node(n) { it.label() == toggle.label() }?.checked == false })
            }
            if (selected != null) return RuleDecision.Unrecognized("조회 옵션의 선택 상태를 다시 확인할게요.", "OPTIONS_STATE_CONFLICT")
            p.optionsReady = true
            return click(o, "선택 완료", "조회 옵션 적용", { results(it) && !it.hasText("선택된 옵션") })
        }
        if (node(o) { it.label() == "직통" || it.label() == "환승" } != null) {
            if (node(o) { it.label() == "직통" && it.checked } == null) {
                return click(o, "직통", "직통 선택", { n -> node(n) { it.label() == "직통" && it.checked } != null })
            }
            return click(o, "조회옵션", "인접역과 수서 옵션 확인", { n ->
                node(n) { it.label() == "인접역 포함 설정" } != null &&
                    node(n) { it.label() == "서울·용산 - 수서 함께 보기 포함 설정" } != null
            })
        }
        if (node(o) { it.label() == type } != null) {
            if (node(o) { it.label() == type && it.checked } == null) {
                return click(o, type, "열차 종류 적용", { n -> node(n) { it.label() == type && it.checked } != null })
            }
            return click(o, "환승 여부", "직통 설정 확인", { n -> node(n) { it.label() == "환승" } != null })
        }
        return RuleDecision.Unrecognized("조회 옵션 화면을 확인하지 못했어요.", "OPTIONS_PARTIAL")
    }

    /** 실기기의 '선택된 옵션'과 적용 버튼 사이 요약만 읽는다. 탭 항목을 선택 결과로 착각하지 않는다. */
    private fun selectedOptions(o: ScreenObservation): Set<String>? {
        val header = o.nodes.filter { it.label() == "선택된 옵션" }.distinctBy { it.bounds }.singleOrNull() ?: return null
        val apply = node(o) { it.label() == "선택 완료" } ?: return null
        val values = o.nodes.filter { it.bounds.top >= header.bounds.bottom && it.bounds.bottom <= apply.bounds.top }
            .map { it.label() }.toSet()
        val groups = listOf(
            setOf("전체 열차", "KTX", "새마을 / ITX-마음", "무궁화호", "ITX-청춘"),
            setOf("직통", "환승"),
            setOf("인접역 포함", "인접역 미포함"),
            setOf("서울·용산 - 수서 함께 보기 포함", "서울·용산 - 수서 함께 보기 미포함"),
        )
        return groups.map { group -> values.intersect(group).singleOrNull() ?: return null }.toSet()
    }

    private fun results(c: TripConditions, o: ScreenObservation): RuleDecision {
        if (!p.queried) return click(o, "수정", "기존 조회 조건부터 확인", { labels(it).any { s -> s.startsWith("출발역 ") } })
        val dateLabel = labels(o).firstOrNull { Regex("^\\d{4}년 \\d{1,2}월 \\d{1,2}일").containsMatchIn(it) && (it.contains(':') || it.contains("시 이후")) }
        val verified = p.resultsContext == (c to o.windowId)
        if ((dateLabel == null && (!verified || o.hasText("가는날"))) || (dateLabel != null && !dateMatches(dateLabel, c))) {
            p.resultsContext = null
            return click(o, "가는날", "출발 날짜와 시간 확인", { it.hasText("가는날 선택") })
        }
        if (!p.optionsReady) return click(o, "열차 종류", "열차와 조회 옵션 설정", { it.hasText("선택된 옵션") })
        if (!o.hasText("출발 빠른 순") && (!verified || o.hasText("가는날"))) {
            p.resultsContext = null
            return unsupported("출발 빠른 순 정렬이 확인되지 않아 열차를 고르지 않았어요.", "SORT_UNVERIFIED")
        }
        p.resultsContext = c to o.windowId
        if (o.ocrFailure == EngineError.NOT_AVAILABLE) return unsupported("이 기기에서 화면 인식을 사용할 수 없어요.", "OCR_NOT_AVAILABLE")
        if (o.ocr == null || o.ocr.nodes.isEmpty()) return RuleDecision.Unrecognized("열차 정보를 읽지 못했어요.",
            o.ocrFailure?.let { "OCR_$it" } ?: if (o.ocr == null) "OCR_MISSING" else "OCR_EMPTY")
        val page = KorailCandidates.page(o, c, nowMillis(), atListTop = o.hasText("출발 빠른 순"))
        if (p.partialLastNumber != null && p.partialLastNumber !in page.numbers) return RuleDecision.Unrecognized("이어 확인할 열차 카드가 화면에서 빠져 가장 이른 편을 확정하지 못했어요.", "CARD_GAP")
        // 목록 맨 위(정렬 헤더)가 아니면 직전 페이지와 겹치는 카드가 있어야 사이 카드를 건너뛰지 않았다고 본다(F13).
        if (o.hasText("출발 빠른 순")) p.lastPageNumbers = emptyList()
        else if (p.partialLastNumber == null && p.lastPageNumbers.isNotEmpty() && page.numbers.none { it in p.lastPageNumbers }) {
            return RuleDecision.Unrecognized("앞에서 본 열차와 이어지지 않아 가장 이른 편을 확정하지 못했어요. 목록을 조금 위로 올려 주세요.", "CARD_GAP")
        }
        if (page.unreadable) return RuleDecision.Unrecognized("열차 카드의 실제 역·시각·판매 상태를 모두 확인하지 못해 선택하지 않았어요.", "CARD_UNREADABLE")
        val candidate = page.candidates.firstOrNull()
        if (candidate != null) {
            p.train = candidate
            p.lastPageNumbers = emptyList()
            // 좌석·호차 탐색은 열차 선택 한 번에만 속한다. 판단 사본이므로 실행 확정 전에는 기존 맥락을 보존한다.
            p.chosenSeats.clear()
            p.scannedSeatViews.clear()
            p.checkedCars.clear()
            p.pendingSeat = null
            p.scannedCarViews.clear()
            p.carScrollForward = false
            p.seatMapOpened = false
            return RuleDecision.Next(HelpStep(candidate.target, "${candidate.number} 열차 선택", "실제 구간·시각·객실 조건을 확인한 출발편이에요.",
                ExpectedChange("좌석 선택", orNotice { n -> n.hasText("좌석 선택") || trainNotice(n) })))
        }
        if (++p.pages > 20) return RuleDecision.Reconfirm(noTrainQuestion())
        p.partialLastNumber = page.partialLastNumber
        p.lastPageNumbers = page.numbers
        val next = scroll(o, "다음 열차 확인", true)
        return if (next is RuleDecision.Next) next.copy(step = next.step.copy(onNoProgress = noTrainQuestion()))
        else RuleDecision.Reconfirm(noTrainQuestion())
    }

    private fun selectedTrain(c: TripConditions, o: ScreenObservation): RuleDecision {
        val selected = p.train ?: return unsupported("현재 선택한 열차의 조건을 앱에서 확인하지 못했어요. 조회 화면에서 다시 시작해 주세요.", "TRAIN_CONTEXT_MISSING")
        if (labels(o).any { it.contains("예매가 불가") || it.contains("모든 좌석이 판매") }) return RuleDecision.Reconfirm(noTrainQuestion())
        val numbers = labels(o).mapNotNull { Regex("^(?:KTX[^ ]*|무궁화호?|ITX[^ ]*|새마을)\\s+(\\d+)$").matchEntire(it)?.groupValues?.get(1) }
        if (numbers.none { it.trimStart('0') == selected.number.trimStart('0') }) return unsupported("선택 패널의 열차 번호가 조회 결과와 달라요.", "TRAIN_MISMATCH")
        if (TripConditionPolicy.queryTime(c, nowMillis())?.allows(selected.departureMillis) != true) return unsupported("선택한 열차의 출발 시각이 지났어요.", "TRAIN_DEPARTED")
        val cabin = when (selected.cabin) {
            CabinClass.STANDARD -> "일반실"
            CabinClass.SPECIAL -> "특실"
            CabinClass.SUPERIOR -> "우등실"
            CabinClass.ANY -> return unsupported("선택한 객실 등급을 확인할 수 없어요.", "CABIN_UNKNOWN")
        }
        if (node(o) { it.label() == cabin && it.checked } == null) {
            return click(o, cabin, "$cabin 확인", { n -> node(n) { it.label() == cabin && it.checked } != null })
        }
        p.seatMapOpened = true
        return click(o, "좌석 선택", "좌석 화면 열기", { n -> KorailSeats.count(n) != null || trainNotice(n) })
    }

    private fun seats(c: TripConditions, o: ScreenObservation): RuleDecision {
        val selectedTrain = p.train ?: return unsupported("현재 좌석 화면의 열차를 앱에서 확인하지 못했어요. 조회 화면에서 다시 시작해 주세요.", "TRAIN_CONTEXT_MISSING")
        if (!p.seatMapOpened) return unsupported("열차와 객실 확인을 거쳐 연 좌석 화면이 아니어서 조작하지 않았어요.", "SEATMAP_UNVERIFIED")
        // 예매를 이미 실행했으면(전달·사용자 조작 관찰) 결과를 모르는 채 좌석 화면에 돌아와도 다시 누르지 않는다.
        if (p.bookingRequested || p.bookingPrepared) return unsupported(if (p.loginSeen) "로그인 뒤 예약 완료 안내를 확인하지 못했어요. 중복 예매하지 않고 멈췄어요." else "예매 결과를 확인하지 못해 다시 누르지 않고 멈췄어요.", "BOOKING_RESULT_UNKNOWN")
        val counts = KorailSeats.count(o) ?: return missing("좌석 선택 수를 확인할 수 없어요.", "SEAT_COUNT_UNKNOWN")
        val wanted = c.passengers!!.adult + c.passengers.senior
        if (counts.first != wanted || counts.second !in 0..wanted) return unsupported("좌석 화면의 인원이 확인한 승객 수와 달라요.", "PASSENGER_MISMATCH")
        val cars = KorailSeats.cars(o)
        val car = cars.singleOrNull { it.node.checked } ?: return missing("선택된 호차를 확인할 수 없어요.", "CAR_UNKNOWN")
        val visible = KorailSeats.seats(o)
        val chosen = p.chosenSeats.toMutableMap()
        for (seat in visible) {
            val key = "${car.number}:${seat.number}"
            if (seat.node.checked) chosen[key] = seat else chosen.remove(key)
        }
        if (chosen.values.any { !it.satisfies(c) }) return unsupported("선택한 좌석과 요청 위치·방향을 대조하지 못했어요.", "SEAT_MISMATCH")
        if (chosen.size != counts.second) {
            // 체크와 선택 수 문구가 따로 갱신된다. 두 값이 맞을 때까지 이번 관찰의 좌석을 확정하지 않는다.
            diagnostic("seatCountSettling displayed=${counts.second} checked=${chosen.size}")
            return missing("좌석 선택 수가 반영되는지 다시 확인할게요.", "SEAT_COUNT_SETTLING")
        }
        p.chosenSeats.clear()
        p.chosenSeats.putAll(chosen)
        if (counts.second == wanted) {
            if (TripConditionPolicy.queryTime(c, nowMillis())?.allows(selectedTrain.departureMillis) != true) return RuleDecision.Reconfirm(noTrainQuestion())
            val booking = node(o) { it.label() == "예매" && it.enabled } ?: return missing("좌석 선택 후 예매 버튼이 활성화되지 않았어요.", "BOOKING_DISABLED")
            p.bookingPrepared = true
            // 예매 뒤 안내 창은 닫지 않는다(BOOKING_RESULT_UNKNOWN). 기대 변화에도 안내 창을 넣지 않아 결과 미확인 대기를 유지한다.
            return step(booking, "확인한 좌석으로 예매", { n -> reservationComplete(n) || (n.hasText("로그인") && n.hasText("비밀번호")) },
                acceptNotice = false)
        }
        if (car.normal) {
            val candidate = visible.firstOrNull { it.node.clickable && it.node.enabled && !it.node.checked && it.satisfies(c) }
            if (candidate != null) {
                val expected = ExpectedChange("좌석 선택 수와 실제 좌석 확인") { n ->
                    KorailSeats.count(n)?.second == counts.second + 1 &&
                        KorailSeats.seats(n).any { it.number == candidate.number && it.node.checked && it.satisfies(c) }
                }
                p.pendingSeat = expected
                return step(candidate.node, "${car.number}호차 ${candidate.number} 좌석 선택", { n ->
                    expected.isMetBy(n) || labels(n).any { it.contains("4인 동반석") || it.contains("4인동반석") }
                })
            }
            val view = car.number + ":" + visible.joinToString { it.number }
            if (p.scannedSeatViews.add(view)) {
                val scrolling = scroll(o, "같은 호차의 다음 좌석 확인", true)
                if (scrolling is RuleDecision.Next) return scrolling.copy(step = scrolling.step.copy(acceptUnchangedScroll = true))
            }
        }
        p.checkedCars += car.number
        val nextCar = cars.firstOrNull { it.normal && it.remaining > 0 && it.number !in p.checkedCars }
        if (nextCar != null) return step(nextCar.node, "${nextCar.number}호차 좌석 확인", { n -> KorailSeats.cars(n).any { it.number == nextCar.number && it.node.checked } })
        var carView = "$p.carScrollForward:" + cars.joinToString { it.number }
        if (!p.scannedCarViews.add(carView)) {
            if (p.carScrollForward) return RuleDecision.Reconfirm(noTrainQuestion())
            p.carScrollForward = true
            carView = "true:" + cars.joinToString { it.number }
            if (!p.scannedCarViews.add(carView)) return RuleDecision.Reconfirm(noTrainQuestion())
        }
        val moreCars = scroll(o, "다른 일반 좌석 호차 확인", p.carScrollForward, horizontal = true)
        if (moreCars is RuleDecision.Next) return moreCars.copy(step = moreCars.step.copy(acceptUnchangedScroll = true))
        return RuleDecision.Reconfirm(noTrainQuestion())
    }

    /**
     * 말하지 않은 날짜·시간은 달력에서 사용자가 직접 고른다. 달력이 닫혀 날짜 항목이 다시 보이면 대기를 끝내고,
     * 적용 표시는 폼에서 [appliedSchedule]로 읽는다. 앱은 달력의 날짜·시각을 대신 누르지 않는다.
     */
    private fun pickSchedule(title: String, body: String): RuleDecision {
        p.schedulePickAsked = true
        p.scheduleSettleReads = 0
        return RuleDecision.UserAction(title, body, ExpectedChange("달력을 닫은 조회 화면") { n ->
            !n.hasText("가는날 선택") && labels(n).any { it.startsWith("가는날,") }
        })
    }

    /**
     * 말하지 않은 날짜·시간이 남은 폼. 달력을 열기 전 표시를 기억하고, 고르도록 요청한 뒤 표시가 바뀌어
     * 'N시 이후'로 적용됐을 때만 사용자의 선택으로 받는다. 그대로이거나 이전 표시를 모르면 사용자 확인을 받고,
     * 고르지 않고 닫았으면 앱이 달력을 바로 다시 열지 않고 사용자의 다시 확인을 기다린다.
     */
    private fun scheduleOnForm(date: ObservedNode): RuleDecision {
        val label = date.label()
        val applied = appliedSchedule(label)
        if (!p.schedulePickAsked) {
            p.scheduleLabelBefore = label
            p.scheduleConfirmAsked = false
            return step(date, "출발 날짜와 시간 고르기", { it.hasText("가는날 선택") })
        }
        val changed = p.scheduleLabelBefore != null && label != p.scheduleLabelBefore
        if (applied != null && (changed || p.scheduleConfirmAsked)) return RuleDecision.ScheduleChosen(applied.first, applied.second)
        // 달력이 닫히는 중에는 이전 표시가 잠시 남을 수 있다(F29). 두 번 더 읽은 뒤에도 같으면 사용자에게 묻는다.
        if (p.scheduleSettleReads < 2) {
            p.scheduleSettleReads++
            return RuleDecision.Unrecognized("조회 화면의 날짜 표시를 다시 확인할게요.", "SCHEDULE_SETTLING")
        }
        p.scheduleSettleReads = 0
        if (applied == null) {
            p.schedulePickAsked = false
            return RuleDecision.Recover(RecoveryReason.SCHEDULE_NOT_CHOSEN, "SCHEDULE_NOT_CHOSEN")
        }
        p.scheduleConfirmAsked = true
        return RuleDecision.Recover(RecoveryReason.SCHEDULE_CONFIRM, if (p.scheduleLabelBefore == null) "SCHEDULE_BEFORE_UNKNOWN" else "SCHEDULE_UNCHANGED")
    }

    /** 폼의 '가는날, 2026년 11월 7일 (토) 9시 이후' 표시에서 날짜와 정수 시각을 읽는다. 현재 시각 표시(13:20)는 읽지 않는다. */
    private fun appliedSchedule(label: String): Pair<String, String>? {
        val m = Regex("(\\d{4})년 (\\d{1,2})월 (\\d{1,2})일.*?(\\d{1,2})시 이후").find(label) ?: return null
        val hour = m.groupValues[4].toInt().takeIf { it in 0..23 } ?: return null
        return "%04d-%02d-%02d".format(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) to
            "%02d:00".format(hour)
    }

    private fun dateMatches(label: String, c: TripConditions): Boolean {
        val m = Regex("(\\d{4})년 (\\d{1,2})월 (\\d{1,2})일.*?(\\d{1,2})(?::([0-5]\\d)|시 이후)").find(label) ?: return false
        val date = "%04d-%02d-%02d".format(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        return date == c.travelDate && m.groupValues[4].toInt() == TripConditionPolicy.queryTime(c, nowMillis())?.queryHour &&
            m.groupValues[5] in listOf("", "00")
    }

    private fun desiredCounts(counts: PassengerCounts) = linkedMapOf("어른" to counts.adult, "어린이" to counts.child, "유아" to counts.infant,
        "경로" to counts.senior, "중증장애인" to counts.severeDisability, "경증장애인" to counts.mildDisability)
    private fun readCounts(label: String): Map<String, Int> = desiredCounts(PassengerCounts()).mapValues { (name, _) ->
        Regex("$name\\s*(\\d+)명").find(label)?.groupValues?.get(1)?.toInt() ?: 0
    }

    /**
     * 조회 화면 인원 칸이 요청 구성과 맞는지. 한 유형이면 '인원, 어른 1명, 버튼'이지만 여러 유형이면 합계만
     * '인원, 2명, 버튼'으로 보인다(2026-11-23 SM-X520). 합계만으로는 유형을 알 수 없으므로 이번 흐름에서
     * 인원 화면의 구성을 확인했을 때([verified])만 합계로 인정한다. 전에는 합계 표시를 0명으로 읽어 인원 화면을 끝없이 다시 열었다.
     */
    private fun passengersShown(label: String, wanted: Map<String, Int>, verified: Boolean): Boolean {
        val shown = readCounts(label)
        if (shown == wanted) return true
        if (!verified || shown.values.any { it > 0 }) return false
        val total = Regex("^인원,\\s*(\\d+)명").find(label)?.groupValues?.get(1)?.toInt() ?: return false
        return total == wanted.values.sum()
    }

    private fun click(o: ScreenObservation, label: String, title: String, expected: (ScreenObservation) -> Boolean): RuleDecision {
        val n = node(o) { it.label() == label } ?: return missing("‘$label’ 항목을 확인할 수 없어요.", "TARGET_MISSING")
        return step(n, title, expected)
    }
    /** [acceptNotice]면 기대 화면 대신 안내 창이 떠도 진척으로 본다. 세션이 다시 판단해 안내 창을 닫는다. */
    private fun step(
        n: ObservedNode, title: String, expected: (ScreenObservation) -> Boolean, action: ScreenAction = ScreenAction.Click,
        acceptNotice: Boolean = true,
    ): RuleDecision = RuleDecision.Next(HelpStep(TargetRef(n.label(), n.bounds, n.resourceId), title, "",
        ExpectedChange(title, if (acceptNotice) orNotice(expected) else expected), action = action))
    private fun orNotice(expected: (ScreenObservation) -> Boolean): (ScreenObservation) -> Boolean =
        { n -> expected(n) || classify(n) == Screen.NOTICE }

    /**
     * 코레일톡 안내 창(역 공지·이벤트 등)을 닫는다. 내용은 역·시기마다 달라 문구가 아니라 버튼 구성([noticeButton])으로
     * 알아본다(2026-11-23 팀장 결정: 안내 창은 앱이 닫는다). 같은 창은 한 실행에서 [NOTICE_REPEAT_LIMIT]번까지만 닫는다.
     * 그 뒤에도 뜨면 닫지 않고 사용자에게 넘긴다. '조회 결과 없음' 같은 오류 안내로 끝없이 다시 조회하지 않기 위해서다.
     */
    private fun notice(o: ScreenObservation): RuleDecision {
        val button = noticeButton(o) ?: return RuleDecision.Unrecognized("안내 창의 닫기 버튼을 확인할 수 없어요.", "TARGET_MISSING")
        val signature = noticeSignature(o)
        val dismissed = p.noticesDismissed[signature] ?: 0
        // 본문(역 공지 등)은 남기지 않고 버튼과 횟수만 남긴다.
        diagnostic("notice button=${button.label()} dismissed=$dismissed")
        if (dismissed >= NOTICE_REPEAT_LIMIT) return RuleDecision.Recover(RecoveryReason.SCREEN_UNKNOWN, "NOTICE_REPEATED")
        p.noticesDismissed[signature] = dismissed + 1
        return step(button, "코레일톡 안내 ${button.label()}", { n -> noticeSignature(n) != signature }, acceptNotice = false)
    }

    /**
     * 안내 창의 닫는 버튼. 눌리는 이름 있는 항목이 모두 확인·닫기·'보지 않기'류이고, 확인이 있거나 닫기와 '보지 않기'류가
     * 함께 있어야 한다. 고르는 창(취소·예·아니오 등)과 닫기만 보이는 화면(반쯤 열린 시트)은 안내 창으로 보지 않는다.
     * 이름 없는 눌림 항목(버튼을 감싼 틀·배너)과 여러 줄 설명이 붙은 눌림 항목(안내 이미지)은 버튼이 아니므로 판단에서 뺀다
     * (2026-11-30 SM-X520 첫 화면 안내 창). '보지 않기'류는 사용자의 코레일톡 설정이라 누르지 않는다.
     */
    private fun noticeButton(o: ScreenObservation): ObservedNode? {
        if (o.packageName != PACKAGE || o.nodes.any { it.editable }) return null
        val names = o.nodes.filter { it.enabled && it.clickable }.map { it.label() }.filter { it.isNotBlank() && '\n' !in it }.toSet()
        val notAgain = names.any { NOT_AGAIN.containsMatchIn(it) }
        if (names.any { it != "확인" && it != "닫기" && !NOT_AGAIN.containsMatchIn(it) }) return null
        if ("확인" !in names && !("닫기" in names && notAgain)) return null
        return node(o) { it.label() == "확인" } ?: node(o) { it.label() == "닫기" }
    }
    private fun noticeSignature(o: ScreenObservation) = labels(o).joinToString("\u0000").hashCode()

    private fun scroll(o: ScreenObservation, title: String, forward: Boolean, horizontal: Boolean = false): RuleDecision {
        val n = o.nodes.filter { it.scrollable && it.enabled &&
            (if (horizontal) it.bounds.width > it.bounds.height && it.bounds.height < o.windowBounds.height / 2
            else it.bounds.height > o.windowBounds.height / 3) }.distinctBy { it.bounds }
            .minByOrNull { it.bounds.width.toLong() * it.bounds.height } ?: return missing("목록을 더 확인할 수 없어요. 조건을 다시 확인해 주세요.", "SCROLL_TARGET_MISSING")
        return step(n, title, { it.version != o.version && (if (results(o)) results(it) else labels(it).count { s -> s.isNotBlank() } > 1) }, ScreenAction.Scroll(forward, horizontal))
    }
    private fun node(o: ScreenObservation, test: (ObservedNode) -> Boolean) = o.nodes.filter { it.enabled && (it.clickable || it.checked) && test(it) }
        .distinctBy { it.bounds }.minByOrNull { it.bounds.width.toLong() * it.bounds.height }
    private fun ObservedNode.label() = text?.takeIf { it.isNotBlank() } ?: description.orEmpty()
    private fun labels(o: ScreenObservation) = o.nodes.flatMap { listOfNotNull(it.text, it.description) }
    private fun unsupported(message: String, code: String) = RuleDecision.Unsupported(message, code)
    /**
     * 필요한 항목이 안 보이거나 아직 읽히지 않았다. 전환·가림·로딩 중일 수 있으므로 끝내지 않고 다시 읽는다.
     * 다시 읽기는 조작을 보내지 않는다. 안전·지원 범위 판단은 [unsupported]로 즉시 멈춘다(2026-11-09).
     */
    private fun missing(message: String, code: String) = RuleDecision.Unrecognized(message, code)
    private fun noTrainQuestion() = ConditionQuestion("conditions", "조건에 맞는 열차나 좌석을 찾지 못했어요. 어떤 조건을 바꿀까요?",
        note = "출발 날짜나 시간, 열차 종류 등을 말씀해 주세요.")
    private fun results(o: ScreenObservation): Boolean {
        if (o.packageName != PACKAGE) return false
        if (o.hasText("출발 빠른 순") && o.hasText("가는날")) return true
        // 헤더가 스크롤로 사라져도 검증한 동일 조회 창의 수정 버튼·목록을 함께 대조한다.
        return p.resultsContext?.second == o.windowId && o.hasText("수정") &&
            o.nodes.any { it.scrollable && it.enabled } &&
            listOf("선택된 옵션", "가는날 선택", "출발역 선택", "도착역 선택", "인원 선택", "좌석 선택", "로그인").none(o::hasText)
    }
    private fun reservationComplete(o: ScreenObservation) = labels(o).any { it.startsWith("승차권 예약이 완료되었습니다.") } &&
        o.hasText("결제") && o.hasText("장바구니 담기")
    private fun trainNotice(o: ScreenObservation) = labels(o).any { it.contains("서대구정차") || it.contains("서대구 정차") }

    companion object {
        const val PACKAGE = "com.korail.talk"
        private const val RESERVATION_MENU = "예약 승차권 조회 ∙ 취소"
        private val TAB_BAR = listOf("홈", "이동 · 편의", "여행", "나의 티켓", "전체메뉴")
        private val RESERVATION_CARD = Regex("^\\S.* \\d{1,2}:\\d{2} 출발, \\S.* \\d{1,2}:\\d{2} 도착$")
        private val RESERVATION_ROUTE = Regex("^(\\S.*) (\\d{1,2}:\\d{2}) 출발, (\\S.*) \\d{1,2}:\\d{2} 도착$")
        private val CARD_DATE = Regex("(\\d{4})\\.(\\d{2})\\.(\\d{2})")
        /** '나의 티켓'은 결제한 표만 보인다(2026-11-30 실기기). 방금 예약만 한 사용자가 표가 사라졌다고 오해하지 않게 예약 위치를 알린다. */
        private const val EMPTY_TICKETS = "이용할 수 있는 표가 없어요. 결제 전 예약은 전체메뉴 ‘예약 승차권 조회 ∙ 취소’에 있어요."
        /** 같은 안내 창을 한 실행에서 닫는 최대 횟수. 정한 값이며 실기기에서 정상 재등장 횟수는 확인하지 않았다. */
        private const val NOTICE_REPEAT_LIMIT = 2
        private val NOT_AGAIN = Regex("(?:보지|열지)\\s*않기|그만\\s*보기")
    }
}
