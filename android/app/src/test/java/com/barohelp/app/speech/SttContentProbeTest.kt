package com.barohelp.app.speech

import org.junit.Assert.*
import org.junit.Test

class SttContentProbeTest {
    @Test fun acceptsWhitespaceAndTrailingPunctuation() {
        assertTrue(SttContentProbe.matches("내일 서울에서 부산. ", listOf("내일 서울에서 부산")))
    }
    @Test fun acceptsOnlyExplicitNumericVariants() {
        assertTrue(SttContentProbe.matches("오후 2시 이후", listOf("오후 두 시 이후", "오후 2시 이후")))
        assertFalse(SttContentProbe.matches("오후 2시 이후", listOf("오후 두 시 이후")))
    }
    @Test fun keepsTimeRelationDistinct() {
        assertFalse(SttContentProbe.matches("오후 두 시 이전", listOf("오후 두 시 이후")))
    }
    @Test fun keepsAmAndPmDistinct() {
        assertFalse(SttContentProbe.matches("오후 아홉 시", listOf("오전 아홉 시")))
    }
    @Test fun doesNotRepairRecognitionErrors() {
        assertFalse(SttContentProbe.matches("오후 2시 2요", listOf("오후 2시 이후")))
    }
    @Test fun preservesNegationAndNumericValues() {
        assertFalse(SttContentProbe.matches("서울에서 출발", listOf("서울 말고 용산에서 출발")))
        assertFalse(SttContentProbe.matches("어른 3명", listOf("어른 2명")))
    }
    @Test fun blankIsNotSuccessfulText() {
        assertFalse(SttContentProbe.matches(" ", listOf("네")))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsEmptyReference() {
        SttContentProbe.matches("네", emptyList())
    }
}
