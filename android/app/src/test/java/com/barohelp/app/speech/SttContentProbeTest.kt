package com.barohelp.app.speech

import org.junit.Assert.*
import org.junit.Test

class SttContentProbeTest {
    @Test fun keepsLegacyBeamComparisonAndPromptFreeBaseline() {
        assertEquals(listOf("greedy", "beam5"), SttContentProbe.comparisonModes("beam5", false))
        assertEquals(listOf("beam5", "greedy"), SttContentProbe.comparisonModes("beam5", true))
        assertNull(SttContentProbe.promptFor("greedy"))
        assertNull(SttContentProbe.promptFor("beam5"))
    }
    @Test fun promptComparisonUsesOneFixedCandidateInEitherOrder() {
        val id = SttContentProbe.RAIL_PROMPT_ID
        assertEquals(listOf("greedy", id), SttContentProbe.comparisonModes(id, false))
        assertEquals(listOf(id, "greedy"), SttContentProbe.comparisonModes(id, true))
        assertEquals("열차, 기차표, 출발역, 도착역, 서울, 부산, 용산, 광주송정, 서대전, 동대구, 대전, 수원, 오전, 오후, 이전, 이후, 내일, 모레",
            SttContentProbe.promptFor(id))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsUnknownComparison() {
        SttContentProbe.comparisonModes("typo", false)
    }
    @Test fun ticketHintUsesItsOwnFixedVocabularyAgainstGreedy() {
        val id = SttContentProbe.TICKET_PROMPT_ID
        assertEquals(listOf("greedy", id), SttContentProbe.comparisonModes(id, false))
        assertEquals(listOf(id, "greedy"), SttContentProbe.comparisonModes(id, true))
        assertEquals("승차권, 기차표, 예약, 결제, 취소, 환불, 반환, 티켓", SttContentProbe.promptFor(id))
        assertNull(SttContentProbe.promptFor("greedy"))
    }
    @Test fun noFallbackComparisonKeepsBaselineAndPromptIsolation() {
        val id = SttContentProbe.NO_FALLBACK_ID
        assertEquals(listOf("greedy", id), SttContentProbe.comparisonModes(id, false))
        assertEquals(listOf(id, "greedy"), SttContentProbe.comparisonModes(id, true))
        assertNull(SttContentProbe.promptFor(id))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsUnknownPromptMode() {
        SttContentProbe.promptFor("typo")
    }
    @Test fun silenceAndSpeechHaveSeparateGroundTruth() {
        SttContentProbe.validateInput("silence", emptyList())
        SttContentProbe.validateInput("speech", listOf("네"))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsSpeechWithoutReference() {
        SttContentProbe.validateInput("speech", emptyList())
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsSilenceWithSpeechReference() {
        SttContentProbe.validateInput("silence", listOf("서울"))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsUnknownInputKind() {
        SttContentProbe.validateInput("slience", emptyList())
    }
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
