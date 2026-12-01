package com.barohelp.app.ai

import com.barohelp.app.engine.CabinClass
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.SeatDirection
import com.barohelp.app.engine.SeatPosition
import com.barohelp.app.engine.TrainType
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation

/**
 * 두 번째 블라인드 평가 세트(단일 요청 104, 질문 답 25, 정정·철회 22). 정답은 guide/ai-integration.md 계약만 보고 정했다.
 * 프롬프트를 고친 사람이 문장을 보지 않은 상태로 처음 보는 문장 정답률을 재는 용도다. 이 세트의 실패를 보고
 * 프롬프트·코드 확인을 고치지 않는다. 고쳤다면 더 이상 블라인드 세트가 아니므로 그 사실을 기록하고 새 세트를 만든다.
 * 직접 작성한 합성 문장만 쓴다(실제 사용자 발화·녹음 아님). 고령 사용자의 말투·군말·음성 인식 띄어쓰기 오류를 흉내 냈다.
 * 기준 시각은 [TripEvalSet.REFERENCE](2026-11-10 화 10:00 KST). 이번 주는 11-09(월)~11-15(일), 다음 주는 11-16~11-22다.
 * 오전·오후를 말하지 않은 시각은 AI 담당 기본값(7~11시 오전, 12시 정오, 1~6시 오후)으로 채점한다.
 * 질문 답·정정의 정답은 이전 조건 중 바꾸지 않은 값을 유지한 전체 조건이다.
 */
object TripBlind2Set {
    private const val D10 = "2026-11-10"
    private const val D11 = "2026-11-11"
    private const val D12 = "2026-11-12"
    private const val D13 = "2026-11-13"
    private const val D14 = "2026-11-14"
    private const val D15 = "2026-11-15"

    private fun c(
        dep: String? = null, arr: String? = null, date: String? = null, time: String? = null,
        p: PassengerCounts? = null, train: TrainType? = null, no: String? = null,
        cabin: CabinClass? = null, pos: SeatPosition? = null, dir: SeatDirection? = null,
    ) = TripConditions(
        departureStation = dep, arrivalStation = arr, travelDate = date, departureAfter = time, passengers = p,
        trainType = train, trainNumber = no, cabinClass = cabin, seatPosition = pos, seatDirection = dir,
    )

    private fun p(adult: Int = 0, child: Int = 0, infant: Int = 0, senior: Int = 0, severe: Int = 0, mild: Int = 0) =
        PassengerCounts(adult = adult, child = child, infant = infant, senior = senior, severeDisability = severe, mildDisability = mild)

    private fun prev(c: TripConditions, unresolved: List<String> = emptyList()) = TripInterpretation(c, unresolved)

    // 질문 답에 쓰는 이전 조건
    private val gwangmyeongYeosu = c("광명", "여수엑스포")
    private val cheonanasanBusanThu = c("천안아산", "부산", D12)
    private val suwonMokpoSat = c("수원", "목포", D14, "09:00")

    // 정정·철회에 쓰는 이전 조건
    private val e1 = c("용산", "순천", "2026-11-17", "08:00", p(senior = 2), TrainType.KTX)
    private val e2 = c("동대구", "행신", D13, "13:30", p(adult = 1, child = 1), cabin = CabinClass.STANDARD, pos = SeatPosition.WINDOW)
    private val e3 = c("청량리", "안동", D11, "07:00", p(adult = 2), TrainType.KTX, dir = SeatDirection.FORWARD)
    private val e4 = c("서대전", "익산", D15, "15:00", p(senior = 1), TrainType.MUGUNGHWA, no = "1401")

    val cases: List<EvalCase> = listOf(
        // 역
        EvalCase("B001", "역", "김천에서 서울 가는 기차 있어요?", c("김천", "서울")),
        EvalCase("B002", "역", "울진 가려는데 강릉에서 출발해요", c("강릉", "울진")),
        EvalCase("B003", "역", "영천역에서 출발해서 동대구까지", c("영천", "동대구")),
        EvalCase("B004", "역", "분천에서 타고 영주에서 내릴 거예요", c("분천", "영주")),
        EvalCase("B005", "역", "마산에서 진주 가는 기차 좀 찾아 줘요", c("마산", "진주")),
        EvalCase("B006", "역", "민둥산 가는 기차요, 청량리에서", c("청량리", "민둥산")),
        EvalCase("B007", "역", "동해역에서 부전역 가요", c("동해", "부전")),
        EvalCase("B008", "역", "신해운대에서 포항으로 가요", c("신해운대", "포항")),
        EvalCase("B009", "역", "계룡에서 용산까지 올라가려고 해요", c("계룡", "용산")),
        EvalCase("B010", "역", "증평에서 대전으로 가요", c("증평", "대전")),
        EvalCase("B011", "역", "구포에서 탈 건데 대구 가요", c("구포", "대구")),
        EvalCase("B012", "역", "장성 가는 기차 알아보는 중이에요, 용산 출발", c("용산", "장성")),
        EvalCase("B013", "역", "삼척에서 출발하려고요", c(dep = "삼척")),
        EvalCase("B014", "역", "춘천으로 갈 건데요", c(arr = "춘천")),
        EvalCase("B015", "역", "광양에서 부전 가는 기차", c("광양", "부전")),
        EvalCase("B016", "역", "횡성에서 타서 청량리에서 내려요", c("횡성", "청량리")),
        EvalCase("B017", "역", "서울 가는 거요 오송 출발로", c("오송", "서울")),
        EvalCase("B018", "역", "진영에서 서울로 올라가는데요", c("진영", "서울")),
        EvalCase("B019", "역", "충주에서 부발 가는 기차", c("충주", "부발")),
        EvalCase("B020", "역", "용산역에서 곡성 내려가는 기차 시간 좀 보려고요", c("용산", "곡성")),
        // 날짜
        EvalCase("B021", "날짜", "다음 주 수요일 전주에서 용산", c("전주", "용산", "2026-11-18")),
        EvalCase("B022", "날짜", "토요일에 서울에서 경주 가요", c("서울", "경주", D14)),
        EvalCase("B023", "날짜", "이십팔 일에 대전에서 강릉", c("대전", "강릉", "2026-11-28")),
        EvalCase("B024", "날짜", "12월 2일 수원에서 여수엑스포", c("수원", "여수엑스포", "2026-12-02")),
        EvalCase("B025", "날짜", "사흘 뒤에 울산에서 광명", c("울산", "광명", D13)),
        EvalCase("B026", "날짜", "일주일 뒤에 목포에서 서울 올라가요", c("목포", "서울", "2026-11-17")),
        EvalCase("B027", "날짜", "이달 말일 날 부산에서 대전", c("부산", "대전", "2026-11-30")),
        EvalCase("B028", "날짜", "성탄절에 강릉에서 서울", c("강릉", "서울", "2026-12-25")),
        EvalCase("B029", "날짜", "오늘 남원에서 용산 가야 돼요", c("남원", "용산", D10)),
        EvalCase("B030", "날짜", "다다음 주 금요일 익산에서 서울", c("익산", "서울", "2026-11-27")),
        EvalCase("B031", "날짜", "금요일 말고 그다음 날 동대구에서 수원", c("동대구", "수원", D14)),
        EvalCase("B032", "날짜", "다음 주 화요일이나 수요일에 서울에서 진주", c("서울", "진주"), unresolved = true),
        EvalCase("B033", "날짜", "12월 중순쯤 서울에서 부산 가려고요", c("서울", "부산"), unresolved = true),
        EvalCase("B034", "날짜", "11월 19일 목요일 천안아산에서 동대구", c("천안아산", "동대구", "2026-11-19")),
        EvalCase("B035", "날짜", "다음 달 첫째 주 토요일 구미에서 서울", c("구미", "서울", "2026-12-05")),
        // 시간
        EvalCase("B036", "시간", "내일 오후 한 시 반 넘어서 오송에서 부산", c("오송", "부산", D11, "13:30")),
        EvalCase("B037", "시간", "모레 아침 여섯 시 사십 분 이후 행신에서 동대구", c("행신", "동대구", D12, "06:40")),
        EvalCase("B038", "시간", "글피 저녁 일곱 시 이후로 부산에서 수원", c("부산", "수원", D13, "19:00")),
        EvalCase("B039", "시간", "오늘 밤 아홉 시 넘어서 대전에서 용산", c("대전", "용산", D10, "21:00")),
        EvalCase("B040", "시간", "내일 열네 시 삼십 분 이후 광명에서 울산", c("광명", "울산", D11, "14:30")),
        EvalCase("B041", "시간", "토요일 다섯 시 이후 서울에서 공주", c("서울", "공주", D14, "17:00")),
        EvalCase("B042", "시간", "내일 7시 넘어서 청량리에서 단양", c("청량리", "단양", D11, "07:00")),
        EvalCase("B043", "시간", "모레 12시 반 이후로 대구에서 오송", c("대구", "오송", D12, "12:30")),
        EvalCase("B044", "시간", "내일 오전 열한 시 이후 익산에서 광주송정", c("익산", "광주송정", D11, "11:00")),
        EvalCase("B045", "시간", "다음 주 월요일 새벽 네 시 반 이후 부산에서 서울", c("부산", "서울", "2026-11-16", "04:30")),
        EvalCase("B046", "시간", "오늘 아침 여덟 시 이후 수원에서 천안", c("수원", "천안", D10, "08:00")),
        EvalCase("B047", "시간", "내일 동대구에서 부산 가는데 시간은 안 따질게요", c("동대구", "부산", D11, "00:00")),
        EvalCase("B048", "시간", "모레 순천에서 용산, 언제 출발하든 괜찮아요", c("순천", "용산", D12, "00:00")),
        EvalCase("B049", "시간", "내일 점심때쯤 출발하는 걸로 서울에서 대전", c("서울", "대전", D11), unresolved = true),
        EvalCase("B050", "시간", "내일 오후 다섯 시 전에는 출발해야 돼요, 강릉에서 청량리", c("강릉", "청량리", D11), unresolved = true),
        EvalCase("B051", "시간", "모레 오전 아홉 시에서 열한 시 사이 대전에서 부산", c("대전", "부산", D12), unresolved = true),
        EvalCase("B052", "시간", "내일 오후 세 시 십 분부터 영등포에서 천안아산", c("영등포", "천안아산", D11, "15:10")),
        // 승객
        EvalCase("B053", "승객", "어른 셋이 같이 가요, 오송에서 목포", c("오송", "목포", p = p(adult = 3))),
        EvalCase("B054", "승객", "경로 셋에 어른 하나요, 대구에서 수원", c("대구", "수원", p = p(adult = 1, senior = 3))),
        EvalCase("B055", "승객", "유아 둘이랑 성인 한 명, 서울에서 광주송정", c("서울", "광주송정", p = p(adult = 1, infant = 2))),
        EvalCase("B056", "승객", "어린이 두 명만 타요, 부산에서 울산", c("부산", "울산", p = p(child = 2))),
        EvalCase("B057", "승객", "나 일흔다섯이고 혼자 가는 거예요, 대전에서 목포", c("대전", "목포", p = p(senior = 1))),
        EvalCase("B058", "승객", "우리 영감이랑 나랑 둘이 가요, 전주에서 용산", c("전주", "용산"), unresolved = true),
        EvalCase("B059", "승객", "경증 장애인 한 명이랑 어른 두 명, 청량리에서 원주", c("청량리", "원주", p = p(adult = 2, mild = 1))),
        EvalCase("B060", "승객", "중증 장애인 두 명이요, 부산에서 대구", c("부산", "대구", p = p(severe = 2))),
        EvalCase("B061", "승객", "어른 2매요 수원에서 대전", c("수원", "대전", p = p(adult = 2))),
        EvalCase("B062", "승객", "경로 한 장 어른 한 장, 익산에서 서울", c("익산", "서울", p = p(adult = 1, senior = 1))),
        EvalCase("B063", "승객", "애들 셋 데리고 가요 서울에서 강릉", c("서울", "강릉"), unresolved = true),
        EvalCase("B064", "승객", "손님 네 분이요, 동대구에서 서울", c("동대구", "서울"), unresolved = true),
        EvalCase("B065", "승객", "어른 둘, 경로 둘, 아기 하나 해서 다섯이요, 서울에서 부산",
            c("서울", "부산", p = p(adult = 2, infant = 1, senior = 2))),
        EvalCase("B066", "승객", "할아버지 두 분이랑 초등학생 손자 하나, 대전에서 강릉", c("대전", "강릉", p = p(child = 1, senior = 2))),
        EvalCase("B067", "승객", "노인 우대 두 명이요 천안에서 부산", c("천안", "부산", p = p(senior = 2))),
        // 열차
        EvalCase("B068", "열차", "케이티엑스로 수원에서 부산", c("수원", "부산", train = TrainType.KTX)),
        EvalCase("B069", "열차", "천안에서 영동까지 무궁화 타고 갈래요", c("천안", "영동", train = TrainType.MUGUNGHWA)),
        EvalCase("B070", "열차", "ITX 새마을 타고 수원에서 김천", c("수원", "김천", train = TrainType.SAEMAEUL_ITX)),
        EvalCase("B071", "열차", "청량리에서 춘천까지 아이티엑스 청춘으로", c("청량리", "춘천", train = TrainType.ITX_CHEONGCHUN)),
        EvalCase("B072", "열차", "KTX 열차 번호 017번, 부산에서 서울", c("부산", "서울", train = TrainType.KTX, no = "017")),
        EvalCase("B073", "열차", "무궁화 1307번으로 순천에서 여수엑스포", c("순천", "여수엑스포", train = TrainType.MUGUNGHWA, no = "1307")),
        EvalCase("B074", "열차", "기차는 뭐든 괜찮아요 김천구미에서 서울", c("김천구미", "서울", train = TrainType.ALL)),
        EvalCase("B075", "열차", "새마을이랑 무궁화 둘 중에 아무거나, 대전에서 대구", c("대전", "대구"), unresolved = true),
        // 좌석
        EvalCase("B076", "좌석", "창 쪽 자리로 주세요 포항에서 서울", c("포항", "서울", pos = SeatPosition.WINDOW)),
        EvalCase("B077", "좌석", "복도 쪽이 편해요, 대구에서 대전", c("대구", "대전", pos = SeatPosition.AISLE)),
        EvalCase("B078", "좌석", "가는 방향 보고 앉는 자리로, 울산에서 서울", c("울산", "서울", dir = SeatDirection.FORWARD)),
        EvalCase("B079", "좌석", "특실로 하고 복도 쪽, 방향은 상관없어요, 서울에서 부산",
            c("서울", "부산", cabin = CabinClass.SPECIAL, pos = SeatPosition.AISLE, dir = SeatDirection.ANY)),
        EvalCase("B080", "좌석", "일반실이면 돼요 창가로, 목포에서 용산", c("목포", "용산", cabin = CabinClass.STANDARD, pos = SeatPosition.WINDOW)),
        EvalCase("B081", "좌석", "좌석 방향은 앞이든 뒤든 괜찮아요, 광명에서 대구", c("광명", "대구", dir = SeatDirection.ANY)),
        EvalCase("B082", "좌석", "객실은 특실이든 일반실이든 아무거나, 서울에서 전주", c("서울", "전주", cabin = CabinClass.ANY)),
        EvalCase("B083", "좌석", "우등실 자리로 대전에서 부산 가는 무궁화", c("대전", "부산", train = TrainType.MUGUNGHWA, cabin = CabinClass.SUPERIOR)),
        EvalCase("B084", "좌석", "거꾸로 가는 자리로 해 주세요, 천안아산에서 울산", c("천안아산", "울산", dir = SeatDirection.BACKWARD)),
        EvalCase("B085", "좌석", "KTX 일반실 순방향에 통로 쪽, 부산에서 광명",
            c("부산", "광명", train = TrainType.KTX, cabin = CabinClass.STANDARD, pos = SeatPosition.AISLE, dir = SeatDirection.FORWARD)),
        // 표현할 수 없는 조건
        EvalCase("B086", "미해결", "서울에서 대구 가는데 강아지 데리고 타요", c("서울", "대구"), unresolved = true),
        EvalCase("B087", "미해결", "용산에서 춘천 ITX 청춘 2층 자리로", c("용산", "춘천", train = TrainType.ITX_CHEONGCHUN), unresolved = true),
        EvalCase("B088", "미해결", "대전에서 목포 가는데 오송에서 갈아타도 돼요", c("대전", "목포"), unresolved = true),
        EvalCase("B089", "미해결", "서울에서 부산, 마일리지로 결제할래요", c("서울", "부산"), unresolved = true),
        EvalCase("B090", "미해결", "청량리에서 강릉 가는데 자유석으로", c("청량리", "강릉"), unresolved = true),
        EvalCase("B091", "미해결", "수원에서 대전, 앞쪽 칸으로 주세요", c("수원", "대전"), unresolved = true),
        EvalCase("B092", "미해결", "서울에서 여수엑스포, 돌아오는 표도 같이 해 줘요", c("서울", "여수엑스포"), unresolved = true),
        EvalCase("B093", "미해결", "용산에서 광주송정 가는데 화장실 가까운 자리로", c("용산", "광주송정"), unresolved = true),
        EvalCase("B094", "미해결", "오송에서 서울 가는데 일행이랑 붙어 앉게 해 줘요", c("오송", "서울"), unresolved = true),
        EvalCase("B095", "미해결", "천안아산에서 부산 가는데 테이블 있는 자리로", c("천안아산", "부산"), unresolved = true),
        // 구어·음성 인식
        EvalCase("B096", "구어", "어 그 뭐시냐 낼 목포서 용산 올라갈라는디", c("목포", "용산", D11)),
        EvalCase("B097", "구어", "부 전 에서 동 해 가는 거", c("부전", "동해")),
        EvalCase("B098", "구어", "여수 엑스포에서 용산 역", c("여수엑스포", "용산")),
        EvalCase("B099", "구어", "모레 아침 아홉시 반 넘어가 진주서 서울 가는 거 있나", c("진주", "서울", D12, "09:30")),
        EvalCase("B100", "구어", "우리 엄니 혼자 가시는디 경로여, 정읍서 용산", c("정읍", "용산", p = p(senior = 1))),
        EvalCase("B101", "구어", "음 저기 그 케이티엑스 있잖아 그걸로 천안 아산에서 부산", c("천안아산", "부산", train = TrainType.KTX)),
        EvalCase("B102", "구어", "아이고 내일 그 광명에서 말이여 동대구 가는 표", c("광명", "동대구", D11)),
        EvalCase("B103", "구어", "서울역이요 서울역에서 대전역 대전역", c("서울", "대전")),
        EvalCase("B104", "구어", "어 오늘 오후 네시 이후로 김천 구미에서 서울", c("김천구미", "서울", D10, "16:00")),
        // 질문에 대한 답
        EvalCase("BM01", "멀티턴", "음 저는 울산에서 탑니다", c("울산", "경주"), previous = prev(c(arr = "경주")), answeringField = "departureStation"),
        EvalCase("BM02", "멀티턴", "여기 원주예요, 원주역", c("원주", "강릉", D14), previous = prev(c(arr = "강릉", date = D14)), answeringField = "departureStation"),
        EvalCase("BM03", "멀티턴", "전주까지만 가면 돼요", c("익산", "전주"), previous = prev(c(dep = "익산")), answeringField = "arrivalStation"),
        EvalCase("BM04", "멀티턴", "포항 갑니다", c("부산", "포항", p = p(senior = 1)), previous = prev(c(dep = "부산", p = p(senior = 1))), answeringField = "arrivalStation"),
        EvalCase("BM05", "멀티턴", "아 서울 말고 영등포에서 탈 거고요, 가는 데는 천안", c("영등포", "천안"),
            previous = prev(c(dep = "서울")), answeringField = "arrivalStation"),
        EvalCase("BM06", "멀티턴", "글쎄 목요일에 갈 거야", gwangmyeongYeosu.copy(travelDate = D12), previous = prev(gwangmyeongYeosu), answeringField = "travelDate"),
        EvalCase("BM07", "멀티턴", "다음 주 일요일이요", gwangmyeongYeosu.copy(travelDate = "2026-11-22"), previous = prev(gwangmyeongYeosu), answeringField = "travelDate"),
        EvalCase("BM08", "멀티턴", "이십육 일이요", gwangmyeongYeosu.copy(travelDate = "2026-11-26"), previous = prev(gwangmyeongYeosu), answeringField = "travelDate"),
        EvalCase("BM09", "멀티턴", "사흘 뒤에요", gwangmyeongYeosu.copy(travelDate = D13), previous = prev(gwangmyeongYeosu), answeringField = "travelDate"),
        EvalCase("BM10", "멀티턴", "토요일 아침 여덟 시 반 넘어서요", gwangmyeongYeosu.copy(travelDate = D14, departureAfter = "08:30"),
            previous = prev(gwangmyeongYeosu), answeringField = "travelDate"),
        EvalCase("BM11", "멀티턴", "오후 세 시 사십 분 이후로 해 줘요", cheonanasanBusanThu.copy(departureAfter = "15:40"),
            previous = prev(cheonanasanBusanThu), answeringField = "departureAfter"),
        EvalCase("BM12", "멀티턴", "아침 일곱 시부터요", cheonanasanBusanThu.copy(departureAfter = "07:00"),
            previous = prev(cheonanasanBusanThu), answeringField = "departureAfter"),
        EvalCase("BM13", "멀티턴", "언제 가든 상관없어요", cheonanasanBusanThu.copy(departureAfter = "00:00"),
            previous = prev(cheonanasanBusanThu), answeringField = "departureAfter"),
        EvalCase("BM14", "멀티턴", "저녁 무렵에요", cheonanasanBusanThu, unresolved = true,
            previous = prev(cheonanasanBusanThu), answeringField = "departureAfter"),
        EvalCase("BM15", "멀티턴", "10시 반 이후", cheonanasanBusanThu.copy(departureAfter = "10:30"),
            previous = prev(cheonanasanBusanThu), answeringField = "departureAfter"),
        EvalCase("BM16", "멀티턴", "다섯 시 이전에 출발하는 거요", cheonanasanBusanThu, unresolved = true,
            previous = prev(cheonanasanBusanThu), answeringField = "departureAfter"),
        EvalCase("BM17", "멀티턴", "경로 우대 받는 사람 셋이요", suwonMokpoSat.copy(passengers = p(senior = 3)),
            previous = prev(suwonMokpoSat), answeringField = "passengers"),
        EvalCase("BM18", "멀티턴", "어른 하나, 어린이 하나, 아기 하나", suwonMokpoSat.copy(passengers = p(adult = 1, child = 1, infant = 1)),
            previous = prev(suwonMokpoSat), answeringField = "passengers"),
        EvalCase("BM19", "멀티턴", "우리 내외 둘이요", suwonMokpoSat, unresolved = true,
            previous = prev(suwonMokpoSat), answeringField = "passengers"),
        EvalCase("BM20", "멀티턴", "중증 장애 있는 아들이랑 나", suwonMokpoSat, unresolved = true,
            previous = prev(suwonMokpoSat), answeringField = "passengers"),
        EvalCase("BM21", "멀티턴", "여섯 시 넘어서 출발하면 돼요", c("목포", "광명", D12, "18:00"),
            previous = prev(c("목포", "광명", D12), listOf("저녁쯤")), answeringField = "unresolved"),
        EvalCase("BM22", "멀티턴", "환승은 됐어요, 바로 가는 걸로요", c("서울", "목포"),
            previous = prev(c("서울", "목포"), listOf("환승 가능")), answeringField = "unresolved"),
        EvalCase("BM23", "멀티턴", "어른 둘에 경로 하나", c("천안", "부산", D13, p = p(adult = 2, senior = 1)),
            previous = prev(c("천안", "부산", D13), listOf("세 명")), answeringField = "passengers"),
        EvalCase("BM24", "멀티턴", "성인 하나요", c("서울", "부산", D11, p = p(adult = 1)), unresolved = true,
            previous = prev(c("서울", "부산", D11), listOf("휠체어석")), answeringField = "passengers"),
        EvalCase("BM25", "멀티턴", "그럼 저녁 일곱 시 이후로 다시 봐 주세요", c("서울", "대구", D11, "19:00", p(adult = 1), TrainType.KTX),
            previous = prev(c("서울", "대구", D11, "20:00", p(adult = 1), TrainType.KTX)), answeringField = "conditions"),
        // 정정
        EvalCase("BM26", "정정", "순천 말고 여천에서 내릴래요", e1.copy(arrivalStation = "여천"), previous = prev(e1)),
        EvalCase("BM27", "정정", "출발은 용산 말고 광명에서 할게요", e1.copy(departureStation = "광명"), previous = prev(e1)),
        EvalCase("BM28", "정정", "하루 미뤄서 수요일로 해 주세요", e1.copy(travelDate = "2026-11-18"), previous = prev(e1)),
        EvalCase("BM29", "정정", "여덟 시 말고 열 시 반 넘어서요", e1.copy(departureAfter = "10:30"), previous = prev(e1)),
        EvalCase("BM30", "정정", "어른 한 명도 같이 가게 됐어요", e1.copy(passengers = p(adult = 1, senior = 2)), previous = prev(e1)),
        EvalCase("BM31", "정정", "경로 한 명은 빼 주세요", e1.copy(passengers = p(senior = 1)), previous = prev(e1)),
        EvalCase("BM32", "정정", "행신까지 말고 서울역에서 내릴게요", e2.copy(arrivalStation = "서울"), previous = prev(e2)),
        EvalCase("BM33", "정정", "날짜를 이번 주 일요일로 옮겨 주세요", e2.copy(travelDate = D15), previous = prev(e2)),
        EvalCase("BM34", "정정", "창가 말고 복도 쪽으로 해 주세요", e2.copy(seatPosition = SeatPosition.AISLE), previous = prev(e2)),
        EvalCase("BM35", "정정", "일반실 말고 우등실로 해 줘요", e2.copy(cabinClass = CabinClass.SUPERIOR), previous = prev(e2)),
        EvalCase("BM36", "정정", "아 그리고 앞을 보고 가는 방향으로 앉고 싶어요", e2.copy(seatDirection = SeatDirection.FORWARD), previous = prev(e2)),
        EvalCase("BM37", "정정", "아이 표는 빼 주세요", e2.copy(passengers = p(adult = 1)), previous = prev(e2)),
        EvalCase("BM38", "정정", "거꾸로예요, 안동에서 청량리로 올라가는 거", e3.copy(departureStation = "안동", arrivalStation = "청량리"), previous = prev(e3)),
        EvalCase("BM39", "정정", "모레로 바꿀게요, 시간은 그대로 두고요", e3.copy(travelDate = D12), previous = prev(e3)),
        EvalCase("BM40", "정정", "기차는 무궁화로 할게요, 싸니까", e3.copy(trainType = TrainType.MUGUNGHWA), previous = prev(e3)),
        EvalCase("BM41", "정정", "아 그리고 중간에 갈아타도 괜찮아요", e3, unresolved = true, previous = prev(e3)),
        EvalCase("BM42", "정정", "경로로 한 명 늘었어요", e3.copy(passengers = p(adult = 2, senior = 1)), previous = prev(e3)),
        EvalCase("BM43", "정정", "1401번 말고 1405번 열차로요", e4.copy(trainNumber = "1405"), previous = prev(e4)),
        EvalCase("BM44", "정정", "일주일 늦춰 주세요", e1.copy(travelDate = "2026-11-24"), previous = prev(e1)),
        // 철회
        EvalCase("BM45", "철회", "열차 번호는 지워 주세요, 무궁화면 아무거나 돼요", e4.copy(trainNumber = null), previous = prev(e4)),
        EvalCase("BM46", "철회", "창가 얘기는 없던 걸로 해 주세요", e2.copy(seatPosition = null), previous = prev(e2)),
        EvalCase("BM47", "철회", "시간은 비워 두세요, 나중에 달력에서 고를게요", e1.copy(departureAfter = null), previous = prev(e1)),
    )
}
