package com.barohelp.app.session

import com.barohelp.app.engine.*
import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class TripConditionPolicyTest {
    private val now = instant("2026-11-05 13:20:30")
    private val complete = TripConditions("서울", "부산", "2026-11-06", "09:30", PassengerCounts(adult = 1))

    @Test
    fun `필수 조건은 기본값으로 채우지 않고 순서대로 질문한다`() {
        val cases = listOf(
            complete.copy(departureStation = null) to "departureStation",
            complete.copy(arrivalStation = " ") to "arrivalStation",
            complete.copy(arrivalStation = "서울 ") to "arrivalStation",
            complete.copy(passengers = null) to "passengers",
        )
        for ((conditions, field) in cases) assertEquals(field, question(conditions)?.field)
        assertNull(question(complete.copy(departureAfter = "00:00")))
    }

    @Test
    fun `말하지 않은 날짜와 시간은 묻지 않고 코레일톡에서 고르도록 확인에 표시한다`() {
        for (c in listOf(complete.copy(travelDate = null), complete.copy(departureAfter = null),
            complete.copy(travelDate = null, departureAfter = null))) {
            assertNull(question(c))
            assertTrue(TripConditionPolicy.picksScheduleOnScreen(c))
            assertNull(TripConditionPolicy.queryTime(c, now))
        }
        assertFalse(TripConditionPolicy.picksScheduleOnScreen(complete))
        fun departure(c: TripConditions) = TripConditionPolicy.plan(c).rows.first { it.label == "출발" }.value
        assertEquals("코레일톡 달력에서 직접 고르기", departure(complete.copy(travelDate = null, departureAfter = null)))
        assertEquals("날짜는 코레일톡에서 고르기 · 오전 9시 30분 이후", departure(complete.copy(travelDate = null)))
        assertEquals("11월 6일 금요일 · 시간은 코레일톡에서 고르기", departure(complete.copy(departureAfter = null)))
        // 확인용 사본에도 기본 날짜·시간을 넣지 않는다.
        assertNull(TripConditionPolicy.plan(complete.copy(travelDate = null)).conditions.travelDate)
        assertNull(TripConditionPolicy.plan(complete.copy(departureAfter = null)).conditions.departureAfter)
    }

    @Test
    fun `화면에서 고른 값은 빠진 필드만 채우고 말한 값과 원래 객체는 바꾸지 않는다`() {
        val noDate = complete.copy(travelDate = null)
        assertEquals(complete.copy(travelDate = "2026-11-07"),
            TripConditionPolicy.withChosenSchedule(noDate, "2026-11-07", "14:00", now))
        assertNull(noDate.travelDate)
        val noTime = complete.copy(departureAfter = null)
        assertEquals(complete.copy(departureAfter = "14:00"),
            TripConditionPolicy.withChosenSchedule(noTime, "2026-11-20", "14:00", now))
        val neither = complete.copy(travelDate = null, departureAfter = null)
        assertEquals(complete.copy(travelDate = "2026-11-05", departureAfter = "00:00"),
            TripConditionPolicy.withChosenSchedule(neither, "2026-11-05", "00:00", now))
        // 지난 날짜·형식 오류·여전히 빈 값은 받지 않는다.
        assertNull(TripConditionPolicy.withChosenSchedule(neither, "2026-11-04", "09:00", now))
        assertNull(TripConditionPolicy.withChosenSchedule(neither, "2026-13-01", "09:00", now))
        assertNull(TripConditionPolicy.withChosenSchedule(neither, "2026-11-07", "24:00", now))
        assertNull(TripConditionPolicy.withChosenSchedule(neither, null, "09:00", now))
    }

    @Test
    fun `승객 유형 누락과 음수 과다 인원 및 지원 밖 유형은 다시 묻는다`() {
        for (p in listOf(PassengerCounts(), PassengerCounts(adult = -1), PassengerCounts(adult = 9, senior = 1),
            PassengerCounts(child = 1), PassengerCounts(infant = 1), PassengerCounts(severeDisability = 1),
            PassengerCounts(mildDisability = 1))) {
            assertEquals("passengers", question(complete.copy(passengers = p))?.field)
        }
        assertNull(question(complete.copy(passengers = PassengerCounts(adult = 4, senior = 5))))
    }

    @Test
    fun `모호하거나 표현할 수 없는 조건을 버리고 진행하지 않는다`() {
        val interpretation = TripInterpretation(complete, listOf("14시 이전", "유아동반석"))
        val result = TripConditionPolicy.question(interpretation, now)!!
        assertEquals("unresolved", result.field)
        assertTrue(result.note!!.contains("14시 이전"))
        assertTrue(result.note.contains("유아동반석"))
    }

    @Test
    fun `없는 날짜와 지난 날짜 및 잘못된 시각을 거부한다`() {
        for (date in listOf("2026-02-29", "2026-13-01", "2026-1-01", "2026-11-04")) {
            assertEquals("travelDate", question(complete.copy(travelDate = date))?.field)
        }
        for (time in listOf("9:30", "24:00", "09:60", "오후")) {
            assertEquals("departureAfter", question(complete.copy(departureAfter = time))?.field)
        }
    }

    @Test
    fun `미언급 선택값만 확인용 사본에 채우고 명시 조건은 유지한다`() {
        val plan = TripConditionPolicy.plan(complete)
        assertNull(complete.trainType)
        assertNull(complete.cabinClass)
        assertEquals(TrainType.ALL, plan.conditions.trainType)
        assertEquals(CabinClass.STANDARD, plan.conditions.cabinClass)
        assertEquals(SeatPosition.ANY, plan.conditions.seatPosition)
        assertEquals(SeatDirection.ANY, plan.conditions.seatDirection)
        val explicit = complete.copy(trainType = TrainType.KTX, cabinClass = CabinClass.ANY,
            seatPosition = SeatPosition.WINDOW, seatDirection = SeatDirection.BACKWARD, trainNumber = "0024")
        assertEquals(explicit, TripConditionPolicy.plan(explicit).conditions)
        assertEquals("0024", TripConditionPolicy.plan(explicit).conditions.trainNumber)
    }

    @Test
    fun `미래 09시30분은 9시 조회 후 분 단위 하한으로 거른다`() {
        val query = TripConditionPolicy.queryTime(complete, now)!!
        assertEquals(9, query.queryHour)
        assertFalse(query.allows(instant("2026-11-06 09:29:59")))
        assertTrue(query.allows(instant("2026-11-06 09:30:00")))
        assertEquals("09:30", complete.departureAfter)
    }

    @Test
    fun `오늘 시간 무관은 현재 시각으로 거르되 원래 00시를 보존한다`() {
        val c = complete.copy(travelDate = "2026-11-05", departureAfter = "00:00")
        val query = TripConditionPolicy.queryTime(c, now)!!
        assertEquals(13, query.queryHour)
        assertFalse(query.allows(now - 1))
        assertTrue(query.allows(now))
        assertEquals("00:00", c.departureAfter)
        assertEquals("시간 무관", TripConditionPolicy.plan(c).rows.first { it.label == "출발" }.value.substringAfter(" · "))
    }

    @Test
    fun `선택 직전 재계산은 지난 후보를 제외하고 날짜 변경도 거부한다`() {
        val c = complete.copy(travelDate = "2026-11-05", departureAfter = "14:00")
        val before = TripConditionPolicy.queryTime(c, now)!!
        val later = TripConditionPolicy.queryTime(c, instant("2026-11-05 14:01:00"))!!
        val candidate = instant("2026-11-05 14:00:00")
        assertTrue(before.allows(candidate))
        assertFalse(later.allows(candidate))
        assertNull(TripConditionPolicy.queryTime(c, instant("2026-11-06 00:00:00")))
    }

    @Test
    fun `확인은 핵심 세 줄과 명시 조건만 보여주고 기본값은 실행 조건에 보존한다`() {
        val basic = TripConditionPolicy.plan(complete)
        assertEquals(listOf("구간", "출발", "승객"), basic.rows.map { it.label })
        assertEquals("서울 → 부산", basic.rows[0].value)
        assertEquals("11월 6일 금요일 · 오전 9시 30분 이후", basic.rows[1].value)
        assertEquals("어른 1명", basic.rows[2].value)
        assertEquals(CabinClass.STANDARD, basic.conditions.cabinClass)
        assertFalse(basic.rows.any { it.label in listOf("조회", "인접역", "수서", "객실") })
        val explicit = TripConditionPolicy.plan(complete.copy(trainType = TrainType.KTX, seatPosition = SeatPosition.WINDOW))
        assertTrue(explicit.rows.any { it.value == "KTX" })
        assertTrue(explicit.rows.any { it.value == "창측" })
        assertNull(complete.trainType)
    }

    @Test
    fun `첫 확인은 해석된 날짜와 시간을 함께 보이고 없거나 형식이 틀린 값과 기본값은 넣지 않는다`() {
        val route = TripConditions("서울", "부산")
        fun summary(c: TripConditions) = TripConditionPolicy.summary(c).summary
        assertEquals("서울에서 부산까지 열차를 찾고 싶으신 거죠?", summary(route))
        assertEquals("11월 10일 오후 12시 이후, 서울에서 부산까지 열차를 찾고 싶으신 거죠?",
            summary(route.copy(travelDate = "2026-11-10", departureAfter = "12:00")))
        assertEquals("11월 6일 오전 9시 30분 이후, 서울에서 부산까지 열차를 찾고 싶으신 거죠?", summary(complete))
        assertEquals("11월 10일 시간 상관없이, 서울에서 부산까지 열차를 찾고 싶으신 거죠?",
            summary(route.copy(travelDate = "2026-11-10", departureAfter = "00:00")))
        assertEquals("11월 10일, 서울에서 부산까지 열차를 찾고 싶으신 거죠?", summary(route.copy(travelDate = "2026-11-10")))
        assertEquals("오후 12시 이후, 열차표를 찾고 싶으신 거죠?", summary(TripConditions(arrivalStation = "부산", departureAfter = "12:00")))
        // 엔진이 형식에 맞지 않는 값을 넘기면 확인 문장에도 넣지 않는다.
        assertEquals("서울에서 부산까지 열차를 찾고 싶으신 거죠?", summary(route.copy(travelDate = "2026-13-40", departureAfter = "12:00:00")))
        assertEquals(listOf("서울", "부산", "11월 10일", "오후 12시 이후"),
            TripConditionPolicy.summary(route.copy(travelDate = "2026-11-10", departureAfter = "12:00")).emphasized)
    }

    private fun question(c: TripConditions) = TripConditionPolicy.question(TripInterpretation(c), now)
    private fun instant(value: String): Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("Asia/Seoul")
    }.parse(value)!!.time
}
