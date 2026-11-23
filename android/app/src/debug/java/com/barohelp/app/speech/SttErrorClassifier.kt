package com.barohelp.app.speech

/** 고정 정답 위치의 편집 집계만 반환한다. 원문·해석값은 보관하거나 교정하지 않는다. */
internal object SttErrorClassifier {
    enum class Field { AM_PM, TIME, RELATION, ORIGIN, DESTINATION, PASSENGERS, OTHER }
    enum class Status { MATCH, MISMATCH, AMBIGUOUS, EMPTY, ERROR }

    /** 정규화된 정답의 UTF-16 인덱스. 구간은 서로 겹칠 수 없다. */
    data class Span(val field: Field, val start: Int, val endExclusive: Int)
    data class Reference(val text: String, val spans: List<Span> = emptyList())
    data class EditCounts(val insertions: Int, val deletions: Int, val substitutions: Int)
    data class Result(val status: Status, val distance: Int?, val byField: Map<Field, EditCounts>)

    private const val MAX_CHARS = 512
    private const val MAX_REFERENCES = 16
    private const val OPERATIONS = 3
    private const val INSERT = 0
    private const val DELETE = 1
    private const val SUBSTITUTE = 2
    private val countSize = Field.entries.size * OPERATIONS

    private data class Prepared(val text: String, val owners: IntArray)
    private data class Alignment(val cost: Int, val counts: IntArray, val ambiguous: Boolean)

    fun classify(actual: String?, references: List<Reference>): Result {
        require(references.size in 1..MAX_REFERENCES) { "정답 개수는 1~16개여야 합니다" }
        val prepared = references.map(::prepare)
        if (actual == null) return Result(Status.ERROR, null, emptyMap())
        if (actual.isBlank()) return Result(Status.EMPTY, null, emptyMap())
        val normalized = SttContentProbe.normalized(actual)
        require(normalized.length <= MAX_CHARS) { "정규화된 전사는 512자 이하여야 합니다" }

        var best: Alignment? = null
        for (reference in prepared) {
            val candidate = align(reference, normalized)
            val previous = best
            if (previous == null || candidate.cost < previous.cost) {
                best = candidate
            } else if (candidate.cost == previous.cost &&
                (candidate.ambiguous || !candidate.counts.contentEquals(previous.counts))) {
                best = previous.copy(ambiguous = true)
            }
        }
        val alignment = checkNotNull(best)
        if (alignment.cost == 0) return Result(Status.MATCH, 0, emptyMap())
        if (alignment.ambiguous) return Result(Status.AMBIGUOUS, alignment.cost, emptyMap())
        val counts = alignment.counts
        val byField = buildMap {
            for (field in Field.entries) {
                val offset = field.ordinal * OPERATIONS
                val edits = EditCounts(counts[offset + INSERT], counts[offset + DELETE], counts[offset + SUBSTITUTE])
                if (edits.insertions + edits.deletions + edits.substitutions > 0) put(field, edits)
            }
        }
        return Result(Status.MISMATCH, alignment.cost, byField)
    }

    private fun prepare(reference: Reference): Prepared {
        val text = SttContentProbe.normalized(reference.text)
        require(reference.text.isNotBlank() && text.isNotEmpty() && text.length <= MAX_CHARS) {
            "정답은 정규화 후 비어 있지 않은 512자 이하여야 합니다"
        }
        val owners = IntArray(text.length) { Field.OTHER.ordinal }
        val assigned = BooleanArray(text.length)
        for (span in reference.spans) {
            require(span.start >= 0 && span.start < span.endExclusive && span.endExclusive <= text.length) {
                "정답 구간이 정규화된 문자열 범위를 벗어났습니다"
            }
            for (index in span.start until span.endExclusive) {
                require(!assigned[index]) { "정답 구간은 서로 겹칠 수 없습니다" }
                assigned[index] = true
                owners[index] = span.field.ordinal
            }
        }
        return Prepared(text, owners)
    }

    private fun align(reference: Prepared, actual: String): Alignment {
        val width = actual.length + 1
        val insertionFields = IntArray(reference.text.length + 1)
        val ambiguousGaps = BooleanArray(insertionFields.size)
        for (gap in insertionFields.indices) {
            val left = if (gap > 0) reference.owners[gap - 1] else Field.OTHER.ordinal
            val right = if (gap < reference.owners.size) reference.owners[gap] else Field.OTHER.ordinal
            insertionFields[gap] = left // 경계라면 집계를 공개하지 않고 모호함을 전파한다.
            ambiguousGaps[gap] = left != right
        }
        var previousCosts = IntArray(width) { it }
        var currentCosts = IntArray(width)
        var previousCounts = IntArray(width * countSize)
        var currentCounts = IntArray(width * countSize)
        var previousAmbiguous = BooleanArray(width)
        var currentAmbiguous = BooleanArray(width)
        for (column in 1 until width) {
            mergeCounts(previousCounts, column * countSize, previousCounts, (column - 1) * countSize,
                insertionFields[0] * OPERATIONS + INSERT, false)
            previousAmbiguous[column] = previousAmbiguous[column - 1] || ambiguousGaps[0]
        }
        for (row in 1..reference.text.length) {
            val field = reference.owners[row - 1]
            currentCosts[0] = row
            mergeCounts(currentCounts, 0, previousCounts, 0, field * OPERATIONS + DELETE, false)
            currentAmbiguous[0] = previousAmbiguous[0]
            for (column in 1 until width) {
                val substitution = if (reference.text[row - 1] == actual[column - 1]) 0 else 1
                val diagonalCost = previousCosts[column - 1] + substitution
                val deletionCost = previousCosts[column] + 1
                val insertionCost = currentCosts[column - 1] + 1
                val cost = minOf(diagonalCost, deletionCost, insertionCost)
                val offset = column * countSize
                var initialized = false
                var ambiguous = false
                if (diagonalCost == cost) {
                    mergeCounts(currentCounts, offset, previousCounts, (column - 1) * countSize,
                        if (substitution == 0) -1 else field * OPERATIONS + SUBSTITUTE, false)
                    initialized = true
                    ambiguous = previousAmbiguous[column - 1]
                }
                if (deletionCost == cost) {
                    val different = mergeCounts(currentCounts, offset, previousCounts, offset,
                        field * OPERATIONS + DELETE, initialized)
                    initialized = true
                    ambiguous = ambiguous || previousAmbiguous[column] || different
                }
                if (insertionCost == cost) {
                    val different = mergeCounts(currentCounts, offset, currentCounts, (column - 1) * countSize,
                        insertionFields[row] * OPERATIONS + INSERT, initialized)
                    ambiguous = ambiguous || currentAmbiguous[column - 1] || ambiguousGaps[row] || different
                }
                currentCosts[column] = cost
                currentAmbiguous[column] = ambiguous
            }
            val costs = previousCosts
            previousCosts = currentCosts
            currentCosts = costs
            val counts = previousCounts
            previousCounts = currentCounts
            currentCounts = counts
            val ambiguities = previousAmbiguous
            previousAmbiguous = currentAmbiguous
            currentAmbiguous = ambiguities
        }
        val offset = actual.length * countSize
        return Alignment(previousCosts[actual.length], previousCounts.copyOfRange(offset, offset + countSize),
            previousAmbiguous[actual.length])
    }

    /** 최소 비용 경로의 대표 하나를 유지하고 집계가 다른 동률 후보만 검출한다. */
    private fun mergeCounts(
        destination: IntArray, destinationOffset: Int, source: IntArray, sourceOffset: Int,
        editSlot: Int, initialized: Boolean,
    ): Boolean {
        if (!initialized) {
            source.copyInto(destination, destinationOffset, sourceOffset, sourceOffset + countSize)
            if (editSlot >= 0) destination[destinationOffset + editSlot]++
            return false
        }
        for (index in 0 until countSize) {
            val expected = source[sourceOffset + index] + if (index == editSlot) 1 else 0
            if (destination[destinationOffset + index] != expected) return true
        }
        return false
    }
}
