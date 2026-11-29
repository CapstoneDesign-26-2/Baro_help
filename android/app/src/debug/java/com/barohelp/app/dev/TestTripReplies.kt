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
        when (request.userText) {
            "내 표 보여줘" -> return TripInterpretation(TripConditions(), task = TripTask.CHECK_TICKETS)
            "결제한 승차권을 반환하고 싶어요", "결제한 승차권을 환불하고 싶어요" ->
                return TripInterpretation(TripConditions(), task = TripTask.RETURN_TICKET)
            "결제 전 예약을 취소해 줘", "아직 결제 안 한 기차 예약 취소해 줘", "예매 말고 아직 결제 안 한 예약을 취소해 줘" ->
                return TripInterpretation(TripConditions(), task = TripTask.CANCEL_RESERVATION)
            "표 좀 봐줘", "표 취소해 줘" -> return TripInterpretation(TripConditions(), task = null)
        }
        val previous = request.currentInterpretation ?: return TripInterpretation(
            TripConditions(departureStation = "서울", arrivalStation = "부산",
                travelDate = if (NO_DATE.any { request.userText.contains(it) }) null else fixtureDate(request, 1)),
        )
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
