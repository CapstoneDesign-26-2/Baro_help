package com.barohelp.app.speech

import java.util.Locale
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KoreanTtsLocaleTest {
    @Test fun acceptsStandardTwoLetterKoreanCode() {
        assertTrue(isKoreanTtsLocale(Locale.KOREA))
        assertTrue(isKoreanTtsLocale(Locale.KOREAN))
    }

    @Test fun acceptsThreeLetterCodeObservedOnSamsungDevice() {
        // 2026-11-09 SM-S916N의 실제 voice.locale이 kor/KOR였던 회귀 사례.
        val samsung = Locale("kor", "KOR")
        assertTrue(isKoreanTtsLocale(samsung))
    }

    @Test fun rejectsOtherLanguagesEvenWithKoreanCountry() {
        assertFalse(isKoreanTtsLocale(Locale("eng", "KOR")))
        assertFalse(isKoreanTtsLocale(Locale.ENGLISH))
        assertFalse(isKoreanTtsLocale(Locale.ROOT))
    }
}
