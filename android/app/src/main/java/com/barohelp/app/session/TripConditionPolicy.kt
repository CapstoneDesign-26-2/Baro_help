package com.barohelp.app.session

import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.SeatPosition
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 앱의 형식·지원 범위 사전 검사. 실제 역·열차·좌석 대조는 화면 규칙에서 수행한다. */
object TripConditionPolicy {
    private val korea: TimeZone get() = TimeZone.getTimeZone("Asia/Seoul")

    fun referenceDateTime(nowMillis: Long): String =
        format("yyyy-MM-dd'T'HH:mm:ss", nowMillis) + "+09:00"

    fun question(interpretation: TripInterpretation, nowMillis: Long): ConditionQuestion? {
        val c = interpretation.conditions
        if (interpretation.unresolved.isNotEmpty()) return ConditionQuestion(
            "unresolved", "이 조건을 조금 더 알려 주세요", note = interpretation.unresolved.joinToString(" · "),
        )
        if (c.departureStation.isNullOrBlank()) return ConditionQuestion("departureStation", "어디에서 출발하세요?")
        if (c.arrivalStation.isNullOrBlank() || c.arrivalStation.trim() == c.departureStation.trim()) {
            return ConditionQuestion("arrivalStation", "어느 역으로 가세요?", note = "출발역과 다른 도착역을 알려 주세요.")
        }
        // 말하지 않은 날짜·시간(null)은 묻지 않고 코레일톡 달력에서 사용자가 고른다(2026-11-19 사용자 결정).
        if (c.travelDate != null && (parseDate(c.travelDate) == null || c.travelDate < format("yyyy-MM-dd", nowMillis))) {
            return ConditionQuestion("travelDate", "언제 출발하세요?", note = "오늘 또는 앞으로의 날짜를 알려 주세요.")
        }
        if (c.departureAfter != null && !validTime(c.departureAfter)) return ConditionQuestion(
            "departureAfter", "몇 시 이후에 출발하세요?",
            listOf(QuestionOption("09:00 이후"), QuestionOption("시간은 상관없어요")),
        )
        val p = c.passengers
        if (p == null || !validPassengers(p)) return passengerQuestion()
        if (c.trainNumber != null && !c.trainNumber.matches(Regex("[0-9]+"))) {
            return ConditionQuestion("trainNumber", "열차 번호를 다시 알려 주세요")
        }
        return null
    }

    /**
     * 첫 확인 문장. 엔진이 해석한 날짜·시간이 있으면 함께 보여 사용자가 해석 여부를 알 수 있게 한다(2026-11-10 사용자 요청).
     * 기본값은 넣지 않고 형식에 맞는 해석값만 쓴다. 지난 날짜 등 검사는 이후 질문이 맡는다.
     */
    fun summary(c: TripConditions): GoalSummary {
        val route = listOfNotNull(c.departureStation, c.arrivalStation)
        val date = parseDate(c.travelDate)?.let { formatter("M월 d일").format(it) }
        val time = c.departureAfter?.takeIf(::validTime)?.let { if (it == "00:00") "시간 상관없이" else afterText(it) }
        val prefix = listOfNotNull(date, time).joinToString(" ")
        val goal = if (route.size == 2) "${route[0]}에서 ${route[1]}까지 열차를 찾고 싶으신 거죠?" else "열차표를 찾고 싶으신 거죠?"
        return GoalSummary(
            if (prefix.isEmpty()) goal else "$prefix, $goal",
            route + listOfNotNull(date, time),
        )
    }

    /**
     * 취소할 표를 사용자가 말한 값으로 부른다. 예: '12월 1일 오전 11시 서울에서 부산 가는'.
     * 화살표 같은 기호는 음성 안내가 읽기 어려워 쓰지 않는다. 특정한 값이 없으면 null이다.
     */
    fun ticketLabel(c: TripConditions): String? {
        val date = parseDate(c.travelDate)?.let { formatter("M월 d일").format(it) }
        val time = c.departureAfter?.takeIf { validTime(it) && it != "00:00" }?.let { value ->
            val hour = value.take(2).toInt()
            val minute = value.takeLast(2).toInt()
            "${if (hour < 12) "오전" else "오후"} ${if (hour % 12 == 0) 12 else hour % 12}시" + if (minute == 0) "" else " ${minute}분"
        }
        val from = c.departureStation?.trim()?.takeIf { it.isNotEmpty() }
        val to = c.arrivalStation?.trim()?.takeIf { it.isNotEmpty() }
        val route = when {
            from != null && to != null -> "${from}에서 $to 가는"
            to != null -> "$to 가는"
            from != null -> "${from}에서 출발하는"
            else -> null
        }
        return listOfNotNull(date, time, route).joinToString(" ").ifEmpty { null }
    }

    /** 원래 해석값을 수정하지 않고 확인 화면에 사용할 사본을 만든다. */
    fun plan(c: TripConditions): ConfirmedPlan {
        val effective = c.copy(
            departureStation = c.departureStation?.trim(),
            arrivalStation = c.arrivalStation?.trim(),
            trainType = c.trainType ?: TrainType.ALL,
            cabinClass = c.cabinClass ?: CabinClass.STANDARD,
            seatPosition = c.seatPosition ?: SeatPosition.ANY,
            seatDirection = c.seatDirection ?: SeatDirection.ANY,
        )
        val explicit = listOfNotNull(
            c.trainType?.let { PlanRow("열차", trainName(it)) },
            c.trainNumber?.let { PlanRow("열차번호", it) },
            c.cabinClass?.let { PlanRow("객실", cabinName(it)) },
            c.seatPosition?.let { PlanRow("위치", positionName(it)) },
            c.seatDirection?.let { PlanRow("방향", directionName(it)) },
        )
        val time = when (effective.departureAfter) {
            null -> "시간은 코레일톡에서 고르기"
            "00:00" -> "시간 무관"
            else -> afterText(effective.departureAfter)
        }
        val date = parseDate(effective.travelDate)?.let {
            SimpleDateFormat("M월 d일 E요일", Locale.KOREAN).apply { timeZone = korea }.format(it)
        } ?: effective.travelDate ?: "날짜는 코레일톡에서 고르기"
        val departure = if (effective.travelDate == null && effective.departureAfter == null) "코레일톡 달력에서 직접 고르기"
            else "$date · $time"
        return ConfirmedPlan(effective,
            listOfNotNull(
                PlanRow("구간", "${effective.departureStation} → ${effective.arrivalStation}"),
                PlanRow("출발", departure),
                effective.passengers?.let { p -> PlanRow("승객", listOfNotNull(
                    p.adult.takeIf { it > 0 }?.let { "어른 ${it}명" },
                    p.senior.takeIf { it > 0 }?.let { "경로 ${it}명" },
                ).joinToString(" · ")) },
            ) + explicit,
        )
    }

    fun passengerQuestion() = ConditionQuestion("passengers", "승객 수를 선택해 주세요")

    /** 말하지 않은 날짜나 시간이 있어 대상 앱 화면에서 사용자가 고를 차례다. */
    fun picksScheduleOnScreen(c: TripConditions): Boolean = c.travelDate == null || c.departureAfter == null

    /**
     * 사용자가 대상 앱 화면에서 고른 날짜·시각으로 비어 있는 필드만 채운 사본. 말한 값은 바꾸지 않는다.
     * 형식이 틀리거나 지난 날짜면 null이다. 원래 조건 객체는 수정하지 않는다.
     */
    fun withChosenSchedule(c: TripConditions, travelDate: String?, departureAfter: String?, nowMillis: Long): TripConditions? {
        val filled = c.copy(travelDate = c.travelDate ?: travelDate, departureAfter = c.departureAfter ?: departureAfter)
        if (parseDate(filled.travelDate) == null || !validTime(filled.departureAfter) ||
            filled.travelDate!! < format("yyyy-MM-dd", nowMillis)) return null
        return filled
    }

    /** 실제 조회 시점에 계산한다. 원래 날짜·시간은 그대로 둔다. */
    fun queryTime(c: TripConditions, nowMillis: Long): QueryTime? {
        val date = parseDate(c.travelDate) ?: return null
        if (!validTime(c.departureAfter) || c.travelDate!! < format("yyyy-MM-dd", nowMillis)) return null
        val parts = c.departureAfter!!.split(':').map(String::toInt)
        val calendar = Calendar.getInstance(korea).apply {
            time = date
            set(Calendar.HOUR_OF_DAY, parts[0])
            set(Calendar.MINUTE, parts[1])
        }
        val notBefore = maxOf(calendar.timeInMillis, nowMillis)
        calendar.timeInMillis = notBefore
        return QueryTime(calendar.get(Calendar.HOUR_OF_DAY), notBefore)
    }

    fun validPassengers(p: PassengerCounts): Boolean {
        val values = listOf(p.adult, p.child, p.infant, p.senior, p.severeDisability, p.mildDisability)
        return values.all { it in 0..9 } && values.sum() in 1..9 &&
            p.child == 0 && p.infant == 0 && p.severeDisability == 0 && p.mildDisability == 0
    }

    private fun validTime(value: String?): Boolean = value?.matches(Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")) == true

    /** HH:mm 하한을 "오후 12시 이후"·"오전 9시 30분 이후"로 읽는다. 첫 확인과 최종 확인이 같은 표기를 쓴다. */
    private fun afterText(value: String): String {
        val hour = value.take(2).toInt()
        val minute = value.takeLast(2).toInt()
        return "${if (hour < 12) "오전" else "오후"} ${if (hour % 12 == 0) 12 else hour % 12}시" +
            (if (minute == 0) "" else " ${minute}분") + " 이후"
    }

    private fun parseDate(value: String?): Date? {
        if (value?.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) != true) return null
        return runCatching { formatter("yyyy-MM-dd").apply { isLenient = false }.parse(value) }.getOrNull()
    }

    private fun formatter(pattern: String) = SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = korea }
    private fun format(pattern: String, time: Long) = formatter(pattern).format(Date(time))
    private fun trainName(value: TrainType) = when (value) {
        TrainType.ALL -> "전체 열차"
        TrainType.KTX -> "KTX"
        TrainType.SAEMAEUL_ITX -> "새마을 / ITX-마음"
        TrainType.MUGUNGHWA -> "무궁화호"
        TrainType.ITX_CHEONGCHUN -> "ITX-청춘"
    }
    private fun cabinName(value: CabinClass) = when (value) {
        CabinClass.ANY -> "객실 무관"
        CabinClass.STANDARD -> "일반실"
        CabinClass.SPECIAL -> "특실"
        CabinClass.SUPERIOR -> "우등실"
    }
    private fun positionName(value: SeatPosition) = when (value) {
        SeatPosition.ANY -> "위치 무관"
        SeatPosition.WINDOW -> "창측"
        SeatPosition.AISLE -> "내측"
    }
    private fun directionName(value: SeatDirection) = when (value) {
        SeatDirection.ANY -> "방향 무관"
        SeatDirection.FORWARD -> "순방향"
        SeatDirection.BACKWARD -> "역방향"
    }
}

data class QueryTime(val queryHour: Int, val notBeforeMillis: Long) {
    fun allows(departureMillis: Long): Boolean = departureMillis >= notBeforeMillis
}
