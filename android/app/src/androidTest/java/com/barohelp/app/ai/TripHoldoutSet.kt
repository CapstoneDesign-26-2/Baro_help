package com.barohelp.app.ai

import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.SeatPosition
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation

/**
 * 일반화 확인용 평가 세트. [TripEvalSet]·프롬프트 예시와 역 이름·표현이 겹치지 않게 직접 쓴 합성 문장만 쓴다.
 * 프롬프트나 코드 확인 규칙을 이 세트에 맞춰 고치면 일반화 측정의 의미가 줄어든다.
 * 기준 시각은 [TripEvalSet.REFERENCE](2026-11-10 화 10:00 KST), 정답은 guide/ai-integration.md 계약을 따른다.
 */
object TripHoldoutSet {
    private fun prev(c: TripConditions, unresolved: List<String> = emptyList()) = TripInterpretation(c, unresolved)

    private val yongsanIksan = TripConditions("용산", "익산")
    private val yongsanIksanTomorrow = yongsanIksan.copy(travelDate = "2026-11-11")
    private val seoulBusanTomorrow = TripConditions("서울", "부산", "2026-11-11")
    private val busanSeoulFull = TripConditions(
        "부산", "서울", "2026-11-12", "14:00", PassengerCounts(adult = 1), TrainType.KTX,
    )

    val cases: List<EvalCase> = listOf(
        // 기본·역
        EvalCase("H01", "기본", "내일 아침 일곱 시 반 이후로 용산에서 익산 가는 KTX 어른 둘",
            yongsanIksanTomorrow.copy(departureAfter = "07:30", passengers = PassengerCounts(adult = 2), trainType = TrainType.KTX)),
        EvalCase("H02", "역", "전주 가는 거 하나 알아봐 주세요", TripConditions(arrivalStation = "전주"), unresolved = null),
        EvalCase("H03", "역", "순천에서 서울 올라가려고요", TripConditions("순천", "서울")),
        EvalCase("H04", "역", "강릉 쪽으로 가고 싶은데 청량리에서 타요", TripConditions("청량리", "강릉")),
        EvalCase("H05", "역", "포항에서 출발해서 서울역 도착", TripConditions("포항", "서울")),
        EvalCase("H09", "역", "11월 20일 동대구 출발 서울행", TripConditions("동대구", "서울", "2026-11-20")),
        // 날짜·시간
        EvalCase("H06", "시간", "글피 오후 다섯 시 이후 울산에서 서울", TripConditions("울산", "서울", "2026-11-13", "17:00")),
        EvalCase("H07", "날짜", "이번 주 토요일 대전에서 부산 가는 기차", TripConditions("대전", "부산", "2026-11-14")),
        EvalCase("H08", "날짜", "다음 주 수요일에 서울에서 목포요", TripConditions("서울", "목포", "2026-11-18")),
        EvalCase("H10", "시간", "12월 1일 오전 9시 이후 부산에서 광명", TripConditions("부산", "광명", "2026-12-01", "09:00")),
        EvalCase("H11", "날짜", "17일 서울에서 여수엑스포", TripConditions("서울", "여수엑스포", "2026-11-17")),
        EvalCase("H12", "시간", "오늘 밤 8시 이후로 서울에서 대전", TripConditions("서울", "대전", "2026-11-10", "20:00")),
        EvalCase("H13", "시간", "내일 낮 1시 넘어서 출발하는 걸로 수원에서 부산", TripConditions("수원", "부산", "2026-11-11", "13:00")),
        EvalCase("H14", "시간", "모레 오후 네 시쯤 서울에서 강릉", TripConditions("서울", "강릉", "2026-11-12"), unresolved = true),
        EvalCase("H15", "시간", "내일 저녁 7시 전에 도착해야 돼요, 부산에서 서울", TripConditions("부산", "서울", "2026-11-11"), unresolved = true),
        EvalCase("H16", "시간", "시간은 아무래도 괜찮아요, 내일 서울에서 광주송정",
            TripConditions("서울", "광주송정", "2026-11-11", "00:00")),
        // 승객
        EvalCase("H17", "승객", "어른 한 명 어린이 두 명 서울에서 부산",
            TripConditions("서울", "부산", passengers = PassengerCounts(adult = 1, child = 2))),
        EvalCase("H18", "승객", "경로 우대 두 장이요, 대전에서 서울", TripConditions("대전", "서울", passengers = PassengerCounts(senior = 2))),
        EvalCase("H19", "승객", "유아 한 명이랑 어른 한 명 부산에서 서울",
            TripConditions("부산", "서울", passengers = PassengerCounts(adult = 1, infant = 1))),
        EvalCase("H20", "승객", "저 혼자 갈 거예요, 서울에서 대구", TripConditions("서울", "대구"), unresolved = true),
        EvalCase("H21", "승객", "할아버지랑 할머니 두 분, 서울에서 안동", TripConditions("서울", "안동", passengers = PassengerCounts(senior = 2))),
        EvalCase("H22", "승객", "세 명이 가요 부산에서 서울", TripConditions("부산", "서울"), unresolved = true),
        EvalCase("H23", "승객", "중증 장애인 한 명이랑 보호자 어른 한 명, 서울에서 대전",
            TripConditions("서울", "대전", passengers = PassengerCounts(adult = 1, severeDisability = 1))),
        // 객실·좌석·열차
        EvalCase("H24", "좌석", "KTX 특실 창가로 서울에서 부산",
            TripConditions("서울", "부산", trainType = TrainType.KTX, cabinClass = CabinClass.SPECIAL, seatPosition = SeatPosition.WINDOW)),
        EvalCase("H25", "좌석", "무궁화 일반실 통로 쪽 자리, 대전에서 대구",
            TripConditions("대전", "대구", trainType = TrainType.MUGUNGHWA, cabinClass = CabinClass.STANDARD, seatPosition = SeatPosition.AISLE)),
        EvalCase("H26", "열차", "ITX 청춘 타고 용산에서 춘천", TripConditions("용산", "춘천", trainType = TrainType.ITX_CHEONGCHUN)),
        EvalCase("H27", "열차", "ITX 마음으로 서울에서 대전", TripConditions("서울", "대전", trainType = TrainType.SAEMAEUL_ITX)),
        EvalCase("H28", "좌석", "역방향은 싫어요 순방향으로, 서울에서 부산",
            TripConditions("서울", "부산", seatDirection = SeatDirection.FORWARD)),
        EvalCase("H29", "열차", "열차 종류는 상관없고 서울에서 전주", TripConditions("서울", "전주", trainType = TrainType.ALL)),
        EvalCase("H30", "좌석", "창측 내측 아무거나 괜찮아요, 부산에서 서울",
            TripConditions("부산", "서울", seatPosition = SeatPosition.ANY)),
        EvalCase("H31", "열차", "203번 열차로 내일 서울에서 부산", seoulBusanTomorrow.copy(trainNumber = "203")),
        // 표현 불가 조건
        EvalCase("H33", "미해결", "서울에서 부산 가는데 휠체어석 있는 걸로", TripConditions("서울", "부산"), unresolved = true),
        EvalCase("H34", "미해결", "대전 거쳐서 서울에서 목포", TripConditions("서울", "목포"), unresolved = true),
        EvalCase("H35", "미해결", "부산에서 서울 가는 제일 빠른 거", TripConditions("부산", "서울"), unresolved = true),
        EvalCase("H36", "미해결", "내일 서울에서 부산 가는 거 제일 싼 걸로", seoulBusanTomorrow, unresolved = true),
        // 구어·음성 인식 오류
        EvalCase("H37", "구어", "어 그 내일 부 산 에서 서 울 가는 거요", TripConditions("부산", "서울", "2026-11-11")),
        EvalCase("H38", "구어", "모래 대구서 서울", TripConditions("대구", "서울", "2026-11-12")),
        EvalCase("H39", "구어", "할머니 혼자 내일 광주송정에서 용산 가세요",
            TripConditions("광주송정", "용산", "2026-11-11", passengers = PassengerCounts(senior = 1))),
        EvalCase("H40", "구어", "내일 서울 부산", seoulBusanTomorrow, unresolved = null),
        // 멀티턴: 질문 답변
        EvalCase("HM01", "멀티턴", "용산에서 출발할게요", TripConditions("용산", "전주"),
            previous = prev(TripConditions(arrivalStation = "전주")), answeringField = "departureStation"),
        EvalCase("HM02", "멀티턴", "아침 아홉 시 반부터요", yongsanIksanTomorrow.copy(departureAfter = "09:30"),
            previous = prev(yongsanIksanTomorrow), answeringField = "departureAfter"),
        EvalCase("HM03", "멀티턴", "이번 주 금요일이요", yongsanIksan.copy(travelDate = "2026-11-13"),
            previous = prev(yongsanIksan), answeringField = "travelDate"),
        EvalCase("HM04", "멀티턴", "어른 하나 아이 하나", yongsanIksanTomorrow.copy(passengers = PassengerCounts(adult = 1, child = 1)),
            previous = prev(yongsanIksanTomorrow), answeringField = "passengers"),
        EvalCase("HM05", "멀티턴", "세 명이요", yongsanIksanTomorrow, unresolved = true,
            previous = prev(yongsanIksanTomorrow), answeringField = "passengers"),
        EvalCase("HM10", "멀티턴", "상관없어요 아무 때나", seoulBusanTomorrow.copy(departureAfter = "00:00"),
            previous = prev(seoulBusanTomorrow), answeringField = "departureAfter"),
        EvalCase("HM11", "멀티턴", "세 시 이후로 해 주세요", seoulBusanTomorrow.copy(departureAfter = "15:00"),
            previous = prev(seoulBusanTomorrow, listOf("오후쯤")), answeringField = "unresolved"),
        EvalCase("HM12", "멀티턴", "경로 한 명이요", seoulBusanTomorrow.copy(passengers = PassengerCounts(senior = 1)),
            previous = prev(seoulBusanTomorrow), answeringField = "passengers"),
        // 멀티턴: 정정
        EvalCase("HM06", "정정", "출발역을 울산으로 바꿔 주세요", busanSeoulFull.copy(departureStation = "울산"), previous = prev(busanSeoulFull)),
        EvalCase("HM07", "정정", "시간을 오후 다섯 시 이후로 바꿀게요", busanSeoulFull.copy(departureAfter = "17:00"), previous = prev(busanSeoulFull)),
        EvalCase("HM08", "정정", "KTX 말고 새마을호로요", busanSeoulFull.copy(trainType = TrainType.SAEMAEUL_ITX), previous = prev(busanSeoulFull)),
        EvalCase("HM09", "정정", "날짜는 내일로 해 주세요", busanSeoulFull.copy(travelDate = "2026-11-11"), previous = prev(busanSeoulFull)),
    )
}
