package com.barohelp.app.accessibility

/** 호출 대기 상한과 좌표의 유효 기간은 별개다. 기본값 변경은 실기기 실측 후 결정한다. */
data class OcrTiming(
    val captureTimeoutMillis: Long = 3_000,
    val recognitionTimeoutMillis: Long = 10_000,
    val resultMaxAgeMillis: Long = 5_000,
    val captureIntervalMillis: Long = 400,
) {
    init {
        require(captureTimeoutMillis > 0 && recognitionTimeoutMillis > 0 && resultMaxAgeMillis > 0)
        require(captureIntervalMillis >= 0)
    }

    fun isFresh(capturedAt: Long, now: Long): Boolean = now >= capturedAt && now - capturedAt <= resultMaxAgeMillis
}
