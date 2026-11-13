package com.barohelp.app.ai

import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.SeatPosition
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation

/**
 * 두 번째 일반화 확인 세트. [TripEvalSet]·[TripHoldoutSet]·프롬프트 예시와 역 이름·표현이 겹치지 않게 쓴 합성 문장만 쓴다.
 * 코드 확인 규칙을 고친 뒤 처음 보는 문장으로 다시 재기 위한 세트다. 이 세트에 맞춰 고치면 측정 의미가 줄어든다.
 * 기준 시각은 [TripEvalSet.REFERENCE](2026-11-10 화 10:00 KST), 정답은 guide/ai-integration.md 계약을 따른다.
 */
object TripFreshSet {
    private fun prev(c: TripConditions) = TripInterpretation(c)

    private val seoulBusanTomorrow = TripConditions("서울", "부산", "2026-11-11")
    private val daeguSeoulFull = TripConditions(
        "대구", "서울", "2026-11-12", "15:00", PassengerCounts(adult = 1), TrainType.KTX,
    )

    val cases: List<EvalCase> = listOf(
        // 역·날짜·시간
        EvalCase("F01", "시간", "모레 오전 열한 시 이후 천안아산에서 부산", TripConditions("천안아산", "부산", "2026-11-12", "11:00")),
        EvalCase("F02", "역", "오송 가는 열차표 한 장 부탁해요", TripConditions(arrivalStation = "오송"), unresolved = null),
        EvalCase("F03", "역", "신경주에서 서울로 올라갈 거예요", TripConditions("신경주", "서울")),
        EvalCase("F04", "역", "마산 출발, 도착은 서울", TripConditions("마산", "서울")),
        EvalCase("F05", "역", "구례구 쪽으로 내려가려는데 용산에서 출발", TripConditions("용산", "구례구")),
        EvalCase("F06", "시간", "이번 주 일요일 오후 두 시 이후 군산에서 용산", TripConditions("군산", "용산", "2026-11-15", "14:00")),
        EvalCase("F07", "시간", "다음 주 금요일 아침 여섯 시 이후 서울에서 정동진", TripConditions("서울", "정동진", "2026-11-20", "06:00")),
        EvalCase("F08", "날짜", "11월 25일 진주에서 서울", TripConditions("진주", "서울", "2026-11-25")),
        EvalCase("F09", "날짜", "내일모레 원주에서 청량리", TripConditions("원주", "청량리", "2026-11-12")),
        EvalCase("F10", "날짜", "다다음 주 화요일 서울에서 여천", TripConditions("서울", "여천", "2026-11-24")),
        EvalCase("F11", "시간", "오늘 오후 세 시 반 넘어서 평택에서 서울", TripConditions("평택", "서울", "2026-11-10", "15:30")),
        EvalCase("F12", "시간", "내일 정오 이후로 영등포에서 대전", TripConditions("영등포", "대전", "2026-11-11", "12:00")),
        EvalCase("F13", "시간", "모레 새벽 다섯 시 이후 부산에서 서울", TripConditions("부산", "서울", "2026-11-12", "05:00")),
        EvalCase("F14", "시간", "내일 열 시 전에 출발하는 걸로 서울에서 부산", seoulBusanTomorrow, unresolved = true),
        EvalCase("F15", "시간", "시간은 언제든 좋아요 모레 대구에서 서울", TripConditions("대구", "서울", "2026-11-12", "00:00")),
        // 승객
        EvalCase("F16", "승객", "어른 셋이랑 어린이 하나요, 대전에서 부산",
            TripConditions("대전", "부산", passengers = PassengerCounts(adult = 3, child = 1))),
        EvalCase("F17", "승객", "어르신 두 분 모시고 갈 거예요, 강릉에서 서울",
            TripConditions("강릉", "서울", passengers = PassengerCounts(senior = 2))),
        EvalCase("F18", "승객", "애기 엄마랑 애기, 서울에서 광주송정",
            TripConditions("서울", "광주송정", passengers = PassengerCounts(adult = 1, infant = 1))),
        EvalCase("F19", "승객", "넷이서 가요 서울에서 부산", TripConditions("서울", "부산"), unresolved = true),
        EvalCase("F20", "승객", "경증 장애인 한 명, 대전에서 서울",
            TripConditions("대전", "서울", passengers = PassengerCounts(mildDisability = 1))),
        EvalCase("F21", "승객", "초등학생 둘이랑 어른 하나, 부산에서 대구",
            TripConditions("부산", "대구", passengers = PassengerCounts(adult = 1, child = 2))),
        EvalCase("F22", "승객", "저랑 와이프랑 둘이요, 서울에서 강릉", TripConditions("서울", "강릉"), unresolved = true),
        // 열차·객실·좌석
        EvalCase("F23", "열차", "새마을호 특실로 대전에서 서울",
            TripConditions("대전", "서울", trainType = TrainType.SAEMAEUL_ITX, cabinClass = CabinClass.SPECIAL)),
        EvalCase("F24", "좌석", "KTX 일반실 내측 자리로 서울에서 대전",
            TripConditions("서울", "대전", trainType = TrainType.KTX, cabinClass = CabinClass.STANDARD, seatPosition = SeatPosition.AISLE)),
        EvalCase("F25", "열차", "기차는 아무거나 상관없어요 부산에서 대전", TripConditions("부산", "대전", trainType = TrainType.ALL)),
        EvalCase("F26", "좌석", "좌석 방향은 상관없어요, 서울에서 부산", TripConditions("서울", "부산", seatDirection = SeatDirection.ANY)),
        EvalCase("F27", "좌석", "객실 등급은 아무거나요, 서울에서 동대구", TripConditions("서울", "동대구", cabinClass = CabinClass.ANY)),
        EvalCase("F28", "좌석", "무궁화호 창가 자리 서대전에서 익산",
            TripConditions("서대전", "익산", trainType = TrainType.MUGUNGHWA, seatPosition = SeatPosition.WINDOW)),
        EvalCase("F29", "열차", "KTX 15번 열차 타고 내일 부산에서 서울",
            TripConditions("부산", "서울", "2026-11-11", trainType = TrainType.KTX, trainNumber = "15")),
        // 표현 불가 조건
        EvalCase("F30", "미해결", "부산에서 서울, 환불 가능한 표로", TripConditions("부산", "서울"), unresolved = true),
        EvalCase("F31", "미해결", "서울에서 부산 가는데 3호차로 주세요", TripConditions("서울", "부산"), unresolved = true),
        EvalCase("F32", "미해결", "내일 서울에서 부산 가는데 오후 6시까지는 도착해야 해요", seoulBusanTomorrow, unresolved = true),
        EvalCase("F33", "미해결", "동대구에서 환승해서 포항까지, 서울에서 출발", TripConditions("서울", "포항"), unresolved = true),
        // 구어·음성 인식
        EvalCase("F34", "구어", "그 머냐 내일 대 전 에서 서울 가는 표 좀", TripConditions("대전", "서울", "2026-11-11")),
        EvalCase("F35", "구어", "낼 아침 아홉시 이후 부산서 서울", TripConditions("부산", "서울", "2026-11-11", "09:00")),
        EvalCase("F36", "구어", "서울역에서 부산역 가는 기차 알려줘", TripConditions("서울", "부산")),
        EvalCase("F37", "구어", "할아버지 한 분 모레 목포에서 용산 가셔요",
            TripConditions("목포", "용산", "2026-11-12", passengers = PassengerCounts(senior = 1))),
        // 멀티턴: 질문 답변
        EvalCase("FM01", "멀티턴", "원주에서 탈게요", TripConditions("원주", "강릉"),
            previous = prev(TripConditions(arrivalStation = "강릉")), answeringField = "departureStation"),
        EvalCase("FM02", "멀티턴", "저녁 일곱 시 이후요", seoulBusanTomorrow.copy(departureAfter = "19:00"),
            previous = prev(seoulBusanTomorrow), answeringField = "departureAfter"),
        EvalCase("FM03", "멀티턴", "다음 주 월요일로요", TripConditions("서울", "부산", "2026-11-16"),
            previous = prev(TripConditions("서울", "부산")), answeringField = "travelDate"),
        EvalCase("FM04", "멀티턴", "어른 둘 경로 하나", seoulBusanTomorrow.copy(passengers = PassengerCounts(adult = 2, senior = 1)),
            previous = prev(seoulBusanTomorrow), answeringField = "passengers"),
        EvalCase("FM05", "멀티턴", "둘이요", seoulBusanTomorrow, unresolved = true,
            previous = prev(seoulBusanTomorrow), answeringField = "passengers"),
        EvalCase("FM06", "멀티턴", "몇 시든 괜찮아요", seoulBusanTomorrow.copy(departureAfter = "00:00"),
            previous = prev(seoulBusanTomorrow), answeringField = "departureAfter"),
        // 멀티턴: 정정
        EvalCase("FM07", "정정", "도착역을 수원으로 바꿔요", daeguSeoulFull.copy(arrivalStation = "수원"), previous = prev(daeguSeoulFull)),
        EvalCase("FM08", "정정", "출발 날짜를 모레 말고 글피로", daeguSeoulFull.copy(travelDate = "2026-11-13"), previous = prev(daeguSeoulFull)),
        EvalCase("FM09", "정정", "인원은 어른 두 명으로 해 주세요", daeguSeoulFull.copy(passengers = PassengerCounts(adult = 2)), previous = prev(daeguSeoulFull)),
        EvalCase("FM10", "정정", "아 그리고 창가 자리로요", daeguSeoulFull.copy(seatPosition = SeatPosition.WINDOW), previous = prev(daeguSeoulFull)),
    )
}
