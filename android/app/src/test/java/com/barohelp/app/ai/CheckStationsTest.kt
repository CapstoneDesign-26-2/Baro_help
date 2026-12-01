package com.barohelp.app.ai

import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 출발역·도착역을 발화의 역 이름으로 확인하는 규칙을 검사한다. 합성 문장만 쓴다. */
class CheckStationsTest {
    private fun interp(dep: String?, arr: String?) = TripInterpretation(TripConditions(dep, arr))
    private fun check(text: String, dep: String?, arr: String?, previous: TripConditions? = null, answering: String? = null) =
        checkStations(text, previous, interp(dep, arr), answering).conditions.let { it.departureStation to it.arrivalStation }

    @Test
    fun stationListIsReadFromResource() {
        val names = KorailStations.names
        assertEquals(344, names.size)
        assertEquals(true, names.containsAll(listOf("천안아산", "여수엑스포", "구례구", "진부", "포항", "김천구미")))
        // 흔한 낱말과 같은 역 이름은 생성 스크립트가 걸렀고, 수도권 전철역은 원본(TAGO 기차역)에 없다
        assertEquals(false, names.any { it in setOf("다시", "음성", "강남구청", "여수EXPO") || it.startsWith("#") })
    }

    @Test
    fun mentionsAreFoundWithRoles() {
        assertEquals(
            listOf(StationMention("부산", StationRole.DEPARTURE), StationMention("서울", StationRole.ARRIVAL)),
            stationMentions("부산에서 서울로 가요"),
        )
        // 음성 인식 공백, 역 접미사, 더 긴 이름 우선
        assertEquals(listOf(StationMention("대전", StationRole.DEPARTURE), StationMention("서울", StationRole.ARRIVAL)), stationMentions("내일 대 전 에서 서울 가는 표"))
        assertEquals(listOf(StationMention("천안아산", StationRole.ARRIVAL)), stationMentions("천안아산역을 오후 5시까지 가야해"))
        assertEquals(listOf("부산", "진주"), stationMentions("부산 진주").map { it.name })
        assertEquals(listOf("김천구미"), stationMentions("김천구미에서").map { it.name })
        // 낱말 중간·흔한 낱말은 역으로 보지 않는다
        assertEquals(emptyList<StationMention>(), stationMentions("다시 말할게요 시간은 상관없어요"))
        assertEquals(listOf("서울"), stationMentions("대신 서울역").map { it.name })
    }

    @Test
    fun truncatedOrSplitNameBecomesSpokenName() {
        assertEquals("천안아산" to "부산", check("모레 오전 열한 시 이후 천안아산에서 부산", "천안", "부산"))
        assertEquals("서울" to "여수엑스포", check("서울에서 여수엑스포", "서울", "여수"))
        assertEquals("원주" to "청량리", check("내일모레 원주에서 청량리", "남원주", "청량리"))
    }

    @Test
    fun dateWordAsStationIsDropped() {
        assertEquals("대전" to "서울", check("그 머냐 내일 대 전 에서 서울 가는 표 좀", "내일", "서울"))
        assertEquals(null to "서울", check("내일 서울 가요", "내일", "서울"))
    }

    @Test
    fun roleFollowsMarker() {
        assertEquals(null to "천안아산역", check("천안아산역을 오후 5시까지 가야해", "천안아산역", null))
        assertEquals(null to "천안아산", check("천안아산역을 오후 5시까지 가야해", "천안", "아산"))
        assertEquals(null to "오송", check("오송 가는 열차표 한 장 부탁해요", "오송", null))
        assertEquals("부산" to "서울", check("부산에서 서울로", "서울", "부산"))
        assertEquals("용산" to "구례구", check("구례구 쪽으로 내려가려는데 용산에서 출발", "용산", null))
        assertEquals("서울" to null, check("서울을 출발해서", null, "서울"))
    }

    @Test
    fun unchangedOrDirectlyNamedFieldsAreKept() {
        val kept = interp("부산", "서울")
        assertSame(kept, checkStations("부산에서 서울", null, kept))
        // 출발·도착 칸을 직접 말했거나 앱이 역을 물은 답이면 역할을 바꾸지 않는다
        assertEquals("수원" to null, check("출발역은 수원으로 해 주세요", "수원", null))
        assertEquals("원주" to "강릉", check("원주로요", "원주", "강릉", TripConditions(arrivalStation = "강릉"), "departureStation"))
        // 이전 값을 그대로 옮긴 칸은 발화에 없어도 둔다
        assertEquals("대구" to "수원", check("도착역을 수원으로 바꿔요", "대구", "수원", TripConditions("대구", "서울")))
        // 목록에 없는 이름은 그대로 둔다
        assertEquals("지제" to "부전", check("지제에서 부전", "지제", "부전"))
    }

    @Test
    fun viaStationIsNotDepartureOrArrival() {
        assertEquals(StationRole.VIA, stationMentions("동대구에서 환승해서 포항까지").first().role)
        // 환승역을 출발역에 넣었으면 되돌리고, 출발 표지가 붙은 역으로 채운다
        assertEquals("서울" to "포항", check("동대구에서 환승해서 포항까지, 서울에서 출발", "동대구", "포항"))
        assertEquals("서울" to null, check("대전 거쳐서 서울에서 목포", "대전", "서울"))
        assertEquals("수서" to "광주송정", check("오송 경유해서 수서에서 광주송정", "오송", "광주송정"))
        // 환승을 하지 않겠다는 말은 경유가 아니다
        assertEquals("서울" to "부산", check("서울에서 환승 없이 부산", "서울", "부산"))
    }
}
