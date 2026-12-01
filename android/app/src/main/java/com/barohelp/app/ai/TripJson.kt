package com.barohelp.app.ai

import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.SeatPosition
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationRequest
import java.util.Calendar
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/** 계약 자료형과 모델 입출력 JSON 사이의 변환. 형식에 맞지 않는 값은 확정하지 않고 null로 둔다. */
internal object TripJson {

    /** 출발 시각 질문에 대한 고정 선택지 문구만 확정한다. 그 외 문구는 모델로 보낸다. */
    fun fixedTimeAnswer(request: TripInterpretationRequest): TripInterpretation? {
        if (request.answeringField != "departureAfter") return null
        val previous = request.currentInterpretation ?: return null
        val time = when (request.userText) {
            "09:00 이후" -> "09:00"
            "시간은 상관없어요" -> "00:00"
            else -> null
        } ?: return null
        return previous.copy(conditions = previous.conditions.copy(departureAfter = time))
    }

    private val PASSENGER_KEYS = listOf("adult", "child", "infant", "senior", "severeDisability", "mildDisability")
    private val CONDITION_KEYS = listOf(
        "departureStation", "arrivalStation", "travelDate", "departureAfter", "passengers",
        "trainType", "trainNumber", "cabinClass", "seatPosition", "seatDirection",
    )

    /**
     * 평가 세트(TripEvalSet)로 비교해 고른 프롬프트. 비교 결과는 reference/ai-engine-tradeoffs.md.
     * 멀티턴 입력(이전 해석·날짜표 포함)과 출력이 [GemmaTripInterpreter.MAX_TOKENS] 안에 들어가야 하므로 늘릴 때는 한도 여유를 다시 잰다.
     */
    val systemInstruction = """
        너는 한국어 기차 예매 요청을 JSON 하나로 바꾸는 변환기다. JSON 외의 글은 쓰지 않는다.

        가장 중요한 규칙: 사용자가 이번 발화에서 말한 조건의 키만 쓴다. 말하지 않은 키는 쓰지 않는다. 오늘 날짜, ALL, ANY, 어른 같은 기본값을 스스로 채우지 않는다.
        두 번째로 중요한 규칙: '경로'는 어른이 아니라 senior다. '경로 한 명'은 senior 1이다. 인원 수만 말하고 어른·경로 같은 유형을 말하지 않으면 passengers를 쓰지 않는다.

        필드 규칙:
        - departureStation(출발역), arrivalStation(도착역): 'X에서', 'X서', 'X 출발'의 X는 출발역. 'X 가는', 'X로', 'X까지', 'X 가요'의 X는 도착역. 역 이름에서 띄어쓰기와 '역', '서', '에서'를 뗀다('서울 역'→서울, '부 산'→부산, '부산서'→부산).
        - travelDate(YYYY-MM-DD): 날짜를 말했을 때만 쓴다. 오늘·내일·모레·요일은 입력의 날짜표에서 그대로 고른다.
        - departureAfter(HH:mm): 출발 시각 하한. 'N시 이후', '12시 열차'처럼 시각을 말하면 쓴다. 오후 2시→14:00, 3시→15:00, 9시 반→09:30. '시간 상관없어', '아무 때나'만 00:00. '오후쯤', 'N시 전에', 'N시쯤'은 쓰지 않고 그 표현을 unresolved에 넣는다.
        - passengers: 유형이 분명할 때만 말한 유형의 인원을 쓴다. 어른·성인→adult, 경로·노인·어르신·할머니·할아버지·만 65세 이상→senior, 어린이·아이→child, 유아→infant, 중증 장애→severeDisability, 경증 장애→mildDisability. '두 명', '둘이요', '혼자'처럼 유형을 모르면 passengers를 쓰지 않고 그 표현을 unresolved에 넣는다.
        - trainType: KTX, SAEMAEUL_ITX(새마을·ITX-마음), MUGUNGHWA(무궁화), ITX_CHEONGCHUN(ITX-청춘). '기차 종류 아무거나'처럼 열차 종류가 상관없다고 말했을 때만 ALL.
        - trainNumber: 'N번 열차'처럼 열차 번호를 말했을 때만 문자열로 쓴다. 호차 번호는 열차 번호가 아니다.
        - cabinClass: STANDARD(일반실), SPECIAL(특실), SUPERIOR(우등실), ANY(객실 상관없음).
        - seatPosition: WINDOW(창가·창측), AISLE(통로·내측), ANY(창가든 통로든 상관없음). seatDirection: FORWARD(순방향), BACKWARD(역방향), ANY.
        - '상관없다'는 그 말이 가리키는 필드에만 적용한다.
        - unresolved: 위 필드로 표현할 수 없는 조건의 원문 표현 목록. 환승, 유아동반석, 'N호차 N석' 같은 특정 좌석, 'N시 전에', '오후쯤', 유형을 모르는 인원. 없으면 [].

        이전 해석이 있을 때:
        - 이번 발화가 말하거나 바꾼 키만 쓴다. 이전 해석의 다른 값은 앱이 그대로 유지한다.
        - '앱이 질문한 항목'이 있으면 이번 발화는 그 항목에 대한 답이다.
        - unresolved는 이전 unresolved에서 이번 발화로 해소한 것만 빼고 모두 쓴다.

        출력 형식(코드블록 없이): {"conditions":{말한 키만},"unresolved":[]}

        예시(날짜표의 내일이 2026-11-11, 모레가 2026-11-12라고 가정):
        발화: 수원에서 목포 가는 표, 경로 두 명
        {"conditions":{"departureStation":"수원","arrivalStation":"목포","passengers":{"senior":2}},"unresolved":[]}
        발화: 목포 가는 기차표 끊어줘
        {"conditions":{"arrivalStation":"목포"},"unresolved":[]}
        발화: 모레 익산에서 수서, 경로 한 명
        {"conditions":{"departureStation":"익산","arrivalStation":"수서","travelDate":"2026-11-12","passengers":{"senior":1}},"unresolved":[]}
        발화: 두 명이요 광주송정서 용산, 오후 3시 전에
        {"conditions":{"departureStation":"광주송정","arrivalStation":"용산"},"unresolved":["두 명","오후 3시 전에"]}
        이전 해석: {"conditions":{"arrivalStation":"강릉","travelDate":"2026-11-11"},"unresolved":[]}
        앱이 질문한 항목: departureStation
        발화: 청량리역이요
        {"conditions":{"departureStation":"청량리"},"unresolved":[]}
    """.trimIndent()

    /** 모델이 반드시 모든 키를 출력하도록 하는 응답 스키마. */
    val responseSchema: String = JSONObject().apply {
        val nullableString = JSONObject().put("type", JSONArray(listOf("string", "null")))
        fun nullableEnum(values: List<String>) =
            JSONObject().put("type", JSONArray(listOf("string", "null"))).put("enum", JSONArray(values + listOf(null)))
        val passengerProps = JSONObject()
        PASSENGER_KEYS.forEach { passengerProps.put(it, JSONObject().put("type", "integer")) }
        val conditionsProps = JSONObject()
            .put("departureStation", nullableString)
            .put("arrivalStation", nullableString)
            .put("travelDate", nullableString)
            .put("departureAfter", nullableString)
            .put(
                "passengers",
                JSONObject().put("type", JSONArray(listOf("object", "null")))
                    .put("properties", passengerProps)
                    .put("required", JSONArray(PASSENGER_KEYS)),
            )
            .put("trainType", nullableEnum(TrainType.entries.map { it.name }))
            .put("trainNumber", nullableString)
            .put("cabinClass", nullableEnum(CabinClass.entries.map { it.name }))
            .put("seatPosition", nullableEnum(SeatPosition.entries.map { it.name }))
            .put("seatDirection", nullableEnum(SeatDirection.entries.map { it.name }))
        put("type", "object")
        put(
            "properties",
            JSONObject()
                .put("conditions", JSONObject().put("type", "object").put("properties", conditionsProps).put("required", JSONArray(CONDITION_KEYS)))
                .put("unresolved", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string"))),
        )
        put("required", JSONArray(listOf("conditions", "unresolved")))
    }.toString()

    fun userMessage(request: TripInterpretationRequest): String = buildString {
        appendLine("기준 시각: ${request.referenceDateTime}")
        dateGuide(request.referenceDateTime)?.let { appendLine("날짜표: $it") }
        request.currentInterpretation?.let {
            appendLine("이전 해석: ${toJson(it, omitNull = true)}")
            appendLine("지시: 이번 발화가 말하거나 바꾼 키만 출력한다. 이전 해석의 다른 값은 앱이 유지한다.")
        }
        request.answeringField?.let { appendLine("앱이 질문한 항목: $it") }
        append("사용자 발화: ${request.userText}")
    }

    /** [omitNull]이면 값이 없는 조건 키를 빼서 모델 입력을 줄인다(토큰 한도 [GemmaTripInterpreter.MAX_TOKENS]). */
    fun toJson(interpretation: TripInterpretation, omitNull: Boolean = false): String {
        val c = interpretation.conditions
        val conditions = JSONObject()
        fun put(key: String, value: Any?) {
            if (value != null) conditions.put(key, value) else if (!omitNull) conditions.put(key, JSONObject.NULL)
        }
        put("departureStation", c.departureStation)
        put("arrivalStation", c.arrivalStation)
        put("travelDate", c.travelDate)
        put("departureAfter", c.departureAfter)
        put("passengers", c.passengers?.let(::passengersJson))
        put("trainType", c.trainType?.name)
        put("trainNumber", c.trainNumber)
        put("cabinClass", c.cabinClass?.name)
        put("seatPosition", c.seatPosition?.name)
        put("seatDirection", c.seatDirection?.name)
        return JSONObject()
            .put("conditions", conditions)
            .put("unresolved", JSONArray(interpretation.unresolved))
            .toString()
    }

    /** 모델 출력에서 JSON 객체를 꺼내 계약 자료형으로 바꾼다. JSON이 아니면 null. */
    fun parse(output: String): TripInterpretation? {
        val start = output.indexOf('{')
        val end = output.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val body = output.substring(start, end + 1)
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: runCatching { JSONObject(repair(body)) }.getOrNull()
            ?: return null
        // 스키마 강제 없이 조건을 최상위에 낸 경우도 받아들인다. conditions가 있어도 그 밖에 쓴 조건 키를 함께 받는다.
        val c = root.optJSONObject("conditions")?.also { inner ->
            CONDITION_KEYS.filter { root.has(it) && !inner.has(it) }.forEach { inner.put(it, root.get(it)) }
        } ?: root
        val unresolved = when (val u = root.opt("unresolved")) {
            is JSONArray -> (0 until u.length()).mapNotNull { u.optString(it).trim().takeIf(String::isNotEmpty) }
            is String -> listOfNotNull(u.trim().takeIf { it.isNotEmpty() && it != "null" })
            else -> emptyList()
        }
        val conditions = TripConditions(
            departureStation = c.text("departureStation"),
            arrivalStation = c.text("arrivalStation"),
            travelDate = c.text("travelDate")?.takeIf { DATE.matches(it) },
            // 모델이 초까지 붙여 내는 경우(12:00:00)가 있어 초는 떼고 받는다.
            departureAfter = c.text("departureAfter")?.takeIf { TIME.matches(it) }?.take(5),
            passengers = c.optJSONObject("passengers")?.let(::passengers),
            trainType = c.enumValue<TrainType>("trainType"),
            trainNumber = c.text("trainNumber"),
            cabinClass = c.enumValue<CabinClass>("cabinClass"),
            seatPosition = c.enumValue<SeatPosition>("seatPosition"),
            seatDirection = c.enumValue<SeatDirection>("seatDirection"),
        )
        val invalidSelections = listOfNotNull(
            c.text("trainType")?.takeIf { conditions.trainType == null }?.let { "열차 종류" },
            c.text("cabinClass")?.takeIf { conditions.cabinClass == null }?.let { "객실 등급" },
            c.text("seatPosition")?.takeIf { conditions.seatPosition == null }?.let { "좌석 위치" },
            c.text("seatDirection")?.takeIf { conditions.seatDirection == null }?.let { "좌석 방향" },
        )
        return TripInterpretation(conditions, unresolved + invalidSelections)
    }

    /**
     * 모델이 요일·상대 날짜 계산을 자주 틀려 기준 날짜로 미리 계산한 표를 준다.
     * 주는 월요일 시작. 기준 시각의 날짜 부분(현지 날짜)만 쓰며 형식이 다르면 null.
     */
    fun dateGuide(referenceDateTime: String): String? {
        val cal = referenceCalendar(referenceDateTime) ?: return null
        fun fmt(c: Calendar) = "%04d-%02d-%02d(%s)".format(
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
            WEEKDAYS[c.get(Calendar.DAY_OF_WEEK) - 1],
        )
        fun plus(days: Int) = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, days) }
        val parts = mutableListOf("오늘 ${fmt(cal)}", "내일 ${fmt(plus(1))}", "모레 ${fmt(plus(2))}")
        // 월=0 … 일=6
        val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
        for (i in dow + 1..6) parts += "이번 주 ${WEEKDAYS[(i + 1) % 7]}요일 ${fmt(plus(i - dow))}"
        for (i in 0..6) parts += "다음 주 ${WEEKDAYS[(i + 1) % 7]}요일 ${fmt(plus(7 - dow + i))}"
        return parts.joinToString(", ")
    }

    private val WEEKDAYS = listOf("일", "월", "화", "수", "목", "금", "토")

    /** 스키마 강제 없이 자주 나오는 형식 오류(따옴표 없는 시각, 끝 쉼표)만 고친다. */
    private fun repair(body: String): String = body
        .replace(BARE_TIME, ": \"$1\"")
        .replace(TRAILING_COMMA, "$1")

    private fun passengersJson(p: PassengerCounts) = JSONObject()
        .put("adult", p.adult).put("child", p.child).put("infant", p.infant)
        .put("senior", p.senior).put("severeDisability", p.severeDisability).put("mildDisability", p.mildDisability)

    private fun passengers(o: JSONObject): PassengerCounts? {
        val counts = PASSENGER_KEYS.map { key ->
            if (!o.has(key)) 0 else {
                val value = o.opt(key)
                if (value !is Number || !INTEGER.matches(value.toString())) return null
                value.toString().toIntOrNull() ?: return null
            }
        }
        // 음수·잘못된 형식, 또는 모두 0(미언급을 0으로 채운 경우)은 확정하지 않는다.
        if (counts.any { it < 0 } || counts.all { it == 0 }) return null
        return PassengerCounts(counts[0], counts[1], counts[2], counts[3], counts[4], counts[5])
    }

    private fun JSONObject.text(key: String): String? =
        if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }

    private inline fun <reified E : Enum<E>> JSONObject.enumValue(key: String): E? =
        text(key)?.let { value -> enumValues<E>().firstOrNull { it.name == value } }

    private val BARE_TIME = Regex(""":\s*(\d{1,2}:\d{2})(?=\s*[,}])""")
    private val TRAILING_COMMA = Regex(""",\s*([}\]])""")
    private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")
    private val TIME = Regex("""([01]\d|2[0-3]):[0-5]\d(:[0-5]\d)?""")
    private val INTEGER = Regex("""-?\d+""")
}

/** 기준 시각의 날짜 부분(현지 날짜)만 쓰는 달력. 형식이 다르면 null. 날짜표와 날짜 확인이 같은 기준을 쓴다. */
internal fun referenceCalendar(referenceDateTime: String): Calendar? {
    val m = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(referenceDateTime) ?: return null
    val (y, mo, d) = m.destructured
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear(); set(y.toInt(), mo.toInt() - 1, d.toInt())
    }
}

/**
 * 날짜를 말했다고 볼 표현. 숫자 없이 붙은 '일'(일반실 등)은 제외한다.
 * '낼'·'금일'·'명일'은 앞 글자가 한글이면 제외한다(보낼, 지금일 등).
 */
internal val DATE_MENTION = Regex(
    """오늘|(?<![가-힣])금일|내일|(?<![가-힣])낼|(?<![가-힣])명일|모레|(?<![가-힣])모래(?=$|[^가-힣]|요|로|에|날|가|는|부터|까지|출발)|글피|이번\s*주|다음\s*주|담주|주말|[월화수목금토일]요일|\d{1,2}\s*월|\d{1,2}\s*일|\d{1,2}/\d{1,2}|\d{4}-\d{1,2}-\d{1,2}""",
)

/** 기준 날짜에서 바로 계산할 수 있는 상대 날짜 단어와 더할 날 수. '모래'는 음성 인식이 '모레'를 잘못 적은 것으로 본다. */
private val RELATIVE_DAYS = listOf("오늘" to 0, "금일" to 0, "내일" to 1, "낼" to 1, "명일" to 1, "모레" to 2, "모래" to 2, "글피" to 3)

/** 바꿔 말하기에서 버린 쪽('모레 말고'). 이 부분을 지운 나머지로 날짜를 정한다. */
private val DATE_DROPPED = Regex("""(?:${DATE_MENTION.pattern})(?:\s*(?:은|는|이|가|로|으로))?\s*말고""")

/** 요일 표현. 그룹: 1 주 수식어(이번·다음·다다음 등), 2 요일. */
private val WEEKDAY_DATE = Regex("""(?:(이번|다다음|다담|다음|담|저번|지난)\s*주\s*)?([월화수목금토일])요일""")
private val WEEKDAY_INDEX = mapOf('월' to 0, '화' to 1, '수' to 2, '목' to 3, '금' to 4, '토' to 5, '일' to 6)

/**
 * 숫자로 말한 날짜('22일', '12월 3일'). '3일 뒤'·'2일간'·'3일 전에'처럼 기간이면 날짜로 보지 않는다.
 * 기간 낱말은 뒤에 다른 한글이 이어지지 않을 때만 본다('10일 전주에서'의 전주역, '12일 후포'를 기간으로 오인하지 않음, 2026-11-23 SM-X520).
 */
private val NUMBERED_DATE = Regex("""(?<!\d)(?:(\d{1,2})\s*월\s*)?(\d{1,2})\s*일(?!\s*(?:뒤|후|간|동안|전|째)(?:에|부터|까지|으로|로|이)?(?![가-힣]))""")

/** 달을 상대로 말한 표현('다음 달 5일'). 있으면 숫자 날짜를 계산하지 않고 모델 값을 따른다. */
private val RELATIVE_MONTH = Regex("""(?:다음|담|이번|지난|저번)\s*달|이달""")

/**
 * 해석의 날짜를 발화 근거로 확인한다.
 * 발화에 날짜 표현이 없는데 이전과 다른 날짜가 나왔으면 이전 값(단일 요청이면 null)으로 되돌린다. 말하지 않은 날짜를 오늘로 채우는 경우를 막는다.
 * 날짜 표현이 상대 날짜 단어 하나뿐이면(예: '내일이요') 기준 날짜로 계산한 값으로 확정한다.
 * 날짜 표현이 숫자 날짜 하나뿐이면('22일', '12월 3일') 기준 날짜 이후의 가장 가까운 그 날짜로 확정한다. 모델이 날짜를 빠뜨려도 채운다(2026-11-22 SM-X520에서 '22일'을 빠뜨림).
 * 'A 말고 B'로 바꿔 말하면 A를 지우고 B로 정한다. 요일 표현 하나뿐이면('다음 주 월요일', '다다음 주 화요일') 기준 날짜로 계산한다.
 * '내일모레'처럼 여러 개면 모델 값을 따른다.
 * 코드가 날짜를 계산해 확정하면 unresolved에서 날짜 표현만으로 된 항목('내일')을 지워 같은 조건을 다시 묻지 않게 한다.
 * org.json을 쓰지 않아 JVM 단위 테스트에서 검사한다.
 */
internal fun checkTravelDate(
    userText: String,
    referenceDateTime: String,
    previousDate: String?,
    interpretation: TripInterpretation,
): TripInterpretation {
    val text = userText.replace(DATE_DROPPED, " ")
    val mentions = DATE_MENTION.findAll(text).map { it.value }.toList()
    val current = interpretation.conditions.travelDate
    val computed = if (mentions.isEmpty()) null
    else relativeDate(mentions, referenceDateTime) ?: numberedDate(text, mentions, referenceDateTime) ?: weekdayDate(text, referenceDateTime)
    val date = when {
        mentions.isEmpty() -> if (current != previousDate) previousDate else current
        else -> computed ?: current
    }
    // 코드가 날짜 표현 하나로 날짜를 정했으면 그 표현만으로 된 항목은 해소된 것이다. 모델이 정한 날짜에서는 남긴다('다음 주'의 애매함 표시).
    val unresolved = if (computed == null) interpretation.unresolved
    else interpretation.unresolved.filterNot { DATE_MENTION.replace(WEEKDAY_DATE.replace(it, ""), "").isBlank() }
    if (date == current && unresolved == interpretation.unresolved) return interpretation
    return TripInterpretation(interpretation.conditions.copy(travelDate = date), unresolved)
}

private fun relativeDate(mentions: List<String>, referenceDateTime: String): String? {
    val days = mentions.singleOrNull()?.let { m -> RELATIVE_DAYS.firstOrNull { it.first == m }?.second } ?: return null
    val cal = referenceCalendar(referenceDateTime) ?: return null
    cal.add(Calendar.DAY_OF_MONTH, days)
    return "%04d-%02d-%02d".format(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
}

/**
 * 요일 표현 하나만 말했을 때 그 날짜. 주는 월요일 시작이다.
 * 이번 주·다음 주·다다음 주는 그 주의 요일이다. 이번 주의 지난 요일과 지난주는 계산하지 않는다(null).
 * 수식어 없이 요일만 말하면 기준 날짜 이후 가장 가까운 그 요일이다. 오늘과 같은 요일이면 오늘인지 다음 주인지 갈리므로 계산하지 않는다.
 * 다른 날짜 표현이 함께 있으면('22일 일요일') 모델 값을 따른다.
 */
private fun weekdayDate(text: String, referenceDateTime: String): String? {
    val m = WEEKDAY_DATE.findAll(text).singleOrNull() ?: return null
    if (DATE_MENTION.findAll(text).any { it.range.first < m.range.first || it.range.last > m.range.last }) return null
    val ref = referenceCalendar(referenceDateTime) ?: return null
    val today = (ref.get(Calendar.DAY_OF_WEEK) + 5) % 7
    val target = WEEKDAY_INDEX.getValue(m.groupValues[2][0])
    val days = when (m.groupValues[1]) {
        "이번" -> (target - today).takeIf { it >= 0 }
        "다음", "담" -> 7 - today + target
        "다다음", "다담" -> 14 - today + target
        "" -> when {
            target > today -> target - today
            target < today -> 7 - today + target
            else -> null
        }
        else -> null
    } ?: return null
    ref.add(Calendar.DAY_OF_MONTH, days)
    return "%04d-%02d-%02d".format(ref.get(Calendar.YEAR), ref.get(Calendar.MONTH) + 1, ref.get(Calendar.DAY_OF_MONTH))
}

/** 숫자 날짜 하나만 말했을 때 기준 날짜 이후의 가장 가까운 그 날짜. 달을 말하지 않았으면 이번 달(지났으면 다음 달), 달을 말했으면 올해(지났으면 내년). 없는 날짜면 null. */
private fun numberedDate(userText: String, mentions: List<String>, referenceDateTime: String): String? {
    if (RELATIVE_MONTH.containsMatchIn(userText)) return null
    val m = NUMBERED_DATE.findAll(userText).singleOrNull() ?: return null
    val month = m.groupValues[1].toIntOrNull()
    // 다른 날짜 표현('내일 말고 22일', '토요일 22일')이 함께 있으면 모델 값을 따른다.
    if (mentions.size != if (month == null) 1 else 2) return null
    val day = m.groupValues[2].toInt()
    val ref = referenceCalendar(referenceDateTime) ?: return null
    val (y, mo, d) = Triple(ref.get(Calendar.YEAR), ref.get(Calendar.MONTH) + 1, ref.get(Calendar.DAY_OF_MONTH))
    val (year, targetMonth) = when {
        month == null -> if (day >= d) y to mo else if (mo == 12) (y + 1) to 1 else y to (mo + 1)
        month !in 1..12 -> return null
        month > mo || (month == mo && day >= d) -> y to month
        else -> (y + 1) to month
    }
    val target = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(year, targetMonth - 1, 1) }
    if (day !in 1..target.getActualMaximum(Calendar.DAY_OF_MONTH)) return null
    return "%04d-%02d-%02d".format(year, targetMonth, day)
}

/** 상관없다는 뜻의 표현. '괜찮'만으로는 보지 않는다('환승해도 괜찮아'). */
private val DONT_CARE = Regex("""상관\s*없|아무|무관|어느\s*(?:거|것|쪽)|뭐든|든지?\s*(?:괜찮|상관)|다\s*(?:괜찮|좋)""")

/** 무관 값이 가리킬 수 있는 필드별 낱말. '상관없다'가 어느 필드를 말하는지 가린다. */
private val TRAIN_WORD = Regex("""열차|기차|차종|종류|KTX|무궁화|새마을|ITX""")
private val CABIN_WORD = Regex("""객실|일반실|특실|우등|등급""")
private val SEAT_POSITION_WORD = Regex("""창가|창측|통로|내측|자리|좌석|위치""")
private val SEAT_DIRECTION_WORD = Regex("""방향""")

/**
 * 명시 무관 값(열차 종류 ALL, 객실·좌석 위치·좌석 방향 ANY)을 발화 근거로 확인한다.
 * 상관없다는 표현과 그 필드를 가리키는 낱말이 함께 있어야 인정한다. 앱이 그 필드를 질문했으면([answeringField]) 낱말은 없어도 된다.
 * 근거가 없는데 이전과 다른 ALL·ANY가 나왔으면 이전 값(단일 요청이면 null)으로 되돌린다.
 * 사용자가 말하지 않은 '무관'을 확정하면 앱이 그 조건을 묻지 않으므로 막는다. 출발 시각의 00:00은 [checkDepartureTime]이 다룬다.
 * org.json을 쓰지 않아 JVM 단위 테스트에서 검사한다.
 */
internal fun checkDontCare(
    userText: String,
    previous: TripConditions?,
    interpretation: TripInterpretation,
    answeringField: String? = null,
): TripInterpretation {
    val saidDontCare = DONT_CARE.containsMatchIn(userText)
    fun supported(field: String, word: Regex) = saidDontCare && (answeringField == field || word.containsMatchIn(userText))
    val c = interpretation.conditions
    fun <T> keep(value: T?, before: T?, dontCare: T, ok: Boolean): T? = if (value == dontCare && value != before && !ok) before else value
    val checked = c.copy(
        trainType = keep(c.trainType, previous?.trainType, TrainType.ALL, supported("trainType", TRAIN_WORD)),
        cabinClass = keep(c.cabinClass, previous?.cabinClass, CabinClass.ANY, supported("cabinClass", CABIN_WORD)),
        seatPosition = keep(c.seatPosition, previous?.seatPosition, SeatPosition.ANY, supported("seatPosition", SEAT_POSITION_WORD)),
        seatDirection = keep(c.seatDirection, previous?.seatDirection, SeatDirection.ANY, supported("seatDirection", SEAT_DIRECTION_WORD)),
    )
    return if (checked == c) interpretation else interpretation.copy(conditions = checked)
}

/** 승객 유형별 근거 낱말. 계약의 6개 유형에 대응한다. */
private val PASSENGER_WORDS = mapOf<String, Regex>(
    "adult" to Regex("""어른|성인|대인|보호자|엄마|아빠|남편|아내"""),
    "child" to Regex("""어린이|아이|아동|초등|소인|자녀"""),
    "infant" to Regex("""유아|아기|애기|영아"""),
    "senior" to Regex("""경로|노인|어르신|할머니|할아버지|65세|시니어"""),
    "severeDisability" to Regex("""중증"""),
    "mildDisability" to Regex("""경증"""),
)

/** 유형 없이 인원만 말한 표현('세 명', '두 분', '둘이'). */
private val HEADCOUNT_PHRASE = Regex("""(?:\d+|한|두|세|네|다섯|여섯|일곱|여덟|아홉)\s*(?:명|분|장|사람)|혼자|둘이|셋이|넷이""")

/**
 * 승객 구성을 발화 근거로 확인한다. 새로 나온 승객 구성에 근거 낱말이 없는 유형이 있으면(예: '세 명' → 어른 3)
 * 승객을 이전 값(단일 요청이면 null)으로 되돌리고, 인원 표현을 unresolved에 남겨 앱이 묻게 한다.
 * 유형을 모르는 인원을 어른으로 확정하지 않는다는 계약 규칙을 모델 출력에 기대지 않고 지킨다.
 * 승객이 비어 있고 발화에 유형 낱말 없이 인원만 있으면('세 명이요', '혼자') 그 표현을 unresolved에 남긴다.
 * 모든 유형 낱말에 인원수가 붙어 있으면 모델 값 대신 코드로 센 구성을 쓰고, 인원만 적힌 unresolved 항목을 지운다.
 * org.json을 쓰지 않아 JVM 단위 테스트에서 검사한다.
 */
internal fun checkPassengers(userText: String, previous: PassengerCounts?, interpretation: TripInterpretation): TripInterpretation {
    countedPassengers(userText)?.let { counted ->
        val unresolved = interpretation.unresolved.filterNot { HEADCOUNT_PHRASE.replace(it, "").isBlank() }
        if (counted == interpretation.conditions.passengers && unresolved == interpretation.unresolved) return interpretation
        return TripInterpretation(interpretation.conditions.copy(passengers = counted), unresolved)
    }
    val p = interpretation.conditions.passengers ?: return keepHeadcount(userText, interpretation)
    if (p == previous) return interpretation
    val counts = mapOf(
        "adult" to p.adult, "child" to p.child, "infant" to p.infant,
        "senior" to p.senior, "severeDisability" to p.severeDisability, "mildDisability" to p.mildDisability,
    )
    val grounded = counts.all { (type, n) -> n == 0 || PASSENGER_WORDS.getValue(type).containsMatchIn(userText) }
    if (grounded) return interpretation
    var unresolved = interpretation.unresolved
    val phrase = HEADCOUNT_PHRASE.find(userText)?.value
    if (phrase != null && unresolved.none { HEADCOUNT_PHRASE.containsMatchIn(it) }) unresolved = unresolved + phrase
    return TripInterpretation(interpretation.conditions.copy(passengers = previous), unresolved)
}

/** 유형 낱말 바로 뒤에 인원수가 붙은 표현('어른 둘', '경로 우대 두 장', '중증 장애인 한 명'). 그룹: 1 유형 낱말, 2 인원수. */
private val TYPED_COUNT = Regex(
    """(어른|성인|대인|경로|노인|어르신|할머니|할아버지|시니어|어린이|아이|아동|초등학생|소인|유아|아기|애기|영아|중증|경증)""" +
        """(?:\s*장애인?)?(?:\s*우대)?(?:\s*(?:은|는|이|가))?\s*(\d+|한|하나|두|둘|세|셋|네|넷|다섯)(?:\s*(?:명|분|장|사람))?(?!\d|\s*(?:시|번|호|일|월))""",
)
private val COUNT_WORDS = mapOf("한" to 1, "하나" to 1, "두" to 2, "둘" to 2, "세" to 3, "셋" to 3, "네" to 4, "넷" to 4, "다섯" to 5)

/** 더하거나 빼는 말. 이런 발화는 이번 인원만으로 전체 구성을 알 수 없다. */
private val PASSENGER_DELTA = Regex("""더(?:\s|$|요)|추가|빼|말고""")

/**
 * 발화의 모든 승객 유형 낱말에 인원수가 바로 붙어 있으면 그 수로 승객 구성을 센다('어른 둘 경로 하나' → 어른 2, 경로 1).
 * 인원수가 없는 유형 낱말이 하나라도 있거나('할아버지랑 할머니 두 분', '애기 엄마랑 애기') 더하거나 빼는 말이 있으면 null이다(모델 값을 따른다).
 */
private fun countedPassengers(userText: String): PassengerCounts? {
    if (PASSENGER_DELTA.containsMatchIn(userText)) return null
    val matches = TYPED_COUNT.findAll(userText).toList()
    if (matches.isEmpty()) return null
    val covered = PASSENGER_WORDS.values.flatMap { it.findAll(userText).toList() }
        .all { w -> matches.any { m -> w.range.first >= m.range.first && w.range.last <= m.range.last } }
    if (!covered) return null
    val counts = IntArray(6)
    for (m in matches) {
        val n = m.groupValues[2].toIntOrNull() ?: COUNT_WORDS.getValue(m.groupValues[2])
        val index = PASSENGER_KEYS_ORDER.indexOfFirst { PASSENGER_WORDS.getValue(it).containsMatchIn(m.groupValues[1]) }
        if (index < 0 || n <= 0) return null
        counts[index] += n
    }
    return PassengerCounts(counts[0], counts[1], counts[2], counts[3], counts[4], counts[5])
}

private val PASSENGER_KEYS_ORDER = listOf("adult", "child", "infant", "senior", "severeDisability", "mildDisability")

private fun keepHeadcount(userText: String, interpretation: TripInterpretation): TripInterpretation {
    if (PASSENGER_WORDS.values.any { it.containsMatchIn(userText) }) return interpretation
    if (interpretation.unresolved.any { HEADCOUNT_PHRASE.containsMatchIn(it) }) return interpretation
    val phrase = HEADCOUNT_PHRASE.find(userText)?.value ?: return interpretation
    return interpretation.copy(unresolved = interpretation.unresolved + phrase)
}

/** 파서가 알 수 없는 명시 enum에 붙이는 unresolved 문구와 해당 필드. */
private val INVALID_SELECTION_LABELS = mapOf<String, (TripConditions) -> Any?>(
    "열차 종류" to { it.trainType },
    "객실 등급" to { it.cabinClass },
    "좌석 위치" to { it.seatPosition },
    "좌석 방향" to { it.seatDirection },
)

/**
 * 이어서 답한 요청의 해석을 이전 해석과 합친다. 모델 출력에 없거나 형식이 틀려 null이 된 필드는 이전 값을 유지하고, 유효한 새 값만 바꾼다.
 * 모델이 이전 해석을 옮겨 적다 값을 빠뜨려도 이미 확인한 조건이 사라지지 않게 한다.
 * null로 철회하는 경우는 구분하지 못해 이전 값을 유지한다(철회는 보통 ANY·00:00으로 나오고 최종 확인에서 고칠 수 있다).
 * 이전 값으로 되돌린 필드에 대해 파서가 붙인 잘못된 선택 문구는 지운다. unresolved의 나머지는 모델 출력을 따른다.
 * org.json을 쓰지 않아 JVM 단위 테스트에서 검사한다.
 */
internal fun mergeFollowUp(previous: TripInterpretation, parsed: TripInterpretation): TripInterpretation {
    val p = previous.conditions
    val n = parsed.conditions
    val merged = TripConditions(
        departureStation = n.departureStation ?: p.departureStation,
        arrivalStation = n.arrivalStation ?: p.arrivalStation,
        travelDate = n.travelDate ?: p.travelDate,
        departureAfter = n.departureAfter ?: p.departureAfter,
        passengers = n.passengers ?: p.passengers,
        trainType = n.trainType ?: p.trainType,
        trainNumber = n.trainNumber ?: p.trainNumber,
        cabinClass = n.cabinClass ?: p.cabinClass,
        seatPosition = n.seatPosition ?: p.seatPosition,
        seatDirection = n.seatDirection ?: p.seatDirection,
    )
    val unresolved = parsed.unresolved.filterNot { label ->
        val field = INVALID_SELECTION_LABELS[label] ?: return@filterNot false
        field(n) == null && field(p) != null
    }
    return TripInterpretation(merged, unresolved)
}

/**
 * 발화에 시각 표현이 있는데 해석의 출발 시각과 unresolved 어디에도 남지 않았으면 그 원문 표현을 unresolved에 넣는다.
 * 시각이 말없이 사라지면 앱은 사용자가 시각을 말했다는 사실을 알 수 없다. 모델 출력 확률에 기대지 않도록 코드로 막는다.
 * org.json을 쓰지 않아 JVM 단위 테스트에서 검사한다.
 */
internal fun keepMentionedTime(userText: String, interpretation: TripInterpretation): TripInterpretation {
    if (interpretation.conditions.departureAfter != null) return interpretation
    if (interpretation.unresolved.any { TIME_PHRASE.containsMatchIn(it) || NOON.containsMatchIn(it) }) return interpretation
    val phrase = TIME_PHRASE.find(userText.replace(NOON, "12시"))?.value?.trim() ?: return interpretation
    return interpretation.copy(unresolved = interpretation.unresolved + phrase)
}

/**
 * '12시', '오후 3시 반', '열두 시', '9시 30분'. 한글 수사는 앞 글자가 한글이면 제외한다(다시 등).
 * '시' 뒤에는 공백·끝·한글이 아닌 글자나 시각 뒤에 오는 말만 허용한다('시간'·'시흥'·'시청'·'시민'·'시도' 제외).
 * 그룹: 1 시간대, 2 시, 3 '반' 또는 분 표현, 4 분 숫자.
 */
private val TIME_PHRASE = Regex(
    """(?:(오전|오후|아침|낮|저녁|밤|새벽)\s*)?(\d{1,2}|(?<![가-힣])(?:열두|열한|열|아홉|여덟|일곱|여섯|다섯|네|세|두|한))\s*시""" +
        """(?=$|[^가-힣]|반|요|에|부터|이후|이전|전|쯤|경|께|정각|까지|로|으로|의|열차|기차|차|거|꺼|출발|는|이요|이면|이나|면)""" +
        """(?:\s*(반|(\d{1,2})\s*분))?""",
)

private val KOREAN_HOURS = mapOf(
    "한" to 1, "두" to 2, "세" to 3, "네" to 4, "다섯" to 5, "여섯" to 6,
    "일곱" to 7, "여덟" to 8, "아홉" to 9, "열" to 10, "열한" to 11, "열두" to 12,
)

/** 시각 바로 뒤에 오면 출발 하한이 아닌 표현('3시 전에', '12시쯤', '5시까지'). */
private val NOT_LOWER_BOUND = Regex("""^\s*(?:전|이전|쯤|경|께|까지)""")

/** 시간이 상관없다는 표현. 좌석·열차의 '상관없어요'와 구분하려고 시간·때를 가리키는 말이 있을 때만 본다. */
private val TIME_DONT_CARE = Regex("""시간\s*(?:은|는|이|도)?\s*(?:상관\s*없|아무|괜찮|무관)|아무\s*때|언제든|언제라도|몇\s*시(?:든|라도|건|던|에\s*가든)""")

/** '정오'는 12시로 읽는다. '자정'은 날짜가 갈려 읽지 않는다. */
private val NOON = Regex("""(?<![가-힣])정오""")

/** 바꿔 말하기에서 버린 시각('1시 기차 말고'). */
private val TIME_DROPPED: Regex by lazy {
    Regex("""(?:${TIME_PHRASE.pattern})(?:\s*(?:기차|열차|차|거|꺼))?(?:\s*(?:은|는|이|가))?\s*말고""")
}

/** 시각 확인에 쓰는 발화. 정오를 12시로 바꾸고 바꿔 말하기에서 버린 시각을 지운다. */
private fun timeText(userText: String) = userText.replace(NOON, "12시").replace(TIME_DROPPED, " ")

/** 시각 없이 시간대만 말한 unresolved 항목('오후쯤'). */
private val VAGUE_TIME = Regex("""(?:오전|오후|아침|낮|저녁|밤|새벽)\s*(?:쯤|경|께)""")

/**
 * 시각 표현을 HH:mm으로 계산한다. 오전·오후를 말하지 않으면 7~11시는 오전, 12시는 12:00, 1~6시는 오후다.
 * '오전 12시', '밤 2시'처럼 뜻이 갈릴 수 있는 시각은 계산하지 않는다(null).
 */
private fun clockTime(m: MatchResult): String? {
    val h = m.groupValues[2].toIntOrNull() ?: KOREAN_HOURS[m.groupValues[2]] ?: return null
    val minute = when {
        m.groupValues[3] == "반" -> 30
        m.groupValues[4].isNotEmpty() -> m.groupValues[4].toInt()
        else -> 0
    }
    if (minute > 59) return null
    val hour = when (m.groupValues[1]) {
        "오전", "아침", "새벽" -> h.takeIf { it in 1..11 }
        "오후", "낮" -> when (h) { in 1..11 -> h + 12; 12 -> 12; else -> null }
        "저녁" -> h.takeIf { it in 1..11 }?.plus(12)
        "밤" -> h.takeIf { it in 5..11 }?.plus(12)
        else -> when (h) { in 7..11 -> h; 12 -> 12; in 1..6 -> h + 12; in 13..23 -> h; else -> null }
    } ?: return null
    return "%02d:%02d".format(hour, minute)
}

/**
 * 해석의 출발 시각을 발화 근거로 확인한다. 시각 표현이 하나뿐일 때:
 * 하한('12시 열차', '오후 4시 이후')이면 코드로 계산한 값으로 확정하고, 하한이 아니면('3시 전에') null로 두고 원문을 unresolved에 남긴다.
 * 시각 표현이 없으면 '시간 상관없어' 등은 00:00, 그 밖에 이전과 다른 시각이 나왔으면 이전 값으로 되돌린다.
 * '정오'는 12시로 읽고, 'A 말고 B'로 바꿔 말하면 A를 지운 나머지로 정한다.
 * 시각이 정해지면 unresolved의 시각·시간 무관 표현을 지워 같은 질문이 반복되지 않게 한다. 시각 표현이 여러 개이거나 계산할 수 없으면 그대로 둔다.
 * org.json을 쓰지 않아 JVM 단위 테스트에서 검사한다.
 */
internal fun checkDepartureTime(userText: String, previousTime: String?, interpretation: TripInterpretation): TripInterpretation {
    val text = timeText(userText)
    val phrases = TIME_PHRASE.findAll(text).toList()
    val current = interpretation.conditions.departureAfter
    var unresolved = interpretation.unresolved
    val time: String?
    when {
        phrases.size == 1 -> {
            val m = phrases[0]
            val bound = NOT_LOWER_BOUND.find(text.substring(m.range.last + 1))
            if (bound != null) {
                time = null
                if (unresolved.none { TIME_PHRASE.containsMatchIn(it) }) {
                    unresolved = unresolved + text.substring(m.range.first, m.range.last + 1 + bound.range.last + 1).trim()
                }
            } else {
                time = clockTime(m) ?: return interpretation
            }
        }
        phrases.isEmpty() && TIME_DONT_CARE.containsMatchIn(text) -> time = "00:00"
        phrases.isEmpty() -> time = if (current != previousTime) previousTime else current
        else -> return interpretation
    }
    if (time != null) {
        unresolved = unresolved.filterNot {
            TIME_PHRASE.containsMatchIn(it) || VAGUE_TIME.containsMatchIn(it) || NOON.containsMatchIn(it) || TIME_DONT_CARE.containsMatchIn(it)
        }
    }
    if (time == current && unresolved == interpretation.unresolved) return interpretation
    return TripInterpretation(interpretation.conditions.copy(departureAfter = time), unresolved)
}
