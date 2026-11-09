package com.barohelp.app.ai

import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.SeatPosition
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationRequest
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

    val systemInstruction = """
        너는 한국어 기차 예매 요청을 JSON 하나로 바꾸는 변환기다. JSON 외의 글은 쓰지 않는다.
        규칙:
        - 사용자가 말하지 않은 값은 반드시 null이다. 기본값을 채우지 않는다.
        - ANY/ALL은 사용자가 '상관없다'고 말한 항목에만 쓴다.
        - departureStation은 출발역, arrivalStation은 도착역이다. 'X 가는', 'X로', 'X까지'의 X는 도착역이다. 'X에서'의 X는 출발역이다. 역 이름은 말한 그대로 적는다.
        - travelDate는 YYYY-MM-DD. '오늘·내일·모레·요일·N일'은 기준 시각의 날짜로 계산한다. 날짜를 말하지 않았으면 null.
        - departureAfter는 HH:mm 출발 시각 하한. '오후 2시 이후'는 14:00, '9시 반 이후'는 09:30. 시간을 말하지 않았으면 null. '시간 상관없어·아무 때나'만 00:00.
        - '오후쯤', '14시 이전'처럼 하한 하나로 표현할 수 없는 시간은 departureAfter를 null로 두고 원문을 unresolved에 넣는다.
        - passengers는 유형이 분명할 때만 쓴다. 어른·성인은 adult, 경로·노인·어르신·만65세 이상은 senior, 어린이는 child, 유아는 infant. 언급하지 않은 유형은 0이다.
        - '두 명', '둘이요'처럼 유형을 알 수 없으면 passengers는 null, 원문을 unresolved에 넣는다. '혼자'만으로 어른이라고 추정하지 않는다.
        - trainType: KTX, SAEMAEUL_ITX(새마을·ITX-마음), MUGUNGHWA(무궁화), ITX_CHEONGCHUN(ITX-청춘), ALL(아무 열차나). cabinClass: STANDARD(일반실), SPECIAL(특실), SUPERIOR(우등실). seatPosition: WINDOW(창가·창측), AISLE(통로·내측). seatDirection: FORWARD(순방향), BACKWARD(역방향).
        - 이전 해석이 주어지면 이번 발화가 바꾸지 않은 값은 그대로 유지한 전체 조건을 출력한다. 철회한 값만 null로 바꾼다.
        - 이전 unresolved는 이번 발화로 해소하거나 철회한 것만 뺀다. 표현할 수 없는 조건(환승, 유아동반석, 특정 좌석 번호 등)은 unresolved에 넣는다.
        출력 형식(코드블록 없이 이 키를 모두 쓴다, 문자열 값은 큰따옴표):
        {"conditions":{"departureStation":null,"arrivalStation":null,"travelDate":null,"departureAfter":null,"passengers":null,"trainType":null,"trainNumber":null,"cabinClass":null,"seatPosition":null,"seatDirection":null},"unresolved":[]}
        passengers는 null 또는 {"adult":0,"child":0,"infant":0,"senior":0,"severeDisability":0,"mildDisability":0} 형태다.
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
        request.currentInterpretation?.let { appendLine("이전 해석: ${toJson(it)}") }
        request.answeringField?.let { appendLine("앱이 질문한 항목: $it") }
        append("사용자 발화: ${request.userText}")
    }

    fun toJson(interpretation: TripInterpretation): String {
        val c = interpretation.conditions
        val conditions = JSONObject()
            .put("departureStation", c.departureStation ?: JSONObject.NULL)
            .put("arrivalStation", c.arrivalStation ?: JSONObject.NULL)
            .put("travelDate", c.travelDate ?: JSONObject.NULL)
            .put("departureAfter", c.departureAfter ?: JSONObject.NULL)
            .put("passengers", c.passengers?.let(::passengersJson) ?: JSONObject.NULL)
            .put("trainType", c.trainType?.name ?: JSONObject.NULL)
            .put("trainNumber", c.trainNumber ?: JSONObject.NULL)
            .put("cabinClass", c.cabinClass?.name ?: JSONObject.NULL)
            .put("seatPosition", c.seatPosition?.name ?: JSONObject.NULL)
            .put("seatDirection", c.seatDirection?.name ?: JSONObject.NULL)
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
            departureAfter = c.text("departureAfter")?.takeIf { TIME.matches(it) },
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
    private val TIME = Regex("""([01]\d|2[0-3]):[0-5]\d""")
    private val INTEGER = Regex("""-?\d+""")
}
