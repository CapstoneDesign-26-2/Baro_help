package com.barohelp.app.ai

import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation

/** VIA는 경유·환승역('대전 거쳐서', '동대구에서 환승')이다. 출발역·도착역이 될 수 없다. */
internal enum class StationRole { DEPARTURE, ARRIVAL, VIA }

/** 발화에서 찾은 역 이름(띄어쓰기를 뗀 말한 그대로)과 바로 뒤 표지로 정한 역할. 표지가 없으면 역할은 null. */
internal data class StationMention(val name: String, val role: StationRole?)

private val SPACES = Regex("""\s+""")

/**
 * 발화에서 찾을 역 이름. 괄호 표기는 괄호를 뗀 이름으로 찾고('김천구미'),
 * 괄호 앞 이름이 따로 있는 역이 아니면 그 이름으로도 찾는다('진부').
 */
private val SPOKEN_STATION_NAMES: List<String> by lazy {
    KorailStations.names.flatMap { name ->
        val base = name.substringBefore('(')
        if (base == name) listOf(name)
        else listOfNotNull(name.replace("(", "").replace(")", ""), base.takeIf { it !in KorailStations.names })
    }.distinct().sortedByDescending { it.length }
}

/**
 * 역 이름 앞은 한글이 아니어야 하고(낱말 중간 제외), 뒤에는 공백·끝·한글이 아닌 글자나 역 이름 뒤에 오는 말만 허용한다.
 * 음성 인식이 역 이름 사이에 넣은 공백('대 전')도 받는다. 뒤 글자가 맞지 않으면 더 짧은 이름으로 다시 찾는다('부산 진주'는 부산진이 아니라 부산).
 */
private val STATION_MENTION: Regex by lazy {
    val names = SPOKEN_STATION_NAMES.joinToString("|") { it.toList().joinToString("""\s*""") }
    Regex(
        """(?<![가-힣])(?:$names)""" +
            """(?=$|[^가-힣]|역|에|서|로|으로|까지|행|가|갈|갑|을|를|은|는|이|도|발|출|쪽|방|부터|하고|랑|와|과|요|만|내|올)""",
    )
}

private val STATION_SUFFIX = Regex("""^\s*역""")
private val VIA_MARK = Regex("""^\s*(?:에서|을|를)?\s*(?:거쳐|경유|들러|들렀|들렸|환승(?!\s*(?:없|안\s|말|하지))|갈아타(?!지)|갈아탈|갈아탄)""")
private val DEPARTURE_MARK = Regex("""^(?:서(?![가-힣])|발(?![가-힣])|\s*에서|\s*출발|\s*부터)""")
private val ARRIVAL_MARK = Regex(
    """^(?:으로|로|까지|행|\s*쪽|\s*방면|\s*가(?:는|요|려|야|고|겠|서|자)|\s+가|\s*갈|\s*갑|""" +
        """\s*에\s*(?:가|갈|갑|도착|내려|올라)|\s*도착|\s*내려|\s*올라)""",
)
private val OBJECT_MARK = Regex("""^[을를]""")
private val LEAVE_VERB = Regex("""출발|떠나""")
private val GO_VERB = Regex("""가|갈|갑|도착|내려|올라""")

/** 출발·도착 칸을 직접 가리키는 말. 이런 문장은 역 뒤 표지보다 이 말을 따라야 하므로 역할을 바꾸지 않는다('출발역은 수원으로'). */
private val FIELD_WORD = Regex("""출발역|도착역|출발지|도착지|목적지""")

/** 역 이름 바로 뒤(다음 역 이름 전까지)의 말로 역할을 정한다. '을/를'은 뒤 동사로 가린다('천안아산역을 … 가야 해'). */
private fun stationRole(after: String): StationRole? {
    val rest = after.replaceFirst(STATION_SUFFIX, "")
    return when {
        VIA_MARK.containsMatchIn(rest) -> StationRole.VIA
        DEPARTURE_MARK.containsMatchIn(rest) -> StationRole.DEPARTURE
        ARRIVAL_MARK.containsMatchIn(rest) -> StationRole.ARRIVAL
        OBJECT_MARK.containsMatchIn(rest) -> when {
            LEAVE_VERB.containsMatchIn(rest) -> StationRole.DEPARTURE
            GO_VERB.containsMatchIn(rest) -> StationRole.ARRIVAL
            else -> null
        }
        else -> null
    }
}

/** 발화에 나온 역 이름을 나온 순서대로 찾는다. */
internal fun stationMentions(userText: String): List<StationMention> {
    val matches = STATION_MENTION.findAll(userText).toList()
    return matches.mapIndexed { i, m ->
        val end = matches.getOrNull(i + 1)?.range?.first ?: userText.length
        StationMention(m.value.replace(SPACES, ""), stationRole(userText.substring(m.range.last + 1, end)))
    }
}

/** 비교용 역 이름. 띄어쓰기·괄호와 끝의 '역'을 뗀다. */
private fun stationKey(name: String) = name.replace(SPACES, "").replace("(", "").replace(")", "").removeSuffix("역")

/**
 * 해석의 출발역·도착역을 발화에 나온 역 이름으로 확인한다. 이번 요청에서 새로 나온 값만 본다.
 * - 이름: 발화의 역 이름과 같으면 그대로 둔다. 발화의 역 이름 하나와 한쪽이 다른 쪽을 포함하면 말한 이름으로 바꾼다(천안→천안아산, 여수→여수엑스포).
 *   역 자리에 날짜 낱말이 나왔으면 이전 값으로 되돌린다('내일'). 발화에서 찾지 못한 이름은 목록에 없는 역일 수 있어 그대로 둔다.
 * - 경유: '거쳐서'·'경유'·'환승' 등이 붙은 역으로만 말한 이름은 출발·도착 칸에 두지 않고 이전 값으로 되돌린다.
 * - 역할: 역 바로 뒤 표지('에서'·'로'·'가는' 등)가 모델이 넣은 칸과 반대이면 반대 칸으로 옮긴다.
 *   앱이 역을 질문한 답이거나 '출발역·도착역'을 직접 말한 문장은 바꾸지 않는다.
 * - 빈 칸: 그 역할의 표지가 붙은 역이 하나뿐이고 다른 칸에 쓰이지 않았으면 채운다('구례구 쪽으로').
 * org.json을 쓰지 않아 JVM 단위 테스트에서 검사한다.
 */
internal fun checkStations(
    userText: String,
    previous: TripConditions?,
    interpretation: TripInterpretation,
    answeringField: String? = null,
): TripInterpretation {
    val mentions = stationMentions(userText)
    val prevDep = previous?.departureStation
    val prevArr = previous?.arrivalStation
    fun grounded(value: String?, before: String?): String? {
        if (value == null || value == before) return value
        val key = stationKey(value)
        if (mentions.any { it.name == key }) return value
        val related = mentions.map { it.name }.distinct().filter { it.contains(key) || key.contains(it) }
        if (related.size == 1) return related[0]
        if (DATE_MENTION.matches(key)) return before
        return value
    }
    val c = interpretation.conditions
    var dep = grounded(c.departureStation, prevDep)
    var arr = grounded(c.arrivalStation, prevArr)
    // 경유·환승역으로만 말한 역은 출발·도착 칸에 두지 않는다. 빈 칸은 아래에서 표지가 붙은 다른 역으로 채울 수 있다.
    fun viaOnly(value: String?) = value != null && mentions.filter { it.name == stationKey(value) }.let { m -> m.isNotEmpty() && m.all { it.role == StationRole.VIA } }
    if (dep != prevDep && viaOnly(dep)) dep = prevDep
    if (arr != prevArr && viaOnly(arr)) arr = prevArr

    val roleFixable = answeringField != "departureStation" && answeringField != "arrivalStation" && !FIELD_WORD.containsMatchIn(userText)
    if (roleFixable) {
        fun role(value: String?) = value?.let { v -> mentions.filter { it.name == stationKey(v) }.map { it.role }.distinct().singleOrNull() }
        val depRole = if (dep != prevDep) role(dep) else null
        val arrRole = if (arr != prevArr) role(arr) else null
        val sameStation = dep != null && arr != null && stationKey(dep!!) == stationKey(arr!!)
        when {
            sameStation && dep != prevDep && arr != prevArr -> when (depRole) {
                StationRole.ARRIVAL -> dep = prevDep
                StationRole.DEPARTURE -> arr = prevArr
                StationRole.VIA, null -> Unit
            }
            depRole == StationRole.ARRIVAL && arrRole == StationRole.DEPARTURE -> { val t = dep; dep = arr; arr = t }
            depRole == StationRole.ARRIVAL && arr == null -> { arr = dep; dep = prevDep }
            arrRole == StationRole.DEPARTURE && dep == null -> { dep = arr; arr = prevArr }
        }
        fun unused(role: StationRole) = mentions
            .filter { m -> m.role == role && listOfNotNull(dep, arr).none { stationKey(it) == m.name } }
            .map { it.name }.distinct().singleOrNull()
        if (dep == null) dep = unused(StationRole.DEPARTURE)
        if (arr == null) arr = unused(StationRole.ARRIVAL)
    }
    if (dep == c.departureStation && arr == c.arrivalStation) return interpretation
    return interpretation.copy(conditions = c.copy(departureStation = dep, arrivalStation = arr))
}
