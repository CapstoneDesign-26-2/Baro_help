package com.barohelp.app.korail

import com.barohelp.app.accessibility.*
import com.barohelp.app.engine.*
import com.barohelp.app.session.TripConditionPolicy
import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class KorailCandidatesTest {
    private val c = TripConditionPolicy.plan(TripConditions("부산", "서울", "2026-11-07", "09:30", PassengerCounts(adult = 1))).conditions
    private val now = instant("2026-11-06 13:20")

    @Test fun `정수 시각 조회에 섞인 이전 열차와 다른 실제 역 및 매진을 제외한다`() {
        val o = screen(row(0, "001", "09:10") + row(200, "002", "09:35", destination = "수서") +
            row(400, "003", "09:40", status = "매진") + row(600, "004", "09:50"))
        assertEquals(listOf("004"), KorailCandidates.read(o, c, now).map { it.number })
    }
    @Test fun `읽은 순서가 뒤섞여도 조건을 만족하는 가장 이른 출발편을 고른다`() {
        val o = screen((row(0, "024", "10:30") + row(200, "026", "09:40")).reversed())
        assertEquals("026", KorailCandidates.read(o, c, now).first().number)
        val specific = c.copy(trainNumber = "00024")
        assertEquals("024", KorailCandidates.read(o, specific, now).single().number)
        assertEquals(42L, KorailCandidates.read(o, c, now).first().target.ocrFrameId)
    }
    @Test fun `가격과 실제 역을 확인하지 못한 카드는 헤더로 보충하지 않는다`() {
        val missing = screen(row(0, "024", "10:30").filterNot { it.text == "서울" })
        assertTrue(KorailCandidates.read(missing, c, now).isEmpty())
        for (status in listOf("예약 대기", "입석+좌석 25,000원", "좌석 없음", "판매 종료")) {
            assertTrue(KorailCandidates.read(screen(row(0, "024", "10:30", status = status)), c, now).isEmpty())
        }
    }
    @Test fun `오늘의 현재 시각과 명시 객실 조건을 선택 직전에 다시 검사한다`() {
        val today = c.copy(travelDate = "2026-11-06", departureAfter = "00:00")
        val o = screen(row(0, "024", "13:10") + row(200, "026", "13:30"))
        assertEquals("026", KorailCandidates.read(o, today, now).single().number)
        assertTrue(KorailCandidates.read(o, today, instant("2026-11-06 13:31")).isEmpty())
        assertTrue(KorailCandidates.read(o, c.copy(cabinClass = CabinClass.SPECIAL), now).isEmpty())
    }
    @Test fun `배지와 번호가 별도 OCR 줄이어도 같은 행의 카드로 대조하고 원문은 유지한다`() {
        val original = row(0, "024", "10:30").drop(1) +
            line("KTX", 0, 0).copy(bounds = ScreenBounds(0, 0, 40, 20)) + line("024", 50, 0)
        assertEquals("024", KorailCandidates.read(screen(original), c, now).single().number)
        assertTrue(original.any { it.text == "KTX" })
        assertTrue(original.any { it.text == "024" })
    }
    @Test fun `앞 카드가 불확실하면 뒤 편을 고르지 않고 뒤의 잘린 카드는 이어 확인한다`() {
        val badFirst = row(0, "024", "09:40").filterNot { it.text == "서울" }
        val blocked = KorailCandidates.page(screen(badFirst + row(200, "026", "10:30")), c, now)
        assertTrue(blocked.unreadable)
        assertTrue(blocked.candidates.isEmpty())
        val earlier = KorailCandidates.page(screen(row(0, "024", "09:40") + line("KTX 026", 0, 1900)), c, now)
        assertEquals("024", earlier.candidates.first().number)
    }
    @Test fun `시각과 역명이 같은 OCR 줄에 있어도 원문과 영역을 보존해 대조한다`() {
        val original = row(0, "024", "10:30")
        for (reverse in listOf(false, true)) {
            val merged = original.filterNot { it.text == "부산" || it.text == "서울" }.map { node ->
                when (node.text) {
                    "10:30" -> node.copy(text = if (reverse) "부산 10:30" else "10:30 부산")
                    "12:00" -> node.copy(text = if (reverse) "서울 12:00" else "12:00 서울")
                    else -> node
                }
            }
            assertEquals("024", KorailCandidates.read(screen(merged), c, now).single().number)
            assertTrue(merged.any { it.text == if (reverse) "부산 10:30" else "10:30 부산" })
            assertTrue(KorailCandidates.read(screen(merged), c.copy(arrivalStation = "수서"), now).isEmpty())
        }
        val together = original.filterNot { it.text in listOf("부산", "서울", "12:00") }.map {
            if (it.text == "10:30") it.copy(text = "10:30 부산 12:00 서울") else it
        }
        assertEquals("024", KorailCandidates.read(screen(together), c, now).single().number)
    }
    @Test fun `합쳐진 OCR 줄에서도 역명 누락과 다른 글자를 임의 보충하지 않는다`() {
        val merged = row(0, "024", "10:30").filterNot { it.text == "부산" || it.text == "서울" }.map {
            if (it.text == "10:30") it.copy(text = "10:30 부산 안내") else it
        }
        assertTrue(KorailCandidates.read(screen(merged), c, now).isEmpty())
    }
    @Test fun `F14 같은 행의 다른 객실 운임으로 일반실 판매 상태를 보충하지 않는다`() {
        val standardFareMissing = row(0, "024", "10:30").filterNot { it.text == "59,800원" } +
            line("특실 120,000원", 900, 90)
        assertTrue(KorailCandidates.read(screen(standardFareMissing), c, now).isEmpty())
        // 판매 상태를 모르는 마지막 카드는 고르지 않고 다음 화면에서 같은 번호로 다시 확인한다.
        assertEquals("024", KorailCandidates.page(screen(standardFareMissing), c, now).partialLastNumber)
    }
    @Test fun `객실마다 자기 구간의 판매 상태만 보고 한 줄로 합쳐진 OCR도 객실 사이를 나눈다`() {
        val soldOutStandard = row(0, "024", "10:30", status = "매진") + line("특실 120,000원", 900, 90)
        assertTrue(KorailCandidates.read(screen(soldOutStandard), c, now).isEmpty())
        val any = c.copy(cabinClass = CabinClass.ANY)
        assertEquals(CabinClass.SPECIAL, KorailCandidates.read(screen(soldOutStandard), any, now).single().cabin)
        val merged = row(0, "024", "10:30").filterNot { it.text == "일반실" || it.text == "59,800원" } +
            line("일반실 매진 특실 120,000원", 700, 90)
        assertTrue(KorailCandidates.read(screen(merged), c, now).isEmpty())
        val stacked = row(0, "024", "10:30").filterNot { it.text == "59,800원" } + line("매진", 800, 90) +
            line("특실", 700, 130) + line("120,000원", 800, 130)
        assertTrue(KorailCandidates.read(screen(stacked), c, now).isEmpty())
        assertEquals("024", KorailCandidates.read(screen(row(0, "024", "10:30")), c, now).single().number)
    }
    @Test fun `실기기처럼 배지 테두리가 머리글 앞 기호로 읽혀도 첫 카드를 인식한다`() {
        // 2026-11-09 SM-X520 ML Kit 결과: "|KTX 103. 7개역 정차"
        val first = row(0, "103", "09:40").map { if (it.text == "KTX 103") it.copy(text = "|KTX 103. 7개역 정차") else it }
        val o = screen(first + row(200, "023", "10:30"))
        val page = KorailCandidates.page(o, c, now, atListTop = true)
        assertEquals(listOf("103", "023"), page.numbers)
        assertEquals("103", page.candidates.first().number)
        assertTrue(first.any { it.text == "|KTX 103. 7개역 정차" })
    }
    @Test fun `울산 통도사 표기는 울산 요청에만 맞고 OCR 원문은 보존한다`() {
        val trip = c.copy(departureStation = "울산", arrivalStation = "부산")
        val original = row(0, "024", "10:30", destination = "부산").mapIndexed { index, node ->
            if (index == 3) node.copy(text = "울산(통도사)") else node
        }
        val observation = screen(original)
        assertEquals("024", KorailCandidates.read(observation, trip, now).single().number)
        assertTrue(KorailCandidates.read(observation, trip.copy(departureStation = "북울산"), now).isEmpty())
        assertEquals("울산(통도사)", original[3].text)
    }
    @Test fun `목록 맨 위에서 머리글을 못 읽은 앞 카드가 있으면 뒤 열차를 고르지 않는다`() {
        val headless = row(0, "103", "09:40").filterNot { it.text == "KTX 103" }
        val o = screen(headless + row(200, "023", "10:30"))
        val top = KorailCandidates.page(o, c, now, atListTop = true)
        assertTrue(top.unreadable)
        assertTrue(top.candidates.isEmpty())
        // 스크롤된 페이지의 위가 잘린 카드는 페이지 겹침 확인에 맡긴다.
        assertEquals("023", KorailCandidates.page(o, c, now, atListTop = false).candidates.single().number)
    }
    private fun screen(nodes: List<ObservedNode>) = ScreenObservation(1, KorailFlowRules.PACKAGE, emptyList(), 7,
        ScreenBounds(0, 0, 1000, 2000), ScreenOcr(42, nodes))
    private fun row(y: Int, number: String, departure: String, destination: String = "서울", status: String = "59,800원") = listOf(
        line("KTX $number", 0, y), line(departure, 0, y + 30), line("12:00", 150, y + 30),
        line("부산", 0, y + 60), line(destination, 150, y + 60), line("일반실", 700, y + 90), line(status, 800, y + 90),
    )
    private fun line(text: String, x: Int, y: Int) = ObservedNode(text, null, true, true, ScreenBounds(x, y, x + 90, y + 20))
    private fun instant(s: String) = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("Asia/Seoul")
    }.parse(s)!!.time
}
