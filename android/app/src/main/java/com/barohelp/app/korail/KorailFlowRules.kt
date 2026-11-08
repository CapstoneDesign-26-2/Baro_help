package com.barohelp.app.korail

import com.barohelp.app.accessibility.*
import com.barohelp.app.engine.*
import com.barohelp.app.session.*

/** 관찰한 코레일톡 정상 화면만 처리한다. 좌표 상수와 AI 화면 판단은 사용하지 않는다. */
class KorailFlowRules(
    private val diagnostic: (String) -> Unit = {},
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : HelpFlowRules {
    private var passengerCountsReady = false
    private var queried = false
    private var optionsReady = false
    private var resultsContext: Pair<TripConditions, Int>? = null
    private var train: KorailTrain? = null
    private var pages = 0
    private var partialLastNumber: String? = null
    private val chosenSeats = linkedMapOf<String, KorailSeat>()
    private val scannedSeatViews = mutableSetOf<String>()
    private val checkedCars = mutableSetOf<String>()
    private var bookingRequested = false
    private var bookingPrepared = false
    private var loginSeen = false
    private var pendingSeat: ExpectedChange? = null
    private val scannedCarViews = mutableSetOf<String>()
    private var carScrollForward = false
    private var seatMapOpened = false

    override fun reset() {
        passengerCountsReady = false
        resultsContext = null
        queried = false; optionsReady = false; train = null; pages = 0; partialLastNumber = null
        chosenSeats.clear(); scannedSeatViews.clear(); checkedCars.clear(); bookingRequested = false; loginSeen = false; pendingSeat = null
        bookingPrepared = false
        scannedCarViews.clear(); carScrollForward = false
        seatMapOpened = false
    }

    override fun needsOcr(observation: ScreenObservation) = results(observation) && optionsReady && queried &&
        !observation.hasText("좌석 선택") && !observation.hasText("선택된 옵션")

    override fun screenKind(observation: ScreenObservation): String = classify(observation).code

    override fun nextStep(conditions: TripConditions, observation: ScreenObservation): RuleDecision {
        val o = observation
        val c = conditions
        if (resultsContext?.first != c) resultsContext = null
        val screen = classify(o)
        if (screen == Screen.OTHER_APP) return unsupported("코레일톡 화면을 열어 주세요.", "OTHER_APP")
        if (TripConditionPolicy.question(TripInterpretation(c), nowMillis()) != null) return unsupported("요청 조건을 다시 확인해 주세요.", "CONDITIONS_INVALID")
        if (bookingPrepared && (screen == Screen.RESERVATION_COMPLETE || screen == Screen.LOGIN)) bookingRequested = true
        when (screen) {
            Screen.RESERVATION_COMPLETE -> return if (bookingRequested) RuleDecision.Finished("승차권 예약 완료 안내를 확인했어요. 결제는 진행하지 않았어요.")
                else unsupported("이번 도움에서 확인한 예약 흐름이 아니어서 완료로 처리하지 않았어요.", "COMPLETE_NOT_THIS_SESSION")
            Screen.LOGIN -> {
                if (!bookingRequested) return unsupported("로그인은 직접 처리한 뒤 조회 화면에서 시작해 주세요.", "LOGIN_BEFORE_BOOKING")
                loginSeen = true
                return RuleDecision.UserAction("코레일톡에 직접 로그인해 주세요", "로그인이 끝나면 예약 완료 안내를 확인할게요. B 버튼에서 도움을 멈출 수 있어요.",
                    ExpectedChange("로그인 이후 화면") { n -> reservationComplete(n) || (!n.hasText("비밀번호") && KorailSeats.count(n) != null) })
            }
            Screen.COMPANION_NOTICE -> return click(o, "확인", "동반석 이용 안내 확인", { n -> pendingSeat?.isMetBy(n) == true })
            Screen.TRAIN_NOTICE -> return click(o, "확인", "열차 이용 안내 확인", { n -> KorailSeats.count(n) != null || n.hasText("바로 예매") })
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
        else -> Screen.UNKNOWN
    }

    private enum class Screen(val code: String) {
        OTHER_APP("other_app"), RESERVATION_COMPLETE("reservation_complete"), LOGIN("login"),
        COMPANION_NOTICE("notice_companion"), TRAIN_NOTICE("notice_train"), CALENDAR("calendar"),
        DEPARTURE("station_departure"), ARRIVAL("station_arrival"), PASSENGERS("passengers"),
        OPTIONS("options"), FORM("form"), SEATS("seats"), SELECTED_TRAIN("selected_train"),
        RESULTS("results"), SEAT_TYPE("seat_type"), UNKNOWN("unknown"),
    }

    private fun form(c: TripConditions, o: ScreenObservation): RuleDecision {
        for ((prefix, wanted) in listOf("출발역" to c.departureStation, "도착역" to c.arrivalStation)) {
            val actual = node(o) { it.label().startsWith("$prefix ") && it.label().endsWith(" 선택됨") }
                ?: return unsupported("$prefix 버튼을 확인할 수 없어요.", "TARGET_MISSING")
            if (actual.label() != "$prefix $wanted 선택됨") return step(actual, "$prefix 선택", { n -> n.hasText("$prefix 선택") })
        }
        val date = node(o) { it.label().startsWith("가는날,") }
        if (date != null && !dateMatches(date.label(), c)) return step(date, "출발 날짜와 시간 설정", { it.hasText("가는날 선택") })
        val people = node(o) { it.label().startsWith("인원,") } ?: return unsupported("승객 버튼을 확인할 수 없어요.", "TARGET_MISSING")
        if (readCounts(people.label()) != desiredCounts(c.passengers!!)) {
            passengerCountsReady = false
            return step(people, "승객 구성 설정", { it.hasText("인원 선택") })
        }
        val seat = node(o) { it.label().startsWith("좌석,") } ?: return unsupported("좌석 유형을 확인할 수 없어요.", "TARGET_MISSING")
        if (!seat.label().contains("일반 좌석")) return step(seat, "일반 좌석 설정", { it.hasText("일반 좌석") && !labels(it).any { s -> s.startsWith("출발역 ") } })
        val search = node(o) { it.label() == "열차 조회" } ?: return unsupported("열차 조회 버튼을 확인할 수 없어요.", "TARGET_MISSING")
        queried = true; optionsReady = false; train = null; pages = 0
        resultsContext = null; partialLastNumber = null
        return step(search, "확인한 조건으로 열차 조회", ::results)
    }

    private fun station(wanted: String, prefix: String, o: ScreenObservation): RuleDecision {
        fun stationItem(n: ObservedNode) = !n.editable && (n.label().trim() == wanted || n.label() == "$wanted 가까운 역")
        val found = node(o, ::stationItem)
        if (found != null) return step(found, "$wanted 역 선택", { n -> labels(n).any { it == "$prefix $wanted 선택됨" } })
        val input = o.nodes.filter { it.editable && it.enabled }.distinctBy { it.bounds }.singleOrNull()
            ?: return unsupported("역 검색 입력란을 확인할 수 없어요.", "TARGET_MISSING")
        return step(input, "$wanted 역 검색", { n -> node(n, ::stationItem) != null }, ScreenAction.SetText(wanted))
    }

    private fun date(c: TripConditions, o: ScreenObservation): RuleDecision {
        val parts = c.travelDate!!.split('-').map(String::toInt)
        val month = labels(o).mapNotNull { Regex("^(\\d{4})년 (\\d{1,2})월$").matchEntire(it) }.firstOrNull()
            ?: return unsupported("달력의 연월을 확인할 수 없어요.", "CALENDAR_MONTH_UNKNOWN")
        val showing = month.groupValues[1].toInt() * 12 + month.groupValues[2].toInt()
        val wanted = parts[0] * 12 + parts[1]
        if (showing != wanted) return click(o, if (showing < wanted) "다음달" else "이전달", "출발 월 선택", { n -> labels(n).any { it != month.value && Regex("^\\d{4}년 \\d{1,2}월$").matches(it) } })
        val day = node(o) { it.label().startsWith("${parts[1]}월 ${parts[2]}일 (") }
            ?: return unsupported("선택할 수 있는 출발 날짜가 없어요.", "DATE_UNAVAILABLE")
        if (!day.checked) return step(day, "출발 날짜 선택", { n -> node(n) { it.label() == day.label() }?.checked == true })
        val hour = TripConditionPolicy.queryTime(c, nowMillis())!!.queryHour
        val time = node(o) { it.label() == "${hour}시" }
        if (time == null) return scroll(o, "시간 목록에서 ${hour}시 찾기", hour >= 12, horizontal = true)
        fun selected(n: ScreenObservation): Boolean = node(n) { it.label() == "${hour}시" }?.checked == true &&
            labels(n).filter { Regex("^\\d{2}:\\d{2}$").matches(it) }.all { it == "%02d:00".format(hour) }
        if (!selected(o)) return step(time, "${hour}시 이후로 조회", ::selected)
        return click(o, "선택 완료", "날짜와 시간 적용", { n -> !n.hasText("가는날 선택") && labels(n).any { dateMatches(it, c) } })
    }

    private fun passengers(p: PassengerCounts, o: ScreenObservation): RuleDecision {
        val wanted = desiredCounts(p)
        if (passengerCountsReady) return applyPassengers(wanted, o)
        val current = wanted.keys.associateWith { name ->
            val add = node(o) { it.label() == "$name 인원증가" } ?: return unsupported("$name 인원 버튼을 확인할 수 없어요.", "TARGET_MISSING")
            val numbers = o.nodes.filter { n -> n.text?.matches(Regex("[0-9]")) == true &&
                kotlin.math.abs((n.bounds.top + n.bounds.bottom) - (add.bounds.top + add.bounds.bottom)) <= add.bounds.height }
                .map { it.text!!.toInt() }.distinct()
            numbers.singleOrNull() ?: return unsupported("$name 인원을 확실히 읽지 못했어요.", "PASSENGER_COUNT_UNREADABLE")
        }
        // 총 9명 상한을 넘지 않도록 줄일 유형을 먼저 처리한다.
        val name = wanted.keys.firstOrNull { current.getValue(it) > wanted.getValue(it) }
            ?: wanted.keys.firstOrNull { current.getValue(it) < wanted.getValue(it) }
        if (name != null) {
            val adding = current.getValue(name) < wanted.getValue(name)
            return click(o, "$name 인원${if (adding) "증가" else "감소"}", "$name 인원 맞추기", { n -> n.nodes != o.nodes })
        }
        passengerCountsReady = true
        return applyPassengers(wanted, o)
    }

    private fun applyPassengers(wanted: Map<String, Int>, o: ScreenObservation): RuleDecision {
        if (node(o) { it.label() == "선택 완료" } == null) return scroll(o, "인원 선택 완료 버튼 찾기", true)
        return click(o, "선택 완료", "승객 구성 적용", { n -> !n.hasText("인원 선택") && labels(n).any { it.startsWith("인원,") && readCounts(it) == wanted } })
    }

    private fun seatType(o: ScreenObservation): RuleDecision {
        val normal = node(o) { it.label() == "일반 좌석" } ?: return unsupported("일반 좌석 항목을 확인할 수 없어요.", "TARGET_MISSING")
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
        if (adjacent != null || suseo != null) {
            if (adjacent == null || suseo == null) return RuleDecision.Unrecognized("조회 옵션 화면을 확인하지 못했어요.", "OPTIONS_PARTIAL")
            for (toggle in listOf(adjacent, suseo)) {
                if (toggle.checked) return step(toggle, "${toggle.label()} 끄기", { n -> node(n) { it.label() == toggle.label() }?.checked == false })
            }
            optionsReady = true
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

    private fun results(c: TripConditions, o: ScreenObservation): RuleDecision {
        if (!queried) return click(o, "수정", "기존 조회 조건부터 확인", { labels(it).any { s -> s.startsWith("출발역 ") } })
        val dateLabel = labels(o).firstOrNull { Regex("^\\d{4}년 \\d{1,2}월 \\d{1,2}일").containsMatchIn(it) && (it.contains(':') || it.contains("시 이후")) }
        val verified = resultsContext == (c to o.windowId)
        if ((dateLabel == null && (!verified || o.hasText("가는날"))) || (dateLabel != null && !dateMatches(dateLabel, c))) {
            resultsContext = null
            return click(o, "가는날", "출발 날짜와 시간 확인", { it.hasText("가는날 선택") })
        }
        if (!optionsReady) return click(o, "열차 종류", "열차와 조회 옵션 설정", { it.hasText("선택된 옵션") })
        if (!o.hasText("출발 빠른 순") && (!verified || o.hasText("가는날"))) {
            resultsContext = null
            return unsupported("출발 빠른 순 정렬이 확인되지 않아 열차를 고르지 않았어요.", "SORT_UNVERIFIED")
        }
        resultsContext = c to o.windowId
        if (o.ocrFailure == EngineError.NOT_AVAILABLE) return unsupported("이 기기에서 화면 인식을 사용할 수 없어요.", "OCR_NOT_AVAILABLE")
        if (o.ocr == null || o.ocr.nodes.isEmpty()) return RuleDecision.Unrecognized("열차 정보를 읽지 못했어요.",
            o.ocrFailure?.let { "OCR_$it" } ?: if (o.ocr == null) "OCR_MISSING" else "OCR_EMPTY")
        val page = KorailCandidates.page(o, c, nowMillis())
        if (partialLastNumber != null && partialLastNumber !in page.numbers) return RuleDecision.Unrecognized("이어 확인할 열차 카드가 화면에서 빠져 가장 이른 편을 확정하지 못했어요.", "CARD_GAP")
        if (page.unreadable) return RuleDecision.Unrecognized("열차 카드의 실제 역·시각·판매 상태를 모두 확인하지 못해 선택하지 않았어요.", "CARD_UNREADABLE")
        val candidate = page.candidates.firstOrNull()
        if (candidate != null) {
            train = candidate
            seatMapOpened = false
            return RuleDecision.Next(HelpStep(candidate.target, "${candidate.number} 열차 선택", "실제 구간·시각·객실 조건을 확인한 출발편이에요.",
                ExpectedChange("좌석 선택") { n -> n.hasText("좌석 선택") || trainNotice(n) }))
        }
        if (++pages > 20) return RuleDecision.Reconfirm(noTrainQuestion())
        partialLastNumber = page.partialLastNumber
        val next = scroll(o, "다음 열차 확인", true)
        return if (next is RuleDecision.Next) next.copy(step = next.step.copy(onNoProgress = noTrainQuestion()))
        else RuleDecision.Reconfirm(noTrainQuestion())
    }

    private fun selectedTrain(c: TripConditions, o: ScreenObservation): RuleDecision {
        val selected = train ?: return unsupported("현재 선택한 열차의 조건을 앱에서 확인하지 못했어요. 조회 화면에서 다시 시작해 주세요.", "TRAIN_CONTEXT_MISSING")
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
        seatMapOpened = true
        return click(o, "좌석 선택", "좌석 화면 열기", { n -> KorailSeats.count(n) != null || trainNotice(n) })
    }

    private fun seats(c: TripConditions, o: ScreenObservation): RuleDecision {
        val selectedTrain = train ?: return unsupported("현재 좌석 화면의 열차를 앱에서 확인하지 못했어요. 조회 화면에서 다시 시작해 주세요.", "TRAIN_CONTEXT_MISSING")
        if (!seatMapOpened) return unsupported("열차와 객실 확인을 거쳐 연 좌석 화면이 아니어서 조작하지 않았어요.", "SEATMAP_UNVERIFIED")
        if (bookingRequested) return unsupported(if (loginSeen) "로그인 뒤 예약 완료 안내를 확인하지 못했어요. 중복 예매하지 않고 멈췄어요." else "예매 결과를 확인하지 못해 다시 누르지 않고 멈췄어요.", "BOOKING_RESULT_UNKNOWN")
        val counts = KorailSeats.count(o) ?: return unsupported("좌석 선택 수를 확인할 수 없어요.", "SEAT_COUNT_UNKNOWN")
        val wanted = c.passengers!!.adult + c.passengers.senior
        if (counts.first != wanted || counts.second !in 0..wanted) return unsupported("좌석 화면의 인원이 확인한 승객 수와 달라요.", "PASSENGER_MISMATCH")
        val cars = KorailSeats.cars(o)
        val car = cars.singleOrNull { it.node.checked } ?: return unsupported("선택된 호차를 확인할 수 없어요.", "CAR_UNKNOWN")
        val visible = KorailSeats.seats(o)
        for (seat in visible) {
            val key = "${car.number}:${seat.number}"
            if (seat.node.checked) chosenSeats[key] = seat else chosenSeats.remove(key)
        }
        if (chosenSeats.values.any { !it.satisfies(c) } || chosenSeats.size != counts.second) return unsupported("선택한 좌석과 요청 위치·방향·선택 수를 대조하지 못했어요.", "SEAT_MISMATCH")
        if (counts.second == wanted) {
            if (TripConditionPolicy.queryTime(c, nowMillis())?.allows(selectedTrain.departureMillis) != true) return RuleDecision.Reconfirm(noTrainQuestion())
            val booking = node(o) { it.label() == "예매" && it.enabled } ?: return unsupported("좌석 선택 후 예매 버튼이 활성화되지 않았어요.", "BOOKING_DISABLED")
            bookingPrepared = true
            return step(booking, "확인한 좌석으로 예매", { n -> reservationComplete(n) || (n.hasText("로그인") && n.hasText("비밀번호")) })
        }
        if (car.normal) {
            val candidate = visible.firstOrNull { it.node.clickable && it.node.enabled && !it.node.checked && it.satisfies(c) }
            if (candidate != null) {
                val expected = ExpectedChange("좌석 선택 수와 실제 좌석 확인") { n ->
                    KorailSeats.count(n)?.second == counts.second + 1 &&
                        KorailSeats.seats(n).any { it.number == candidate.number && it.node.checked && it.satisfies(c) }
                }
                pendingSeat = expected
                return step(candidate.node, "${car.number}호차 ${candidate.number} 좌석 선택", { n ->
                    expected.isMetBy(n) || labels(n).any { it.contains("4인 동반석") || it.contains("4인동반석") }
                })
            }
            val view = car.number + ":" + visible.joinToString { it.number }
            if (scannedSeatViews.add(view)) {
                val scrolling = scroll(o, "같은 호차의 다음 좌석 확인", true)
                if (scrolling is RuleDecision.Next) return scrolling.copy(step = scrolling.step.copy(acceptUnchangedScroll = true))
            }
        }
        checkedCars += car.number
        val nextCar = cars.firstOrNull { it.normal && it.remaining > 0 && it.number !in checkedCars }
        if (nextCar != null) return step(nextCar.node, "${nextCar.number}호차 좌석 확인", { n -> KorailSeats.cars(n).any { it.number == nextCar.number && it.node.checked } })
        var carView = "$carScrollForward:" + cars.joinToString { it.number }
        if (!scannedCarViews.add(carView)) {
            if (carScrollForward) return RuleDecision.Reconfirm(noTrainQuestion())
            carScrollForward = true
            carView = "true:" + cars.joinToString { it.number }
            if (!scannedCarViews.add(carView)) return RuleDecision.Reconfirm(noTrainQuestion())
        }
        val moreCars = scroll(o, "다른 일반 좌석 호차 확인", carScrollForward, horizontal = true)
        if (moreCars is RuleDecision.Next) return moreCars.copy(step = moreCars.step.copy(acceptUnchangedScroll = true))
        return RuleDecision.Reconfirm(noTrainQuestion())
    }

    private fun dateMatches(label: String, c: TripConditions): Boolean {
        val m = Regex("(\\d{4})년 (\\d{1,2})월 (\\d{1,2})일.*?(\\d{1,2})(?::([0-5]\\d)|시 이후)").find(label) ?: return false
        val date = "%04d-%02d-%02d".format(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        return date == c.travelDate && m.groupValues[4].toInt() == TripConditionPolicy.queryTime(c, nowMillis())?.queryHour &&
            m.groupValues[5] in listOf("", "00")
    }

    private fun desiredCounts(p: PassengerCounts) = linkedMapOf("어른" to p.adult, "어린이" to p.child, "유아" to p.infant,
        "경로" to p.senior, "중증장애인" to p.severeDisability, "경증장애인" to p.mildDisability)
    private fun readCounts(label: String): Map<String, Int> = desiredCounts(PassengerCounts()).mapValues { (name, _) ->
        Regex("$name\\s*(\\d+)명").find(label)?.groupValues?.get(1)?.toInt() ?: 0
    }

    private fun click(o: ScreenObservation, label: String, title: String, expected: (ScreenObservation) -> Boolean): RuleDecision {
        val n = node(o) { it.label() == label } ?: return unsupported("‘$label’ 항목을 확인할 수 없어요.", "TARGET_MISSING")
        return step(n, title, expected)
    }
    private fun step(n: ObservedNode, title: String, expected: (ScreenObservation) -> Boolean, action: ScreenAction = ScreenAction.Click): RuleDecision =
        RuleDecision.Next(HelpStep(TargetRef(n.label(), n.bounds, n.resourceId), title, "", ExpectedChange(title, expected), action = action))

    private fun scroll(o: ScreenObservation, title: String, forward: Boolean, horizontal: Boolean = false): RuleDecision {
        val n = o.nodes.filter { it.scrollable && it.enabled &&
            (if (horizontal) it.bounds.width > it.bounds.height && it.bounds.height < o.windowBounds.height / 2
            else it.bounds.height > o.windowBounds.height / 3) }.distinctBy { it.bounds }
            .minByOrNull { it.bounds.width.toLong() * it.bounds.height } ?: return unsupported("목록을 더 확인할 수 없어요. 조건을 다시 확인해 주세요.", "SCROLL_TARGET_MISSING")
        return step(n, title, { it.version != o.version && (if (results(o)) results(it) else labels(it).count { s -> s.isNotBlank() } > 1) }, ScreenAction.Scroll(forward, horizontal))
    }
    private fun node(o: ScreenObservation, test: (ObservedNode) -> Boolean) = o.nodes.filter { it.enabled && (it.clickable || it.checked) && test(it) }
        .distinctBy { it.bounds }.minByOrNull { it.bounds.width.toLong() * it.bounds.height }
    private fun ObservedNode.label() = text?.takeIf { it.isNotBlank() } ?: description.orEmpty()
    private fun labels(o: ScreenObservation) = o.nodes.flatMap { listOfNotNull(it.text, it.description) }
    private fun unsupported(message: String, code: String) = RuleDecision.Unsupported(message, code)
    private fun noTrainQuestion() = ConditionQuestion("conditions", "조건에 맞는 열차나 좌석을 찾지 못했어요. 어떤 조건을 바꿀까요?",
        note = "출발 날짜나 시간, 열차 종류 등을 말씀해 주세요.")
    private fun results(o: ScreenObservation): Boolean {
        if (o.packageName != PACKAGE) return false
        if (o.hasText("출발 빠른 순") && o.hasText("가는날")) return true
        // 헤더가 스크롤로 사라져도 검증한 동일 조회 창의 수정 버튼·목록을 함께 대조한다.
        return resultsContext?.second == o.windowId && o.hasText("수정") &&
            o.nodes.any { it.scrollable && it.enabled } &&
            listOf("선택된 옵션", "가는날 선택", "출발역 선택", "도착역 선택", "인원 선택", "좌석 선택", "로그인").none(o::hasText)
    }
    private fun reservationComplete(o: ScreenObservation) = labels(o).any { it.startsWith("승차권 예약이 완료되었습니다.") } &&
        o.hasText("결제") && o.hasText("장바구니 담기")
    private fun trainNotice(o: ScreenObservation) = labels(o).any { it.contains("서대구정차") || it.contains("서대구 정차") }

    companion object { const val PACKAGE = "com.korail.talk" }
}
