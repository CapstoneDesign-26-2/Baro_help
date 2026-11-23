package com.barohelp.app.speech

import com.barohelp.app.speech.SttErrorClassifier.EditCounts
import com.barohelp.app.speech.SttErrorClassifier.Field
import com.barohelp.app.speech.SttErrorClassifier.Reference
import com.barohelp.app.speech.SttErrorClassifier.Span
import com.barohelp.app.speech.SttErrorClassifier.Status
import org.junit.Assert.*
import org.junit.Test

class SttErrorClassifierTest {
    private fun tagged(text: String, field: Field) =
        Reference(text, listOf(Span(field, 0, SttContentProbe.normalized(text).length)))

    @Test fun exactMatchUsesExistingWhitespaceAndPunctuationRules() {
        val result = SttErrorClassifier.classify(" 내일\n서울에서 부산! ", listOf(Reference("내일 서울에서 부산")))
        assertEquals(Status.MATCH, result.status)
        assertEquals(0, result.distance)
        assertTrue(result.byField.isEmpty())
    }

    @Test fun numericVariantIsAcceptedOnlyWhenExplicitlyListed() {
        val actual = "오후 2시 이후"
        val single = SttErrorClassifier.classify(actual, listOf(Reference("오후 두 시 이후")))
        assertNotEquals(Status.MATCH, single.status)
        val explicit = SttErrorClassifier.classify(actual,
            listOf(Reference("오후 두 시 이후"), Reference("오후 2시 이후")))
        assertEquals(Status.MATCH, explicit.status)
        assertEquals(0, explicit.distance)
    }

    @Test fun amPmChangeIsOneSubstitutionInReferenceRegion() {
        val result = SttErrorClassifier.classify("오후", listOf(tagged("오전", Field.AM_PM)))
        assertEquals(Status.MISMATCH, result.status)
        assertEquals(1, result.distance)
        assertEquals(mapOf(Field.AM_PM to EditCounts(0, 0, 1)), result.byField)
    }

    @Test fun relationChangeDoesNotBecomeEquivalent() {
        val result = SttErrorClassifier.classify("이전", listOf(tagged("이후", Field.RELATION)))
        assertEquals(Status.MISMATCH, result.status)
        assertEquals(mapOf(Field.RELATION to EditCounts(0, 0, 1)), result.byField)
    }

    @Test fun knownRecognitionErrorsAreClassifiedWithoutReplacement() {
        val am = SttErrorClassifier.classify("5전", listOf(tagged("오전", Field.AM_PM)))
        assertEquals(Status.MISMATCH, am.status)
        assertEquals(mapOf(Field.AM_PM to EditCounts(0, 0, 1)), am.byField)
        val relation = SttErrorClassifier.classify("2요", listOf(tagged("이후", Field.RELATION)))
        assertEquals(Status.MISMATCH, relation.status)
        assertEquals(2, relation.distance)
        assertEquals(mapOf(Field.RELATION to EditCounts(0, 0, 2)), relation.byField)
    }

    @Test fun changesInTwoRegionsAreBothReported() {
        val reference = Reference("오전2명", listOf(Span(Field.AM_PM, 0, 2), Span(Field.PASSENGERS, 2, 4)))
        val result = SttErrorClassifier.classify("오후3명", listOf(reference))
        assertEquals(Status.MISMATCH, result.status)
        assertEquals(2, result.distance)
        assertEquals(mapOf(Field.AM_PM to EditCounts(0, 0, 1), Field.PASSENGERS to EditCounts(0, 0, 1)), result.byField)
    }

    @Test fun wrongTimeValueIsAssignedToTime() {
        val result = SttErrorClassifier.classify("오후 3시 이후",
            listOf(Reference("오후 2시 이후", listOf(Span(Field.TIME, 2, 4)))))
        assertEquals(Status.MISMATCH, result.status)
        assertEquals(mapOf(Field.TIME to EditCounts(0, 0, 1)), result.byField)
    }

    @Test fun originAndDestinationCanChangeIndependently() {
        val reference = Reference("서울에서 부산", listOf(Span(Field.ORIGIN, 0, 2), Span(Field.DESTINATION, 4, 6)))
        val origin = SttErrorClassifier.classify("서을에서 부산", listOf(reference))
        assertEquals(mapOf(Field.ORIGIN to EditCounts(0, 0, 1)), origin.byField)
        val destination = SttErrorClassifier.classify("서울에서 부선", listOf(reference))
        assertEquals(mapOf(Field.DESTINATION to EditCounts(0, 0, 1)), destination.byField)
    }

    @Test fun unchangedStationsDoNotMakeDifferentRequestVerbAStationError() {
        val reference = Reference("서울에서 부산 가는 표 찾아줘",
            listOf(Span(Field.ORIGIN, 0, 2), Span(Field.DESTINATION, 4, 6)))
        val result = SttErrorClassifier.classify("서울에서 부산 가는 표 사줘", listOf(reference))
        assertEquals(Status.MISMATCH, result.status)
        assertEquals(2, result.distance)
        assertEquals(mapOf(Field.OTHER to EditCounts(0, 1, 1)), result.byField)
    }

    @Test fun passengerValueChangeIsNotRepaired() {
        val result = SttErrorClassifier.classify("3명", listOf(tagged("2명", Field.PASSENGERS)))
        assertEquals(Status.MISMATCH, result.status)
        assertEquals(mapOf(Field.PASSENGERS to EditCounts(0, 0, 1)), result.byField)
    }

    @Test fun deletionInsideARegionIsCounted() {
        val result = SttErrorClassifier.classify("동구", listOf(tagged("동대구", Field.ORIGIN)))
        assertEquals(Status.MISMATCH, result.status)
        assertEquals(mapOf(Field.ORIGIN to EditCounts(0, 1, 0)), result.byField)
    }

    @Test fun insertionInsideARegionIsCounted() {
        val result = SttErrorClassifier.classify("동대구", listOf(tagged("동구", Field.ORIGIN)))
        assertEquals(Status.MISMATCH, result.status)
        assertEquals(mapOf(Field.ORIGIN to EditCounts(1, 0, 0)), result.byField)
    }

    @Test fun insertionAtARegionBoundaryDoesNotGuessOwnership() {
        val reference = Reference("서울", listOf(Span(Field.ORIGIN, 0, 1), Span(Field.DESTINATION, 1, 2)))
        val result = SttErrorClassifier.classify("서중울", listOf(reference))
        assertEquals(Status.AMBIGUOUS, result.status)
        assertEquals(1, result.distance)
        assertTrue(result.byField.isEmpty())
    }

    @Test fun insertionAtTypedSentenceEdgeIsAlsoAmbiguous() {
        val result = SttErrorClassifier.classify("신서울", listOf(tagged("서울", Field.ORIGIN)))
        assertEquals(Status.AMBIGUOUS, result.status)
        assertEquals(1, result.distance)
        assertTrue(result.byField.isEmpty())
    }

    @Test fun untypedPrefixAndSuffixRemainOther() {
        val result = SttErrorClassifier.classify("가서울나", listOf(Reference("서울")))
        assertEquals(Status.MISMATCH, result.status)
        assertEquals(mapOf(Field.OTHER to EditCounts(2, 0, 0)), result.byField)
    }

    @Test fun repeatedCharactersWithDifferentOwnersAreAmbiguous() {
        val reference = Reference("가가", listOf(Span(Field.ORIGIN, 0, 1), Span(Field.DESTINATION, 1, 2)))
        val result = SttErrorClassifier.classify("가", listOf(reference))
        assertEquals(Status.AMBIGUOUS, result.status)
        assertEquals(1, result.distance)
        assertTrue(result.byField.isEmpty())
    }

    @Test fun ambiguitySurvivesAnUnchangedSuffix() {
        val reference = Reference("가가서울", listOf(Span(Field.ORIGIN, 0, 1), Span(Field.DESTINATION, 1, 2)))
        val result = SttErrorClassifier.classify("가서울", listOf(reference))
        assertEquals(Status.AMBIGUOUS, result.status)
        assertEquals(1, result.distance)
        assertTrue(result.byField.isEmpty())
    }

    @Test fun equivalentPathsWithSameCountsAreNotAmbiguous() {
        val result = SttErrorClassifier.classify("가", listOf(tagged("가가", Field.ORIGIN)))
        assertEquals(Status.MISMATCH, result.status)
        assertEquals(mapOf(Field.ORIGIN to EditCounts(0, 1, 0)), result.byField)
    }

    @Test fun tiedEditTypesAreAmbiguousEvenWithinOther() {
        val result = SttErrorClassifier.classify("나가", listOf(Reference("가나")))
        assertEquals(Status.AMBIGUOUS, result.status)
        assertEquals(2, result.distance)
        assertTrue(result.byField.isEmpty())
    }

    @Test fun equallyCloseReferencesWithDifferentRegionsAreAmbiguousInEitherOrder() {
        val references = listOf(tagged("가", Field.ORIGIN), tagged("나", Field.DESTINATION))
        val forward = SttErrorClassifier.classify("다", references)
        val reverse = SttErrorClassifier.classify("다", references.reversed())
        assertEquals(Status.AMBIGUOUS, forward.status)
        assertEquals(1, forward.distance)
        assertEquals(forward, reverse)
    }

    @Test fun equallyCloseReferencesWithSameCountsCanBeReported() {
        val result = SttErrorClassifier.classify("다", listOf(tagged("가", Field.ORIGIN), tagged("나", Field.ORIGIN)))
        assertEquals(Status.MISMATCH, result.status)
        assertEquals(mapOf(Field.ORIGIN to EditCounts(0, 0, 1)), result.byField)
    }

    @Test fun exactAlternativeWinsOverMoreDistantAmbiguousAlignment() {
        val result = SttErrorClassifier.classify("나가", listOf(Reference("가나"), Reference("나가")))
        assertEquals(Status.MATCH, result.status)
        assertEquals(0, result.distance)
        assertTrue(result.byField.isEmpty())
    }

    @Test fun nullAndBlankRemainSeparateFromTextMismatch() {
        val references = listOf(Reference("네"))
        assertEquals(Status.ERROR, SttErrorClassifier.classify(null, references).status)
        val blank = SttErrorClassifier.classify(" \n\t", references)
        assertEquals(Status.EMPTY, blank.status)
        assertNull(blank.distance)
        val punctuation = SttErrorClassifier.classify("...", references)
        assertEquals(Status.MISMATCH, punctuation.status)
        assertEquals(1, punctuation.distance)
        assertEquals(mapOf(Field.OTHER to EditCounts(0, 1, 0)), punctuation.byField)
    }

    @Test fun spansUseNormalizedIndicesAndDoNotModifyInputs() {
        val spans = mutableListOf(Span(Field.ORIGIN, 0, 2))
        val reference = Reference("서 울!", spans)
        val references = mutableListOf(reference)
        val result = SttErrorClassifier.classify("서을?", references)
        assertEquals(mapOf(Field.ORIGIN to EditCounts(0, 0, 1)), result.byField)
        assertEquals("서 울!", reference.text)
        assertEquals(listOf(Span(Field.ORIGIN, 0, 2)), spans)
        assertEquals(listOf(reference), references)
    }

    @Test fun resultDoesNotRetainTranscriptOrReferenceText() {
        val actual = "PRIVATE_TRANSCRIPT_SENTINEL"
        val reference = Reference("PRIVATE_REFERENCE_SENTINEL")
        val result = SttErrorClassifier.classify(actual, listOf(reference))
        assertFalse(result.toString().contains(actual))
        assertFalse(result.toString().contains(reference.text))
    }

    @Test fun rejectsInvalidReferenceCountsAndNormalizedEmptyReference() {
        assertThrows(IllegalArgumentException::class.java) { SttErrorClassifier.classify("네", emptyList()) }
        assertThrows(IllegalArgumentException::class.java) {
            SttErrorClassifier.classify("네", List(17) { Reference("네") })
        }
        assertThrows(IllegalArgumentException::class.java) { SttErrorClassifier.classify("네", listOf(Reference("..."))) }
    }

    @Test fun rejectsInvalidAndOverlappingSpansWithoutEchoingText() {
        for (span in listOf(Span(Field.TIME, -1, 1), Span(Field.TIME, 0, 0), Span(Field.TIME, 0, 3))) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                SttErrorClassifier.classify("PRIVATE_TEXT", listOf(Reference("서울", listOf(span))))
            }
            assertFalse(error.message.orEmpty().contains("PRIVATE_TEXT"))
            assertFalse(error.message.orEmpty().contains("서울"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            SttErrorClassifier.classify("서울", listOf(Reference("서울",
                listOf(Span(Field.ORIGIN, 0, 2), Span(Field.DESTINATION, 1, 2)))))
        }
    }

    @Test fun rejectsOversizedTextAndAcceptsTheDocumentedBoundary() {
        val longest = "가".repeat(512)
        assertEquals(Status.MATCH, SttErrorClassifier.classify(longest, listOf(Reference(longest))).status)
        assertThrows(IllegalArgumentException::class.java) {
            SttErrorClassifier.classify(longest + "가", listOf(Reference("가")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            SttErrorClassifier.classify("가", listOf(Reference(longest + "가")))
        }
    }
}
