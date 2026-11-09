package com.barohelp.app.engine

/**
 * 자연어를 요청 조건으로 변환한다. 화면·모드·클릭 대상은 전달하지 않는다.
 * 조건 검증·추가 질문·기본값 확인·정상 흐름 실행은 앱이 맡는다.
 * 취소는 코루틴 취소로 전달하고 늦은 결과는 호출자가 폐기한다.
 */
interface TripInterpretationEngine {
    suspend fun interpret(request: TripInterpretationRequest): EngineResult<TripInterpretation>
}

data class TripInterpretationRequest(
    val userText: String,
    /** 오프셋을 포함한 ISO 8601 기준 시각. 상대 날짜는 이 값으로 해석한다. */
    val referenceDateTime: String,
    val currentInterpretation: TripInterpretation? = null,
    /** arrivalStation, passengers 등 질문 중인 필드 경로. */
    val answeringField: String? = null,
)

/** 미지정은 null, 모호하거나 표현할 수 없는 조건은 [unresolved]에 의미를 보존한다. */
data class TripInterpretation(
    val conditions: TripConditions,
    val unresolved: List<String> = emptyList(),
)

/**
 * AI가 해석한 원래 조건. 앱의 기본값·조회용 파생값으로 덮어쓰지 않는다.
 * 추가 답변은 바꾸지 않은 조건을 유지하고 명시적으로 철회한 조건은 null로 반환한다.
 * 형식·실제 역·지원 범위·승객 수 검사는 앱이 수행한다.
 */
data class TripConditions(
    val departureStation: String? = null,
    val arrivalStation: String? = null,
    /** YYYY-MM-DD. */
    val travelDate: String? = null,
    /** HH:mm 하한(포함). 시간 무관은 00:00, 미언급/미확정은 null. */
    val departureAfter: String? = null,
    val passengers: PassengerCounts? = null,
    val trainType: TrainType? = null,
    /** 선행 0을 보존한다. */
    val trainNumber: String? = null,
    val cabinClass: CabinClass? = null,
    val seatPosition: SeatPosition? = null,
    val seatDirection: SeatDirection? = null,
)

/**
 * 구성이 명확할 때만 생성한다. 미언급 유형은 0이며 ‘두 명’만으로 유형을 추정하지 않는다.
 * 해석에는 6유형을 보존하고 앱이 총합 1~9 및 1차 어른/경로 지원 여부를 검증한다.
 */
data class PassengerCounts(
    val adult: Int = 0,
    val child: Int = 0,
    val infant: Int = 0,
    val senior: Int = 0,
    val severeDisability: Int = 0,
    val mildDisability: Int = 0,
)

/** ALL/ANY는 사용자가 무관을 명시한 값이다. 미언급은 null로 유지한다. */
enum class TrainType { ALL, KTX, SAEMAEUL_ITX, MUGUNGHWA, ITX_CHEONGCHUN }

/** 조회의 ‘일반 좌석’ 유형과 객실 등급은 별개다. */
enum class CabinClass { ANY, STANDARD, SPECIAL, SUPERIOR }

enum class SeatPosition { ANY, WINDOW, AISLE }

enum class SeatDirection { ANY, FORWARD, BACKWARD }
