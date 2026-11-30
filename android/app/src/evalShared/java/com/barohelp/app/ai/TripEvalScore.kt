package com.barohelp.app.ai

import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation

/** 필드별 채점. wrong은 틀린 확정값(정답과 다른 값, 또는 미언급인데 채운 값), missed는 정답이 있는데 null. */
data class TripEvalScore(
    val case: EvalCase,
    val failed: Boolean,
    val wrong: List<String>,
    val missed: List<String>,
    val unresolvedOk: Boolean,
    val ms: Long,
) {
    val exact get() = !failed && wrong.isEmpty() && missed.isEmpty() && unresolvedOk
    val detail get() = when {
        failed -> "FAILURE"
        exact -> ""
        else -> listOfNotNull(
            wrong.takeIf { it.isNotEmpty() }?.joinToString(",", "wrong=[", "]"),
            missed.takeIf { it.isNotEmpty() }?.joinToString(",", "missed=[", "]"),
            "unresolved".takeIf { !unresolvedOk },
        ).joinToString(" ")
    }

    companion object {
        fun of(case: EvalCase, actual: TripInterpretation?, ms: Long): TripEvalScore {
            if (actual == null) return TripEvalScore(case, true, emptyList(), emptyList(), false, ms)
            val wrong = mutableListOf<String>()
            val missed = mutableListOf<String>()
            fields(case.expected).zip(fields(actual.conditions)).forEach { (e, a) ->
                when {
                    e.second == a.second -> Unit
                    a.second == null -> missed += e.first
                    else -> wrong += "${e.first}=${a.second}"
                }
            }
            val unresolvedOk = case.unresolved == null || case.unresolved == actual.unresolved.isNotEmpty()
            return TripEvalScore(case, false, wrong, missed, unresolvedOk, ms)
        }

        private fun station(s: String?) = s?.replace(" ", "")?.removeSuffix("역")

        private fun fields(c: TripConditions): List<Pair<String, Any?>> = listOf(
            "departureStation" to station(c.departureStation),
            "arrivalStation" to station(c.arrivalStation),
            "travelDate" to c.travelDate,
            "departureAfter" to c.departureAfter,
            "passengers" to c.passengers,
            "trainType" to c.trainType,
            "trainNumber" to c.trainNumber,
            "cabinClass" to c.cabinClass,
            "seatPosition" to c.seatPosition,
            "seatDirection" to c.seatDirection,
        )

        fun summary(scores: List<TripEvalScore>, pssMb: Long? = null): List<String> {
            val ok = scores.count { it.exact }
            val wrongByField = scores.flatMap { s -> s.wrong.map { it.substringBefore('=') } }.groupingBy { it }.eachCount()
            val missedByField = scores.flatMap { it.missed }.groupingBy { it }.eachCount()
            val times = scores.map { it.ms }.sorted()
            return listOf(
                "SUMMARY exact=$ok/${scores.size} failures=${scores.count { it.failed }} " +
                    "wrongValues=${scores.sumOf { it.wrong.size }} missed=${scores.sumOf { it.missed.size }} " +
                    "unresolvedErrors=${scores.count { !it.failed && !it.unresolvedOk }} " +
                    "wrongCases=${scores.count { it.wrong.isNotEmpty() }}",
                "SUMMARY wrongByField=$wrongByField missedByField=$missedByField",
                "SUMMARY latency p50=${times[times.size / 2]}ms max=${times.last()}ms" + (pssMb?.let { " pss=${it}MB" } ?: ""),
                "SUMMARY byCategory=" + scores.groupBy { it.case.category }
                    .map { (k, v) -> "$k ${v.count { it.exact }}/${v.size}" }.joinToString(", "),
            )
        }
    }
}
