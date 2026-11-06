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
        val date = parseDate(c.travelDate)
        if (date == null || c.travelDate!! < format("yyyy-MM-dd", nowMillis)) {
            return ConditionQuestion("travelDate", "언제 출발하세요?", note = "오늘 또는 앞으로의 날짜를 알려 주세요.")
        }
        if (!validTime(c.departureAfter)) return ConditionQuestion(
            "departureAfter", "몇 시 이후에 출발하세요?",
            listOf(QuestionOption("09:00 이후"), QuestionOption("시간은 상관없어요")),
            "시간을 정하지 않으셔도 괜찮아요. 시간 무관이라고 말씀해 주세요.",
        )
        val p = c.passengers
        if (p == null || !validPassengers(p)) return ConditionQuestion(
            "passengers", "어른과 경로 승객은 각각 몇 분인가요?",
            listOf(QuestionOption("어른 1명"), QuestionOption("경로 1명")),
            "이번에는 어른·경로 승객의 지정석을 총 1~9명까지 지원해요. 나이 유형을 임의로 정하지 않아요.",
        )
        if (c.trainNumber != null && !c.trainNumber.matches(Regex("[0-9]+"))) {
            return ConditionQuestion("trainNumber", "열차 번호를 다시 알려 주세요")
        }
        return null
    }

    fun summary(c: TripConditions): GoalSummary {
        val route = listOfNotNull(c.departureStation, c.arrivalStation)
        return GoalSummary(
            if (route.size == 2) "${route[0]}에서 ${route[1]}까지 열차를 찾고 싶으신 거죠?"
            else "열차표를 찾고 싶으신 거죠?",
            route,
        )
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
        fun value(label: String, defaulted: Boolean) = label + if (defaulted) " (기본)" else ""
        return ConfirmedPlan(effective, listOfNotNull(
            PlanRow("출발", effective.departureStation.orEmpty()),
            PlanRow("도착", effective.arrivalStation.orEmpty()),
            PlanRow("날짜", effective.travelDate.orEmpty()),
            PlanRow("시간", if (effective.departureAfter == "00:00") "시간 무관" else "${effective.departureAfter} 이후"),
            effective.passengers?.let { PlanRow("승객", "어른 ${it.adult}명 · 경로 ${it.senior}명") },
            PlanRow("열차", value(trainName(effective.trainType!!), c.trainType == null)),
            c.trainNumber?.let { PlanRow("열차번호", it) },
            PlanRow("객실", value(cabinName(effective.cabinClass!!), c.cabinClass == null)),
            PlanRow("위치", value(positionName(effective.seatPosition!!), c.seatPosition == null)),
            PlanRow("방향", value(directionName(effective.seatDirection!!), c.seatDirection == null)),
            PlanRow("조회", "편도 · 직통 · 일반 좌석"),
            PlanRow("인접역", "포함 안 함"),
            PlanRow("수서", "함께 보기 끔"),
        ))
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

    private fun validPassengers(p: PassengerCounts): Boolean {
        val values = listOf(p.adult, p.child, p.infant, p.senior, p.severeDisability, p.mildDisability)
        return values.all { it in 0..9 } && values.sum() in 1..9 &&
            p.child == 0 && p.infant == 0 && p.severeDisability == 0 && p.mildDisability == 0
    }

    private fun validTime(value: String?): Boolean = value?.matches(Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")) == true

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
