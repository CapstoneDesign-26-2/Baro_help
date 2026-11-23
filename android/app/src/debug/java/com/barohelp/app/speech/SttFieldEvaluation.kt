package com.barohelp.app.speech

import com.barohelp.app.speech.SttErrorClassifier.Field.*
import com.barohelp.app.speech.SttErrorClassifier.Reference
import com.barohelp.app.speech.SttErrorClassifier.Span

/** 고정 정답의 구간 주석과 원문 없는 보조 결과. 제품 전사를 수정하지 않는다. */
internal object SttFieldEvaluation {
    const val REFERENCE_SET = "fixed-eight-v1"

    private val morning = listOf(
        Reference("내일 오전 아홉 시 반 이후 서울에서 부산 가는 기차표 찾아줘", listOf(
            Span(AM_PM, 2, 4), Span(TIME, 4, 8), Span(RELATION, 8, 10),
            Span(ORIGIN, 10, 12), Span(DESTINATION, 14, 16))),
        Reference("내일 오전 9시 반 이후 서울에서 부산 가는 기차표 찾아줘", listOf(
            Span(AM_PM, 2, 4), Span(TIME, 4, 7), Span(RELATION, 7, 9),
            Span(ORIGIN, 9, 11), Span(DESTINATION, 13, 15)))
    )
    private val afternoon = listOf(
        Reference("내일 오후 두 시 이후 서울에서 부산 가는 기차표 찾아줘", listOf(
            Span(AM_PM, 2, 4), Span(TIME, 4, 6), Span(RELATION, 6, 8),
            Span(ORIGIN, 8, 10), Span(DESTINATION, 12, 14))),
        Reference("내일 오후 2시 이후 서울에서 부산 가는 기차표 찾아줘", listOf(
            Span(AM_PM, 2, 4), Span(TIME, 4, 6), Span(RELATION, 6, 8),
            Span(ORIGIN, 8, 10), Span(DESTINATION, 12, 14)))
    )
    private val station = listOf(Reference("모레 서대전에서 광주송정 가는 기차표 찾아줘", listOf(
        Span(ORIGIN, 2, 5), Span(DESTINATION, 7, 11))))
    private val passengers = listOf(
        Reference("두 명", listOf(Span(PASSENGERS, 0, 2))),
        Reference("2명", listOf(Span(PASSENGERS, 0, 2)))
    )
    private val cases = mapOf(
        "nf-am-1" to morning, "nf-am-2" to morning,
        "nf-pm-1" to afternoon, "nf-pm-2" to afternoon,
        "nf-station-1" to station, "nf-yes-1" to listOf(Reference("네")),
        "nf-count-1" to passengers, "nf-silence-1" to emptyList()
    )
    private val candidateFirstCases = setOf("nf-am-2", "nf-pm-2", "nf-yes-1", "nf-silence-1")

    /** null은 기존 임의 spec 경로다. 명시한 고정 세트의 불일치는 녹음 전에 거부한다. */
    fun referencesFor(set: String?, caseId: String, inputKind: String,
        accepted: List<String>): List<Reference>? {
        if (set == null) return null
        require(set == REFERENCE_SET) { "알 수 없는 정답 구간 세트" }
        val references = requireNotNull(cases[caseId]) { "고정 평가에 없는 회차" }
        val expectedKind = if (references.isEmpty()) "silence" else "speech"
        require(inputKind == expectedKind && accepted == references.map { it.text }) {
            "고정 평가의 입력 종류 또는 정답 목록 불일치"
        }
        return references
    }

    /** [referencesFor]에서 고정 회차임을 검증한 뒤 실제 사용할 설정을 대조한다. */
    fun validateProtocol(caseId: String, comparison: String, recordMs: Int, candidateFirst: Boolean) {
        val references = requireNotNull(cases[caseId]) { "고정 평가에 없는 회차" }
        require(comparison == SttContentProbe.NO_FALLBACK_ID) { "고정 평가의 비교 방식 불일치" }
        require(recordMs == if (references.isEmpty()) 5000 else 15000) { "고정 평가의 녹음 길이 불일치" }
        require(candidateFirst == (caseId in candidateFirstCases)) { "고정 평가의 비교 순서 불일치" }
    }

    /** JSON에 넣을 고정 키·상태·수치만 반환한다. 입력과 정답은 반환하지 않는다. */
    fun summarize(text: String?, references: List<Reference>): Map<String, Any?> {
        if (references.isEmpty()) return summary("SILENCE_SEPARATE")
        val classified = try {
            SttErrorClassifier.classify(text, references)
        } catch (_: IllegalArgumentException) {
            // 진단 상한 밖 전사도 기존 TEXT/accepted 판정을 유지한다. 잘라내지 않는다.
            return summary("UNAVAILABLE")
        }
        val fields = classified.byField.mapKeys { it.key.name }.mapValues { (_, edits) ->
            mapOf("insertions" to edits.insertions, "deletions" to edits.deletions,
                "substitutions" to edits.substitutions)
        }
        return summary(classified.status.name, classified.distance, fields)
    }

    private fun summary(status: String, distance: Int? = null,
        fields: Map<String, Map<String, Int>> = emptyMap()): Map<String, Any?> =
        mapOf("status" to status, "distance" to distance, "byField" to fields)
}
