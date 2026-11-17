package com.barohelp.app.dev

import com.barohelp.app.accessibility.ObservedNode
import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.engine.TripConditions
import kotlin.math.abs

/**
 * 화면 추론 실험의 사례 입력 변환(debug 전용). 형식 원본은 `docs/plan/screen-reasoning-io.md`(2026-11-15 팀장 확정)다.
 * 앱이 읽은 [ScreenObservation] 사본을 요소 목록·문맥 글자로 바꿀 뿐 규칙 판단·실행에 쓰지 않는다.
 */
object ScreenReasoningInput {
    const val SCHEMA_VERSION = 1
    const val MAX_HISTORY = 3
    private const val SEPARATOR = " · "
    private val SPACES = Regex("\\s+")

    enum class Kind(val code: String) { INPUT("input"), BUTTON("button"), SCROLL("scroll") }
    enum class Task(val code: String) { RESERVE("reserve"), CHECK_TICKET("check-ticket") }
    enum class StepResult(val code: String) { CHANGED("changed"), UNCHANGED("unchanged"), UNKNOWN("unknown") }

    /** 모델에 보이는 요소. [bounds]는 JSON에 쓰지 않고, 앱이 ID를 실제 영역으로 되돌릴 때만 쓴다. */
    data class Element(
        val id: String,
        val kind: Kind,
        val label: String,
        val ocrLabel: String?,
        val enabled: Boolean,
        val selected: Boolean,
        val bounds: ScreenBounds,
    )

    data class Text(val text: String, val source: String)

    data class Screen(
        val observationId: String,
        val truncated: Boolean,
        val ocr: String,
        val elements: List<Element>,
        val texts: List<Text>,
        /** 글자·설명·OCR 글자가 모두 없어 뺀 조작 요소 수(스크롤 목록은 빼지 않는다). 사례 입력 밖 기록용이다. */
        val omittedEmpty: Int,
    )

    /** 앱이 실제로 보낸 행동([sent])과 확인 결과. 최근 것부터 넣는다. */
    data class Step(val sent: String, val label: String, val result: StepResult)

    private class Draft(val bounds: ScreenBounds, val nodes: List<ObservedNode>) {
        val parts = labelParts(nodes)
        val ocr = mutableListOf<String>()
        val kind = when {
            nodes.any { it.editable } -> Kind.INPUT
            nodes.any { it.clickable } -> Kind.BUTTON
            else -> Kind.SCROLL
        }
    }

    /**
     * 읽는 순서: 줄은 위→아래, 같은 줄은 왼쪽→오른쪽. 같은 줄은 세로 중심 차이가 낮은 높이의 절반 이하이고 높이 차가 두 배 이내인 영역이다.
     * 2026-11-17 SM-X520 코레일톡에서 같은 줄의 버튼·글자가 위쪽 좌표 1~2px 차이로 순서가 바뀌었다(출발역 앞에 바꾸기 버튼, 출발 시각 앞에 도착 시각).
     */
    internal fun <T> inReadingOrder(items: List<T>, bounds: (T) -> ScreenBounds): List<T> {
        val rows = mutableListOf<MutableList<T>>()
        items.sortedWith(compareBy({ bounds(it).top }, { bounds(it).left })).forEach { item ->
            val row = rows.firstOrNull { sameRow(bounds(it.first()), bounds(item)) }
            if (row != null) row += item else rows += mutableListOf(item)
        }
        return rows.flatMap { row -> row.sortedWith(compareBy({ bounds(it).left }, { bounds(it).top })) }
    }

    private fun sameRow(a: ScreenBounds, b: ScreenBounds): Boolean {
        val low = minOf(a.height, b.height)
        return abs((a.top + a.bottom) - (b.top + b.bottom)) <= low && maxOf(a.height, b.height) <= 2 * low
    }

    private fun ScreenBounds.containsCenterOf(other: ScreenBounds): Boolean {
        val x = (other.left + other.right) / 2
        val y = (other.top + other.bottom) / 2
        return x in left..right && y in top..bottom
    }

    private fun ScreenBounds.overlaps(other: ScreenBounds) =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom

    /** 공백을 뺀 비교용 글자. OCR이 띄어쓰기를 다르게 읽어도 같은 글자로 본다. */
    private fun compact(value: String) = value.replace(SPACES, "")

    fun screen(observation: ScreenObservation, truncated: Boolean): Screen {
        // 1. 조작 가능한 노드를 영역으로 묶는다. 실행부(findUnique)도 영역으로 대상 하나를 정한다.
        val groups = LinkedHashMap<ScreenBounds, MutableList<ObservedNode>>()
        val plain = mutableListOf<ObservedNode>()
        observation.nodes.forEach { node ->
            if (node.clickable || node.editable || node.scrollable) groups.getOrPut(node.bounds) { mutableListOf() } += node
            else plain += node
        }
        val drafts = groups.map { (bounds, nodes) -> Draft(bounds, nodes) }

        // 4. 조작할 수 없는 글자. 같은 영역의 요소 label에 이미 든 글자는 뺀다.
        val texts = mutableListOf<Pair<ScreenBounds, Text>>()
        plain.forEach { node ->
            val parts = labelParts(listOf(node))
            if (parts.isEmpty()) return@forEach
            if (drafts.any { it.bounds == node.bounds && it.parts.containsAll(parts) }) return@forEach
            texts += node.bounds to Text(parts.joinToString(SEPARATOR), "a11y")
        }

        // 5. OCR 글자는 글자 상자 중심을 포함하는 가장 작은 요소의 ocrLabel로, 없으면 문맥 글자로 보낸다.
        //    실기기 OCR 상자는 카드 경계를 몇 px 넘기도 해서 완전 포함 대신 중심으로 판단한다(2026-11-17 SM-X520).
        //    요소 label이나 겹치는 접근성 글자와 같은 OCR 글자는 중복이라 뺀다.
        val a11yTexts = texts.toList()
        inReadingOrder(observation.ocr?.nodes.orEmpty()) { it.bounds }.forEach { node ->
            val text = normalize(node.text) ?: return@forEach
            val owner = drafts.filter { it.bounds.containsCenterOf(node.bounds) }
                .minByOrNull { it.bounds.width.toLong() * it.bounds.height }
            if (owner != null) {
                if (owner.parts.none { compact(it) == compact(text) }) owner.ocr += text
            } else if (a11yTexts.none { (b, t) -> b.overlaps(node.bounds) && compact(t.text) == compact(text) }) {
                texts += node.bounds to Text(text, "ocr")
            }
        }

        // 3. 이름이 전혀 없는 요소는 뺀다. 스크롤 목록은 이름이 없어도 남긴다(실기기 코레일톡 목록은 글자·설명이 없다).
        //    2·순서: 위→아래, 같은 줄은 왼쪽→오른쪽.
        val (kept, empty) = drafts.partition { it.parts.isNotEmpty() || it.ocr.isNotEmpty() || it.kind == Kind.SCROLL }
        val elements = inReadingOrder(kept) { it.bounds }.mapIndexed { index, draft ->
            Element(
                id = "e${index + 1}",
                kind = draft.kind,
                label = draft.parts.joinToString(SEPARATOR),
                ocrLabel = draft.ocr.distinct().takeIf { it.isNotEmpty() }?.joinToString(SEPARATOR),
                enabled = draft.nodes.any { it.enabled },
                selected = draft.nodes.any { it.checked },
                bounds = draft.bounds,
            )
        }
        return Screen(
            observationId = "v${observation.version}",
            truncated = truncated,
            ocr = when {
                observation.ocr != null -> "ok"
                observation.ocrFailure != null -> "failed"
                else -> "none"
            },
            elements = elements,
            texts = inReadingOrder(texts.distinct()) { it.first }.map { it.second },
            omittedEmpty = empty.size,
        )
    }

    /** 사례 입력 JSON 전체. [history]가 null이면 입력 A, 있으면 입력 B다. */
    fun caseJson(caseId: String, task: Task, conditions: TripConditions, screen: Screen, history: List<Step>? = null): String = buildString {
        append("{\n")
        append("  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n")
        append("  \"caseId\": ").append(jsonString(caseId)).append(",\n")
        append("  \"goal\": {\n")
        append("    \"task\": ").append(jsonString(task.code)).append(",\n")
        append("    \"conditions\": ").append(conditionsJson(conditions)).append('\n')
        append("  },\n")
        append("  \"screen\": ")
        appendScreen(screen, "  ")
        if (history != null) {
            append(",\n  \"history\": [")
            history.take(MAX_HISTORY).forEachIndexed { index, step ->
                append(if (index == 0) "\n" else ",\n")
                append("    {\"sent\": ").append(jsonString(step.sent))
                append(", \"label\": ").append(jsonString(step.label))
                append(", \"result\": ").append(jsonString(step.result.code)).append('}')
            }
            append(if (history.isEmpty()) "]" else "\n  ]")
        }
        append("\n}\n")
    }

    /** `screen-dump`이 원본 옆에 남기는 화면 부분. 사례 작성자가 goal·caseId를 더해 사례를 만든다. */
    fun dumpJson(screen: Screen): String = buildString {
        append("{\n")
        append("  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n")
        append("  \"omittedEmptyElements\": ").append(screen.omittedEmpty).append(",\n")
        append("  \"screen\": ")
        appendScreen(screen, "  ")
        append("\n}\n")
    }

    private fun StringBuilder.appendScreen(screen: Screen, indent: String) {
        val inner = "$indent  "
        append("{\n")
        append(inner).append("\"observationId\": ").append(jsonString(screen.observationId)).append(",\n")
        append(inner).append("\"truncated\": ").append(screen.truncated).append(",\n")
        append(inner).append("\"ocr\": ").append(jsonString(screen.ocr)).append(",\n")
        append(inner).append("\"elements\": [")
        screen.elements.forEachIndexed { index, element ->
            append(if (index == 0) "\n" else ",\n")
            append(inner).append("  {\"id\": ").append(jsonString(element.id))
            append(", \"kind\": ").append(jsonString(element.kind.code))
            append(", \"label\": ").append(jsonString(element.label))
            element.ocrLabel?.let { append(", \"ocrLabel\": ").append(jsonString(it)) }
            if (!element.enabled) append(", \"enabled\": false")
            if (element.selected) append(", \"selected\": true")
            append('}')
        }
        append(if (screen.elements.isEmpty()) "],\n" else "\n$inner],\n")
        append(inner).append("\"texts\": [")
        screen.texts.forEachIndexed { index, text ->
            append(if (index == 0) "\n" else ",\n")
            append(inner).append("  {\"text\": ").append(jsonString(text.text))
            append(", \"source\": ").append(jsonString(text.source)).append('}')
        }
        append(if (screen.texts.isEmpty()) "]\n" else "\n$inner]\n")
        append(indent).append('}')
    }

    /** 정해진 필드만 [TripConditions] 이름 그대로 쓴다. 인원은 0이 아닌 유형만 넣는다. */
    private fun conditionsJson(c: TripConditions): String {
        val fields = mutableListOf<String>()
        fun put(key: String, value: String?) { if (value != null) fields += "\"$key\": ${jsonString(value)}" }
        put("departureStation", c.departureStation)
        put("arrivalStation", c.arrivalStation)
        put("travelDate", c.travelDate)
        put("departureAfter", c.departureAfter)
        c.passengers?.let { p ->
            val counts = listOf(
                "adult" to p.adult, "child" to p.child, "infant" to p.infant, "senior" to p.senior,
                "severeDisability" to p.severeDisability, "mildDisability" to p.mildDisability,
            ).filter { it.second != 0 }.joinToString(", ") { "\"${it.first}\": ${it.second}" }
            fields += "\"passengers\": {$counts}"
        }
        put("trainType", c.trainType?.name)
        put("trainNumber", c.trainNumber)
        put("cabinClass", c.cabinClass?.name)
        put("seatPosition", c.seatPosition?.name)
        put("seatDirection", c.seatDirection?.name)
        return fields.joinToString(", ", "{", "}")
    }

    private fun labelParts(nodes: List<ObservedNode>): List<String> =
        nodes.flatMap { listOf(it.text, it.description) }.mapNotNull(::normalize).distinct()

    private fun normalize(value: String?): String? = value?.replace(SPACES, " ")?.trim()?.takeIf { it.isNotEmpty() }
}
