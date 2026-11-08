package com.barohelp.app.accessibility

import org.junit.Assert.*
import org.junit.Test

class OcrTimingTest {
    @Test fun `호출 상한 안에 끝나도 좌표 유효 기간을 넘긴 결과는 거부한다`() {
        val timing = OcrTiming(recognitionTimeoutMillis = 10_000, resultMaxAgeMillis = 5_000)
        assertTrue(timing.isFresh(100, 5_100))
        assertFalse(timing.isFresh(100, 5_101))
        assertFalse(timing.isFresh(100, 99))
        assertTrue(timing.copy(resultMaxAgeMillis = 6_000).isFresh(100, 5_101))
    }
    @Test fun `시간 제한은 양수이고 캡처 간격은 음수가 아니어야 한다`() {
        for (invalid in listOf<() -> OcrTiming>(
            { OcrTiming(captureTimeoutMillis = 0) }, { OcrTiming(recognitionTimeoutMillis = -1) },
            { OcrTiming(resultMaxAgeMillis = 0) }, { OcrTiming(captureIntervalMillis = -1) },
        )) assertThrows(IllegalArgumentException::class.java) { invalid() }
    }
}
