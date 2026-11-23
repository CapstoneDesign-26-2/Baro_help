package com.barohelp.app.speech

import com.barohelp.app.speech.SttErrorClassifier.Field
import com.barohelp.app.speech.SttErrorClassifier.Reference
import com.barohelp.app.speech.SttErrorClassifier.Span
import org.junit.Assert.*
import org.junit.Test

class SttFieldEvaluationTest {
    private val morning = listOf("내일 오전 아홉 시 반 이후 서울에서 부산 가는 기차표 찾아줘",
        "내일 오전 9시 반 이후 서울에서 부산 가는 기차표 찾아줘")
    private val afternoon = listOf("내일 오후 두 시 이후 서울에서 부산 가는 기차표 찾아줘",
        "내일 오후 2시 이후 서울에서 부산 가는 기차표 찾아줘")
    private val cases = mapOf("nf-am-1" to morning, "nf-am-2" to morning,
        "nf-pm-1" to afternoon, "nf-pm-2" to afternoon,
        "nf-station-1" to listOf("모레 서대전에서 광주송정 가는 기차표 찾아줘"),
        "nf-yes-1" to listOf("네"), "nf-count-1" to listOf("두 명", "2명"),
        "nf-silence-1" to emptyList())

    private fun references(id: String): List<Reference> = requireNotNull(SttFieldEvaluation.referencesFor(
        SttFieldEvaluation.REFERENCE_SET, id, if (id == "nf-silence-1") "silence" else "speech", cases.getValue(id)))
    private fun result(id: String, text: String?) = SttFieldEvaluation.summarize(text, references(id))
    private fun fields(result: Map<String, Any?>) = result.getValue("byField") as Map<*, *>

    @Test fun preservesTheEightCasesAndAllExplicitAlternatives() {
        val all = cases.keys.flatMap { id ->
            references(id).also { assertEquals(cases.getValue(id), it.map { reference -> reference.text }) }
        }
        assertEquals(8, cases.size)
        assertEquals(12, all.size)
        assertEquals(8, all.distinct().size)
        assertEquals(44, all.sumOf { it.spans.size })
        assertEquals(24, all.distinct().sumOf { it.spans.size })
    }

    @Test fun everySpanPointsToItsDeclaredExpressionWithoutOverlap() {
        val allowed = mapOf(Field.AM_PM to setOf("오전", "오후"),
            Field.TIME to setOf("아홉시반", "9시반", "두시", "2시"), Field.RELATION to setOf("이후"),
            Field.ORIGIN to setOf("서울", "서대전"), Field.DESTINATION to setOf("부산", "광주송정"),
            Field.PASSENGERS to setOf("두명", "2명"))
        for (id in cases.keys) for (reference in references(id)) {
            val text = SttContentProbe.normalized(reference.text)
            val occupied = mutableSetOf<Int>()
            for (span in reference.spans) {
                assertTrue(span.start >= 0 && span.start < span.endExclusive && span.endExclusive <= text.length)
                assertTrue(text.substring(span.start, span.endExclusive) in allowed.getValue(span.field))
                for (index in span.start until span.endExclusive) assertTrue(occupied.add(index))
            }
            if (id.startsWith("nf-am") || id.startsWith("nf-pm") || id == "nf-station-1") {
                assertFalse(0 in occupied)
                assertFalse(1 in occupied)
                val ending = text.indexOf("가는")
                assertTrue((ending until text.length).none { it in occupied })
            }
        }
        assertTrue(references("nf-yes-1").single().spans.isEmpty())
    }

    @Test fun matchesEveryAlternativeUsingExistingNormalization() {
        for ((id, accepted) in cases) for (text in accepted) {
            val actual = " $text. \n"
            assertTrue(SttContentProbe.matches(actual, accepted))
            val result = result(id, actual)
            assertEquals("MATCH", result["status"])
            assertEquals(0, result["distance"])
            assertTrue(fields(result).isEmpty())
        }
    }

    @Test fun countsKnownAmAndRelationDamageWithoutChangingWholeSentenceJudgment() {
        val text = morning.first().replace("오전", "5전").replace("이후", "2요")
        val result = result("nf-am-1", text)
        assertFalse(SttContentProbe.matches(text, morning))
        assertEquals("MISMATCH", result["status"])
        assertEquals(3, result["distance"])
        assertEquals(mapOf("AM_PM" to mapOf("insertions" to 0, "deletions" to 0, "substitutions" to 1),
            "RELATION" to mapOf("insertions" to 0, "deletions" to 0, "substitutions" to 2)), fields(result))
    }

    @Test fun separatesTimeOriginAndDestinationChanges() {
        for ((old, replacement, field) in listOf(Triple("두 시", "세 시", "TIME"),
            Triple("서울", "용산", "ORIGIN"), Triple("부산", "대전", "DESTINATION"))) {
            val result = result("nf-pm-1", afternoon.first().replace(old, replacement))
            assertEquals("MISMATCH", result["status"])
            assertEquals(setOf(field), fields(result).keys)
        }
    }

    @Test fun preservedStationNamesDoNotTurnAnEndingErrorIntoAStationError() {
        val accepted = cases.getValue("nf-station-1")
        val text = accepted.single().replace("찾아줘", "찾아봐")
        assertFalse(SttContentProbe.matches(text, accepted))
        val result = result("nf-station-1", text)
        assertEquals("MISMATCH", result["status"])
        assertEquals(setOf("OTHER"), fields(result).keys)
        assertEquals(1, result["distance"])
    }

    @Test fun shortRepliesKeepTheirOwnCategories() {
        assertEquals(setOf("PASSENGERS"), fields(result("nf-count-1", "두 분")).keys)
        assertEquals(setOf("OTHER"), fields(result("nf-yes-1", "아니요")).keys)
        assertEquals("MATCH", result("nf-count-1", "2명")["status"])
        assertEquals("MATCH", result("nf-yes-1", "네")["status"])
    }

    @Test fun nullEmptyAndPunctuationRemainDifferent() {
        assertEquals("ERROR", result("nf-yes-1", null)["status"])
        assertEquals("EMPTY", result("nf-yes-1", " \n")["status"])
        assertNull(result("nf-yes-1", null)["distance"])
        assertNull(result("nf-yes-1", "")["distance"])
        val punctuation = result("nf-yes-1", "...")
        assertEquals("MISMATCH", punctuation["status"])
        assertEquals(1, punctuation["distance"])
    }

    @Test fun silenceBypassesTheClassifierForAnyReturnedText() {
        for (text in listOf(null, "", "합성 무발화 출력")) {
            val result = result("nf-silence-1", text)
            assertEquals("SILENCE_SEPARATE", result["status"])
            assertNull(result["distance"])
            assertTrue(fields(result).isEmpty())
        }
    }

    @Test fun ambiguityKeepsDistanceAndDoesNotPublishAnArbitraryField() {
        val result = SttFieldEvaluation.summarize("가", listOf(Reference("가가",
            listOf(Span(Field.AM_PM, 0, 1), Span(Field.TIME, 1, 2)))))
        assertEquals("AMBIGUOUS", result["status"])
        assertEquals(1, result["distance"])
        assertTrue(fields(result).isEmpty())
    }

    @Test fun omissionKeepsLegacyArbitrarySpecsOptedOut() {
        assertNull(SttFieldEvaluation.referencesFor(null, "legacy-case", "speech", listOf("기존 합성 요청")))
    }

    @Test fun acceptsAllEightDeclaredRecordingProtocols() {
        val expected = listOf(
            Triple("nf-am-1", 15000, false), Triple("nf-am-2", 15000, true),
            Triple("nf-pm-1", 15000, false), Triple("nf-pm-2", 15000, true),
            Triple("nf-station-1", 15000, false), Triple("nf-yes-1", 15000, true),
            Triple("nf-count-1", 15000, false), Triple("nf-silence-1", 5000, true)
        )
        assertEquals(cases.keys, expected.map { it.first }.toSet())
        for ((caseId, recordMs, candidateFirst) in expected) {
            SttFieldEvaluation.validateProtocol(caseId, SttContentProbe.NO_FALLBACK_ID, recordMs, candidateFirst)
        }
    }

    @Test fun rejectsWrongComparisonDurationAndOrderForFixedCases() {
        val candidate = SttContentProbe.NO_FALLBACK_ID
        for ((comparison, recordMs, first) in listOf(
            Triple("beam5", 15000, false),
            Triple(SttContentProbe.RAIL_PROMPT_ID, 15000, false),
            Triple(candidate, 6500, false),
            Triple(candidate, 15000, true)
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                SttFieldEvaluation.validateProtocol("nf-am-1", comparison, recordMs, first)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            SttFieldEvaluation.validateProtocol("nf-silence-1", candidate, 15000, true)
        }
    }

    @Test fun rejectsChangedPresetBeforeRecordingAndDoesNotEchoTheInput() {
        fun rejects(set: String?, id: String, kind: String, accepted: List<String>) {
            try {
                SttFieldEvaluation.referencesFor(set, id, kind, accepted)
                fail("잘못된 고정 설정을 거부해야 합니다")
            } catch (error: IllegalArgumentException) {
                assertFalse(error.message.orEmpty().contains("개인합성문구"))
            }
        }
        val set = SttFieldEvaluation.REFERENCE_SET
        rejects("개인합성문구", "nf-yes-1", "speech", listOf("네"))
        rejects("", "nf-yes-1", "speech", listOf("네"))
        rejects(set, "개인합성문구", "speech", listOf("네"))
        rejects(set, "nf-am-1", "speech", morning.reversed())
        rejects(set, "nf-am-1", "speech", morning.take(1))
        rejects(set, "nf-yes-1", "speech", listOf("개인합성문구"))
        rejects(set, "nf-yes-1", "silence", listOf("네"))
        rejects(set, "nf-silence-1", "silence", listOf("개인합성문구"))
        rejects(set, "nf-silence-1", "speech", emptyList())
    }

    @Test fun unavailableDiagnosticDoesNotTruncateOrReplaceWholeSentenceJudgment() {
        val actual = "가".repeat(513)
        val result = result("nf-yes-1", actual)
        assertEquals("UNAVAILABLE", result["status"])
        assertNull(result["distance"])
        assertTrue(fields(result).isEmpty())
        assertEquals(513, actual.length)
        assertFalse(SttContentProbe.matches(actual, listOf("네")))
    }

    @Test fun outputContainsOnlyFixedKeysAndCountsAndLeavesReferencesUnchanged() {
        val references = references("nf-am-1")
        val snapshot = references.map { it.copy(spans = it.spans.toList()) }
        val actual = "개인합성문구를 결과에 넣지 않습니다"
        val result = SttFieldEvaluation.summarize(actual, references)
        assertEquals(setOf("status", "distance", "byField"), result.keys)
        assertFalse(result.toString().contains(actual))
        assertFalse(result.toString().contains(references.first().text))
        assertEquals(snapshot, references)
    }
}
