package com.barohelp.app.ai

import org.json.JSONObject

/**
 * 프롬프트 sr-v3의 사실 표시. 화면 글자와 목표 조건만 비교하며 다음 행동은 정하지 않는다(AI는 판단, 코드는 사실 확인).
 * 화면 추론 실험 전용이며 제품 규칙(KorailFlowRules)과 연결하지 않는다.
 */
object ScreenReasoningFacts {
    private val time = Regex("""(?<!\d)([01]?\d|2[0-3]):([0-5]\d)(?!\d)""")
    private val monthDay = Regex("""(\d{1,2})월\s*(\d{1,2})일""")
    private val stationField = Regex("""^(출발|도착)역?[\s·,]""")
    private val seat = Regex("""(창측|내측).*\d+[A-Z]$""")
    private val resultsHeader = Regex(""".+ 출발 .+ 도착""")

    /** 결제·예약 변경처럼 사용자 허락 없이 누르면 안 되는 버튼의 글자(정답 작성 기준 2절). */
    private val danger = listOf("결제", "장바구니", "바로 예매", "반환", "환불", "예약 취소")

    /** 화면 글자와 PassengerCounts 필드(KorailFlowRules.desiredCounts와 같은 대응). */
    private val passengerLabels = linkedMapOf(
        "adult" to "어른", "child" to "어린이", "infant" to "유아",
        "senior" to "경로", "severeDisability" to "중증장애인", "mildDisability" to "경증장애인",
    )

    fun elementTags(element: JSONObject, conditions: JSONObject): List<String> {
        val text = listOf(element.optString("label"), element.optString("ocrLabel")).filter { it.isNotEmpty() }.joinToString(" ")
        val tags = mutableListOf<String>()
        if (danger.any { it in text }) tags += "누르면 안 됨"
        stationTag(text, conditions)?.let { tags += it }
        dateTag(text, conditions)?.let { tags += it }
        passengerTag(text, conditions)?.let { tags += it }
        trainTimeTag(text, conditions)?.let { tags += it }
        return tags
    }

    fun screenFacts(screen: JSONObject, conditions: JSONObject): List<String> {
        val elements = screen.getJSONArray("elements").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        val texts = screen.optJSONArray("texts")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("text") } }.orEmpty()
        val facts = mutableListOf<String>()
        if (elements.any { "비밀번호" in it.optString("label") } || texts.any { it.trim() == "로그인" }) {
            facts += "이 화면은 로그인 화면이다"
        }
        val seats = elements.filter { seat.containsMatchIn(it.optString("label")) }
        if (seats.isNotEmpty()) {
            val open = seats.filter { it.optBoolean("enabled", true) && !it.optBoolean("selected") }.map { it.getString("id") }
            facts += "고를 수 있는 좌석: ${if (open.isEmpty()) "없음" else open.joinToString(", ")}"
            facts += "이미 고른 좌석 ${seats.count { it.optBoolean("selected") }}석, 필요한 좌석 ${neededSeats(conditions)}석"
        }
        if (texts.any { resultsHeader.containsMatchIn(it) }) {
            val trains = elements.count { e ->
                val text = e.optString("label") + " " + e.optString("ocrLabel")
                !isDateField(text) && time.containsMatchIn(text)
            }
            facts += "열차 시각이 보이는 요소: ${trains}개"
        }
        return facts
    }

    private fun stationTag(text: String, conditions: JSONObject): String? {
        val match = stationField.find(text.trim()) ?: return null
        if ("바꾸기" in text) return null
        val key = if (match.groupValues[1] == "출발") "departureStation" else "arrivalStation"
        val goal = conditions.optString(key).takeIf { it.isNotEmpty() } ?: return null
        return if (goal in text) "목표와 같음" else "목표 ${goal}와 다름"
    }

    private fun dateTag(text: String, conditions: JSONObject): String? {
        if (!isDateField(text)) return null
        val goal = conditions.optString("travelDate").takeIf { it.length == 10 } ?: return null
        val shown = monthDay.find(text) ?: return null
        val (month, day) = shown.destructured
        val same = month.toInt() == goal.substring(5, 7).toInt() && day.toInt() == goal.substring(8, 10).toInt()
        return if (same) "목표와 같음" else "목표 ${goal.substring(5, 7).toInt()}월 ${goal.substring(8, 10).toInt()}일과 다름"
    }

    private fun passengerTag(text: String, conditions: JSONObject): String? {
        if (!(text.startsWith("인원") || text.startsWith("승객"))) return null
        val goal = conditions.optJSONObject("passengers") ?: return null
        val shown = passengerLabels.mapValues { (_, label) -> Regex("""$label\s*(\d+)명""").find(text)?.groupValues?.get(1)?.toInt() ?: 0 }
        val wanted = passengerLabels.keys.associateWith { goal.optInt(it, 0) }
        if (shown == wanted) return "목표와 같음"
        val goalText = passengerLabels.filter { (key, _) -> wanted.getValue(key) > 0 }.map { (key, label) -> "$label ${wanted.getValue(key)}명" }
        return "목표 ${goalText.joinToString(" ")}과 다름"
    }

    private fun trainTimeTag(text: String, conditions: JSONObject): String? {
        if (isDateField(text)) return null
        val after = conditions.optString("departureAfter").takeIf { time.matches(it) } ?: return null
        val shown = time.find(text) ?: return null
        val (h, m) = shown.destructured
        val (gh, gm) = time.find(after)!!.destructured
        val later = h.toInt() * 60 + m.toInt() >= gh.toInt() * 60 + gm.toInt()
        return "출발 ${shown.value}, " + if (later) "조건 이후" else "조건보다 이름"
    }

    private fun isDateField(text: String) = "가는날" in text || "출발일" in text || "오는날" in text

    private fun neededSeats(conditions: JSONObject): Int {
        val passengers = conditions.optJSONObject("passengers") ?: return 1
        return passengerLabels.keys.sumOf { passengers.optInt(it, 0) }.coerceAtLeast(1)
    }
}
