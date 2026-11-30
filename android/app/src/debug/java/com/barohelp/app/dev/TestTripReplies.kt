package com.barohelp.app.dev

import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationRequest
import com.barohelp.app.engine.TripTask
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * 개발 흐름용 응답표. 고정 구간·날짜와 명시된 답변만 재현하며 자연어 파서가 아니다.
 * 첫 요청에 [NO_DATE] 표식이 있으면 날짜를 비워 대상 앱 화면에서 고르는 흐름을 재현한다.
 */
object TestTripReplies {
    /** 날짜 미정 재현용 표식. adb 입력을 위해 영문 표식도 받는다. */
    val NO_DATE = listOf("날짜 미정", "nodate")

    fun next(request: TripInterpretationRequest): TripInterpretation {
        val taskText = request.userText.filterNot(Char::isWhitespace)
        val previous = request.currentInterpretation
        // 결제 여부 질문에 말로 답한 경우. 앞서 말한 표 정보는 유지한다.
        if (request.answeringField == "task" && previous?.task == TripTask.CANCEL_TICKET) {
            when (taskText) {
                "아직안했어요", "결제안했어요" -> return previous.copy(task = TripTask.CANCEL_RESERVATION)
                "결제했어요" -> return previous.copy(task = TripTask.RETURN_TICKET)
            }
        }
        when (taskText) {
            "내표보여줘" -> return TripInterpretation(TripConditions(), task = TripTask.CHECK_TICKETS)
            "결제한승차권을반환하고싶어요", "결제한승차권을환불하고싶어요" ->
                return TripInterpretation(TripConditions(), task = TripTask.RETURN_TICKET)
            "결제전예약을취소해줘", "아직결제안한기차예약취소해줘", "예매말고아직결제안한예약을취소해줘" ->
                return TripInterpretation(TripConditions(), task = TripTask.CANCEL_RESERVATION)
            "표취소해줘", "예약취소해줘", "방금예약한거취소해줘" -> return TripInterpretation(TripConditions(), task = TripTask.CANCEL_TICKET)
            "내일11시부산가는표취소해줘" -> return TripInterpretation(
                TripConditions(arrivalStation = "부산", travelDate = fixtureDate(request, 1), departureAfter = "11:00"),
                task = TripTask.CANCEL_TICKET,
            )
            "표좀봐줘" -> return TripInterpretation(TripConditions(), task = null)
        }
        if (previous?.task != TripTask.BOOK) {
            val picksDateOnScreen = NO_DATE.any { request.userText.contains(it) }
            if (!picksDateOnScreen && taskText !in BOOKING_EXAMPLES) return TripInterpretation(TripConditions(), task = null)
            return TripInterpretation(TripConditions(
                departureStation = "서울",
                arrivalStation = "부산",
                travelDate = if (picksDateOnScreen) null else fixtureDate(request, 1),
            ))
        }
        val c = previous.conditions
        val text = request.userText
        val changed = when (request.answeringField) {
            "departureAfter" -> when (text) {
                "09:00 이후" -> c.copy(departureAfter = "09:00")
                "시간은 상관없어요" -> c.copy(departureAfter = "00:00")
                else -> null
            }
            "travelDate" -> when (text) {
                "내일" -> c.copy(travelDate = fixtureDate(request, 1))
                "모레" -> c.copy(travelDate = fixtureDate(request, 2))
                else -> null
            }
            "passengers" -> when (text) {
                "어른 1명" -> c.copy(passengers = PassengerCounts(adult = 1))
                "어른 2명" -> c.copy(passengers = PassengerCounts(adult = 2))
                "경로 1명" -> c.copy(passengers = PassengerCounts(senior = 1))
                else -> null
            }
            null -> when (text) {
                "시간은 상관없어요" -> c.copy(departureAfter = "00:00")
                "도착역은 대전" -> c.copy(arrivalStation = "대전")
                else -> null
            }
            else -> null
        }
        return if (changed != null) previous.copy(conditions = changed)
        else previous.copy(unresolved = previous.unresolved + "개발용 응답표에 없는 답변: $text")
    }

    private val BOOKING_EXAMPLES = setOf(
        "부산표", "부산표찾아줘", "부산가는표찾아줘", "서울에서부산으로가는12시열차", "busan",
    )

    private fun fixtureDate(request: TripInterpretationRequest, days: Int): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("Asia/Seoul")
        }
        val calendar = Calendar.getInstance(formatter.timeZone).apply {
            time = formatter.parse(request.referenceDateTime.take(10))!!
            add(Calendar.DATE, days)
        }
        return formatter.format(calendar.time)
    }
}
