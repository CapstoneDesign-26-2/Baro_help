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

        가장 중요한 규칙: 사용자가 이번 발화나 이전 해석에서 말하지 않은 값은 반드시 null이다. 오늘 날짜, ALL, ANY, 어른 같은 기본값을 스스로 채우지 않는다.
        두 번째로 중요한 규칙: '경로'는 어른이 아니라 senior다. '경로 한 명'은 senior 1, adult 0이다. 인원 수만 말하고 어른·경로 같은 유형을 말하지 않으면 passengers는 null이다.

        필드 규칙:
        - departureStation(출발역), arrivalStation(도착역): 'X에서', 'X서', 'X 출발'의 X는 출발역. 'X 가는', 'X로', 'X까지', 'X 가요'의 X는 도착역. 도착역만 말하면 출발역은 null. 역 이름에서 띄어쓰기와 '역', '서', '에서'를 뗀다('서울 역'→서울, '부 산'→부산, '부산서'→부산).
        - travelDate(YYYY-MM-DD): 날짜를 말했을 때만 쓴다. 오늘·내일·모레·요일은 입력의 날짜표에서 그대로 고른다. 날짜를 말하지 않았으면 null이다.
        - departureAfter(HH:mm): 출발 시각 하한. 'N시 이후', '12시 열차'처럼 시각을 말하면 쓴다. 오후 2시→14:00, 3시→15:00, 9시 반→09:30. '시간 상관없어', '아무 때나'만 00:00. '오후쯤', 'N시 전에', 'N시쯤'은 null로 두고 그 표현을 unresolved에 넣는다.
        - passengers: 유형이 분명할 때만 6개 키를 모두 쓴다. 어른·성인→adult, 경로·노인·어르신·할머니·할아버지·만 65세 이상→senior, 어린이·아이→child, 유아→infant. 말하지 않은 유형은 0. '두 명', '둘이요', '혼자'처럼 유형을 모르면 passengers는 null이고 그 표현을 unresolved에 넣는다.
        - trainType: KTX, SAEMAEUL_ITX(새마을·ITX-마음), MUGUNGHWA(무궁화), ITX_CHEONGCHUN(ITX-청춘). '기차 종류 아무거나'처럼 열차 종류가 상관없다고 말했을 때만 ALL. 그 외에는 null.
        - trainNumber: 'N번 열차'처럼 열차 번호를 말했을 때만 문자열로 쓴다. 호차 번호는 열차 번호가 아니다.
        - cabinClass: STANDARD(일반실), SPECIAL(특실), SUPERIOR(우등실), ANY(객실 상관없음). 말하지 않으면 null.
        - seatPosition: WINDOW(창가·창측), AISLE(통로·내측), ANY(창가든 통로든 상관없음). seatDirection: FORWARD(순방향), BACKWARD(역방향), ANY. 말하지 않으면 null.
        - '상관없다'는 그 말이 가리키는 필드에만 적용한다.
        - unresolved: 위 필드로 표현할 수 없는 조건의 원문 표현 목록. 환승, 유아동반석, 'N호차 N석' 같은 특정 좌석, 'N시 전에', '오후쯤', 유형을 모르는 인원. 없으면 [].

        이전 해석이 있을 때:
        - 이전 해석의 모든 값을 그대로 복사한 뒤, 이번 발화가 바꾼 값만 고친다. 이번 발화에 없는 역·날짜·시간·승객은 이전 값을 그대로 둔다.
        - '앱이 질문한 항목'이 있으면 이번 발화는 그 항목에 대한 답이다.
        - 이전 unresolved는 이번 발화로 해소한 것만 뺀다.

        출력 형식(코드블록 없이 아래 키를 모두 쓴다):
        {"conditions":{"departureStation":null,"arrivalStation":null,"travelDate":null,"departureAfter":null,"passengers":null,"trainType":null,"trainNumber":null,"cabinClass":null,"seatPosition":null,"seatDirection":null},"unresolved":[]}

        예시(날짜표의 내일이 2026-11-11, 모레가 2026-11-12라고 가정):
        발화: 수원에서 목포 가는 표, 경로 두 명
        {"conditions":{"departureStation":"수원","arrivalStation":"목포","travelDate":null,"departureAfter":null,"passengers":{"adult":0,"child":0,"infant":0,"senior":2,"severeDisability":0,"mildDisability":0},"trainType":null,"trainNumber":null,"cabinClass":null,"seatPosition":null,"seatDirection":null},"unresolved":[]}
        발화: 목포 가는 기차표 끊어줘
        {"conditions":{"departureStation":null,"arrivalStation":"목포","travelDate":null,"departureAfter":null,"passengers":null,"trainType":null,"trainNumber":null,"cabinClass":null,"seatPosition":null,"seatDirection":null},"unresolved":[]}
        발화: 모레 대전에서 서울, 경로 한 명
        {"conditions":{"departureStation":"대전","arrivalStation":"서울","travelDate":"2026-11-12","departureAfter":null,"passengers":{"adult":0,"child":0,"infant":0,"senior":1,"severeDisability":0,"mildDisability":0},"trainType":null,"trainNumber":null,"cabinClass":null,"seatPosition":null,"seatDirection":null},"unresolved":[]}
        발화: 두 명이요 광주송정서 용산, 오후 3시 전에
        {"conditions":{"departureStation":"광주송정","arrivalStation":"용산","travelDate":null,"departureAfter":null,"passengers":null,"trainType":null,"trainNumber":null,"cabinClass":null,"seatPosition":null,"seatDirection":null},"unresolved":["두 명","오후 3시 전에"]}
        이전 해석: {"conditions":{"arrivalStation":"강릉","travelDate":"2026-11-11"},"unresolved":[]}
        앱이 질문한 항목: departureStation
        발화: 청량리역이요
        {"conditions":{"departureStation":"청량리","arrivalStation":"강릉","travelDate":"2026-11-11","departureAfter":null,"passengers":null,"trainType":null,"trainNumber":null,"cabinClass":null,"seatPosition":null,"seatDirection":null},"unresolved":[]}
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
            appendLine("지시: 이전 해석의 값을 모두 그대로 두고, 이번 발화가 말한 값만 바꿔 전체 JSON을 출력한다.")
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
        // 스키마 강제 없이 조건을 최상위에 낸 경우도 받아들인다.
        val c = root.optJSONObject("conditions") ?: root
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
private val DATE_MENTION = Regex(
    """오늘|(?<![가-힣])금일|내일|(?<![가-힣])낼|(?<![가-힣])명일|모레|글피|이번\s*주|다음\s*주|담주|주말|[월화수목금토일]요일|\d{1,2}\s*월|\d{1,2}\s*일|\d{1,2}/\d{1,2}|\d{4}-\d{1,2}-\d{1,2}""",
)

/** 기준 날짜에서 바로 계산할 수 있는 상대 날짜 단어와 더할 날 수. */
private val RELATIVE_DAYS = listOf("오늘" to 0, "금일" to 0, "내일" to 1, "낼" to 1, "명일" to 1, "모레" to 2, "글피" to 3)

/**
 * 해석의 날짜를 발화 근거로 확인한다.
 * 발화에 날짜 표현이 없는데 이전과 다른 날짜가 나왔으면 이전 값(단일 요청이면 null)으로 되돌린다. 말하지 않은 날짜를 오늘로 채우는 경우를 막는다.
 * 상대 날짜 단어가 하나뿐이고 다른 날짜 표현이 없으면(예: '내일이요') 기준 날짜로 계산한 값으로 확정한다.
 * '내일모레', '오늘 말고 내일'처럼 여러 개면 모델 값을 따른다.
 * org.json을 쓰지 않아 JVM 단위 테스트에서 검사한다.
 */
internal fun checkTravelDate(
    userText: String,
    referenceDateTime: String,
    previousDate: String?,
    interpretation: TripInterpretation,
): TripInterpretation {
    val mentions = DATE_MENTION.findAll(userText).map { it.value }.toList()
    val current = interpretation.conditions.travelDate
    val date = when {
        mentions.isEmpty() -> if (current != previousDate) previousDate else current
        mentions.size == 1 -> RELATIVE_DAYS.firstOrNull { it.first == mentions[0] }?.let { (_, days) ->
            referenceCalendar(referenceDateTime)?.let { cal ->
                cal.add(Calendar.DAY_OF_MONTH, days)
                "%04d-%02d-%02d".format(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
            }
        } ?: current
        else -> current
    }
    if (date == current) return interpretation
    return interpretation.copy(conditions = interpretation.conditions.copy(travelDate = date))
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
    if (interpretation.unresolved.any { TIME_PHRASE.containsMatchIn(it) }) return interpretation
    val phrase = TIME_PHRASE.find(userText)?.value?.trim() ?: return interpretation
    return interpretation.copy(unresolved = interpretation.unresolved + phrase)
}

/** '12시', '오후 3시 반', '열두 시', '9시 30분'. '시간'은 제외하고, 한글 수사는 앞 글자가 한글이면 제외한다(다시 등). */
private val TIME_PHRASE = Regex(
    """(?:(?:오전|오후|아침|낮|저녁|밤|새벽)\s*)?(?:\d{1,2}|(?<![가-힣])(?:열두|열한|열|아홉|여덟|일곱|여섯|다섯|네|세|두|한))\s*시(?!간)(?:\s*(?:반|\d{1,2}\s*분))?""",
)
