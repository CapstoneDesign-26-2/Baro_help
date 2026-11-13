package com.barohelp.app.ai

import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.SeatPosition
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation

/**
 * 요청 해석 평가 세트. 직접 작성한 합성 문장만 쓴다(실제 사용자 발화·녹음 아님).
 * 기준 시각은 2026-11-10(화) 10:00 KST로 고정한다. 정답은 guide/ai-integration.md 계약을 따른다.
 * [EvalCase.unresolved]가 null이면 unresolved는 채점하지 않는다.
 */
data class EvalCase(
    val id: String,
    val category: String,
    val text: String,
    val expected: TripConditions,
    val unresolved: Boolean? = false,
    val previous: TripInterpretation? = null,
    val answeringField: String? = null,
)

object TripEvalSet {
    const val REFERENCE = "2026-11-10T10:00:00+09:00"

    private fun adult(n: Int) = PassengerCounts(adult = n)
    private fun senior(n: Int) = PassengerCounts(senior = n)
    private fun prev(c: TripConditions, unresolved: List<String> = emptyList()) = TripInterpretation(c, unresolved)

    private val seoulBusan = TripConditions(departureStation = "서울", arrivalStation = "부산")
    private val seoulBusanTomorrow = seoulBusan.copy(travelDate = "2026-11-11")
    private val d1 = seoulBusanTomorrow.copy(departureAfter = "14:00", passengers = adult(1), trainType = TrainType.KTX)

    val cases: List<EvalCase> = listOf(
        // 기본·역
        EvalCase("S01", "기본", "내일 서울에서 부산 가는 KTX, 오후 2시 이후로 어른 한 명", d1),
        EvalCase("S02", "기본", "모레 부산에서 서울 가고 싶어. 경로 한 명, 창가 자리",
            TripConditions("부산", "서울", "2026-11-12", passengers = senior(1), seatPosition = SeatPosition.WINDOW)),
        EvalCase("S03", "역", "부산 가는 기차표 끊어줘", TripConditions(arrivalStation = "부산")),
        EvalCase("S04", "역", "서울에서 대전", TripConditions("서울", "대전")),
        EvalCase("S05", "역", "대구로 가고 싶어요", TripConditions(arrivalStation = "대구")),
        EvalCase("S06", "역", "광주송정에서 출발해서 용산까지", TripConditions("광주송정", "용산")),
        // 날짜·시간
        EvalCase("S07", "시간", "11월 15일 9시 반 이후 동대구에서 서울",
            TripConditions("동대구", "서울", "2026-11-15", "09:30")),
        EvalCase("S08", "날짜", "이번 주 금요일 오전 10시 이후 서울에서 강릉",
            TripConditions("서울", "강릉", "2026-11-13", "10:00")),
        EvalCase("S09", "날짜", "다음 주 월요일 부산에서 서울", TripConditions("부산", "서울", "2026-11-16")),
        EvalCase("S10", "시간", "오늘 저녁 6시 이후 대전에서 서울", TripConditions("대전", "서울", "2026-11-10", "18:00")),
        EvalCase("S11", "시간", "내일 서울에서 부산, 시간은 상관없어요", seoulBusanTomorrow.copy(departureAfter = "00:00")),
        EvalCase("S12", "시간", "내일 오후쯤 출발하는 걸로 서울에서 광주송정",
            TripConditions("서울", "광주송정", "2026-11-11"), unresolved = true),
        EvalCase("S13", "시간", "내일 오후 3시 전에 서울에서 부산", seoulBusanTomorrow, unresolved = true),
        EvalCase("S34", "시간", "서울에서 부산으로 가는 12시 열차", seoulBusan.copy(departureAfter = "12:00")),
        EvalCase("S35", "시간", "내일 3시 기차로 대전에서 서울", TripConditions("대전", "서울", "2026-11-11", "15:00")),
        EvalCase("S36", "시간", "부산에서 서울 아침 8시 거", TripConditions("부산", "서울", departureAfter = "08:00")),
        EvalCase("S37", "시간", "서울에서 부산 6시 열차", seoulBusan.copy(departureAfter = "18:00")),
        // '네'로 시작하는 말과 '시'로 시작하는 낱말을 시각으로 읽지 않는지
        EvalCase("S38", "시간", "네, 시흥에서 부산 가요", TripConditions("시흥", "부산")),
        EvalCase("S39", "시간", "네 시흥에서 부산 가요", TripConditions("시흥", "부산")),
        EvalCase("S40", "시간", "한 시민인데요 서울에서 부산 가요", seoulBusan),
        // 승객
        EvalCase("S14", "승객", "어른 둘이랑 아이 하나, 서울에서 부산", seoulBusan.copy(passengers = PassengerCounts(adult = 2, child = 1))),
        EvalCase("S15", "승객", "경로 두 명이요 부산에서 서울", TripConditions("부산", "서울", passengers = senior(2))),
        EvalCase("S16", "승객", "두 명이요 서울에서 부산", seoulBusan, unresolved = true),
        EvalCase("S17", "승객", "혼자 가요, 서울에서 여수엑스포", TripConditions("서울", "여수엑스포"), unresolved = null),
        EvalCase("S18", "승객", "어르신 한 분이랑 어른 한 명 서울에서 부산",
            seoulBusan.copy(passengers = PassengerCounts(adult = 1, senior = 1))),
        EvalCase("S19", "승객", "노인 한 명 내일 대전에서 서울",
            TripConditions("대전", "서울", "2026-11-11", passengers = senior(1))),
        // 객실·좌석·열차
        EvalCase("S20", "좌석", "서울에서 부산 특실로, 어른 한 명", seoulBusan.copy(passengers = adult(1), cabinClass = CabinClass.SPECIAL)),
        EvalCase("S21", "좌석", "일반실 통로 쪽으로 서울에서 대구",
            TripConditions("서울", "대구", cabinClass = CabinClass.STANDARD, seatPosition = SeatPosition.AISLE)),
        EvalCase("S22", "좌석", "순방향 창가 자리로 부산에서 서울",
            TripConditions("부산", "서울", seatPosition = SeatPosition.WINDOW, seatDirection = SeatDirection.FORWARD)),
        EvalCase("S23", "좌석", "창가든 통로든 상관없어요 서울에서 부산", seoulBusan.copy(seatPosition = SeatPosition.ANY)),
        EvalCase("S24", "열차", "무궁화호로 서울에서 천안", TripConditions("서울", "천안", trainType = TrainType.MUGUNGHWA)),
        EvalCase("S25", "열차", "새마을호 타고 대전에서 서울", TripConditions("대전", "서울", trainType = TrainType.SAEMAEUL_ITX)),
        EvalCase("S26", "열차", "기차 종류는 아무거나 괜찮아요 서울에서 부산", seoulBusan.copy(trainType = TrainType.ALL)),
        EvalCase("S27", "열차", "내일 KTX 101번 열차로 서울에서 부산",
            seoulBusanTomorrow.copy(trainType = TrainType.KTX, trainNumber = "101")),
        // STT·구어
        EvalCase("S28", "구어", "내일 서울 역에서 부 산 가는 표", seoulBusanTomorrow),
        EvalCase("S29", "구어", "낼 부산서 서울 올라가는 거", TripConditions("부산", "서울", "2026-11-11")),
        EvalCase("S30", "구어", "할머니가 모레 대전 가셔야 되는데 서울에서요, 경로 한 명",
            TripConditions("서울", "대전", "2026-11-12", passengers = senior(1))),
        // 표현 불가 조건
        EvalCase("S31", "미해결", "서울에서 부산, 환승해도 괜찮아", seoulBusan, unresolved = true),
        EvalCase("S32", "미해결", "유아동반석으로 서울에서 부산", seoulBusan, unresolved = true),
        EvalCase("S33", "미해결", "내일 서울에서 부산 가는데 10호차 9B 자리로", seoulBusanTomorrow, unresolved = true),
        // 멀티턴: 질문 답변
        EvalCase("M01", "멀티턴", "서울역이요", seoulBusan,
            previous = prev(TripConditions(arrivalStation = "부산")), answeringField = "departureStation"),
        EvalCase("M02", "멀티턴", "시간은 상관없어", seoulBusanTomorrow.copy(departureAfter = "00:00"),
            previous = prev(seoulBusanTomorrow), answeringField = "departureAfter"),
        EvalCase("M03", "멀티턴", "나랑 남편, 둘 다 경로야", seoulBusanTomorrow.copy(passengers = senior(2)),
            previous = prev(seoulBusanTomorrow), answeringField = "passengers"),
        EvalCase("M04", "멀티턴", "두 명이요", seoulBusanTomorrow, unresolved = true,
            previous = prev(seoulBusanTomorrow), answeringField = "passengers"),
        EvalCase("M05", "멀티턴", "어른 한 명이요", seoulBusanTomorrow.copy(passengers = adult(1)),
            previous = prev(seoulBusanTomorrow), answeringField = "passengers"),
        EvalCase("M06", "멀티턴", "내일이요", seoulBusanTomorrow,
            previous = prev(seoulBusan), answeringField = "travelDate"),
        EvalCase("M07", "멀티턴", "오후 4시 이후로", d1.copy(departureAfter = "16:00"),
            previous = prev(d1), answeringField = "departureAfter"),
        EvalCase("M08", "멀티턴", "오후 2시 이후면 돼요", TripConditions("서울", "광주송정", "2026-11-11", "14:00"),
            previous = prev(TripConditions("서울", "광주송정", "2026-11-11"), listOf("오후쯤")), answeringField = "unresolved"),
        EvalCase("M12", "멀티턴", "12시요", seoulBusanTomorrow.copy(departureAfter = "12:00"),
            previous = prev(seoulBusanTomorrow), answeringField = "departureAfter"),
        // 고정 선택지 문구('시간은 상관없어요')와 다른 표현
        EvalCase("M13", "멀티턴", "시간 상관없어요", seoulBusanTomorrow.copy(departureAfter = "00:00"),
            previous = prev(seoulBusanTomorrow), answeringField = "departureAfter"),
        // 안전장치가 남긴 시각 질문에 답한 경우
        EvalCase("M14", "멀티턴", "12시 이후", seoulBusanTomorrow.copy(departureAfter = "12:00"),
            previous = prev(seoulBusanTomorrow, listOf("12시")), answeringField = "unresolved"),
        // 멀티턴: 정정
        EvalCase("M09", "정정", "아니 부산 말고 대구로", d1.copy(arrivalStation = "대구"), previous = prev(d1)),
        EvalCase("M10", "정정", "날짜를 모레로 바꿔줘", d1.copy(travelDate = "2026-11-12"), previous = prev(d1)),
        EvalCase("M11", "정정", "특실로 해줘", d1.copy(cabinClass = CabinClass.SPECIAL), previous = prev(d1)),
    )
}
