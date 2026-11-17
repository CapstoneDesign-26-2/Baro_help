package com.barohelp.app.dev

import com.barohelp.app.accessibility.ObservedNode
import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.accessibility.ScreenObservation
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 화면 추론 실험용 접근성 관찰 덤프(debug 전용). 앱이 읽은 [ScreenObservation] 사본을 가공 없이
 * 앱 내부 `files/screen-dumps/`에 JSON 한 파일로 남긴다. 외부 저장소·네트워크로 보내지 않는다.
 * 2026-11-15 팀장 요청으로 실험 범위에서 화면 글자 저장을 허용한다([계획](docs/plan/screen-reasoning-eval.md)).
 */
object ScreenDump {
    const val SCHEMA_VERSION = 1

    /** 원본 `screen-….json`과 실험 입력 형식으로 바꾼 화면 부분 `screen-…-input.json`을 함께 쓴다. 원본 파일을 돌려준다. */
    fun write(directory: File, observation: ScreenObservation, truncated: Boolean, wallMillis: Long = System.currentTimeMillis()): File {
        directory.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(Date(wallMillis))
        val base = "screen-$stamp-v${observation.version}"
        val file = File(directory, "$base.json")
        file.writeText(json(observation, truncated, wallMillis), Charsets.UTF_8)
        File(directory, "$base-input.json").writeText(
            ScreenReasoningInput.dumpJson(ScreenReasoningInput.screen(observation, truncated)), Charsets.UTF_8)
        return file
    }

    /** 사람이 읽기 쉽도록 노드 하나를 한 줄에 쓴다. `i`는 읽은 순서이며 모델용 요소 ID가 아니다. */
    fun json(observation: ScreenObservation, truncated: Boolean, wallMillis: Long): String = buildString {
        append("{\n")
        append("  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n")
        append("  \"ts\": ").append(jsonString(SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.ROOT).format(Date(wallMillis)))).append(",\n")
        append("  \"observationVersion\": ").append(observation.version).append(",\n")
        append("  \"packageName\": ").append(jsonString(observation.packageName)).append(",\n")
        append("  \"windowId\": ").append(observation.windowId).append(",\n")
        append("  \"windowBounds\": ").append(bounds(observation.windowBounds)).append(",\n")
        append("  \"truncated\": ").append(truncated).append(",\n")
        append("  \"nodeCount\": ").append(observation.nodes.size).append(",\n")
        append("  \"nodes\": ")
        appendNodes(observation.nodes)
        // OCR은 `screen-dump --ez ocr true`에서만 채워진다. 프레임 검증을 통과한 인식 줄과 실패 사유를 그대로 남긴다.
        observation.ocrFailure?.let { append(",\n  \"ocrFailure\": ").append(jsonString(it.name)) }
        observation.ocr?.let { ocr ->
            append(",\n  \"ocrFrameId\": ").append(ocr.frameId)
            append(",\n  \"ocrNodes\": ")
            appendNodes(ocr.nodes)
        }
        append("\n}\n")
    }

    private fun StringBuilder.appendNodes(nodes: List<ObservedNode>) {
        append('[')
        nodes.forEachIndexed { index, node ->
            append(if (index == 0) "\n" else ",\n")
            append("    {\"i\": ").append(index)
            node.text?.let { append(", \"text\": ").append(jsonString(it)) }
            node.description?.let { append(", \"description\": ").append(jsonString(it)) }
            append(", \"clickable\": ").append(node.clickable)
            append(", \"enabled\": ").append(node.enabled)
            append(", \"checked\": ").append(node.checked)
            append(", \"editable\": ").append(node.editable)
            append(", \"scrollable\": ").append(node.scrollable)
            node.resourceId?.let { append(", \"resourceId\": ").append(jsonString(it)) }
            append(", \"bounds\": ").append(bounds(node.bounds)).append('}')
        }
        append(if (nodes.isEmpty()) "]" else "\n  ]")
    }

    private fun bounds(b: ScreenBounds) = "[${b.left}, ${b.top}, ${b.right}, ${b.bottom}]"
}

/** JSON 문자열 값. 따옴표·역슬래시·제어 문자를 이스케이프한다. */
internal fun jsonString(value: String): String = buildString {
    append('"')
    value.forEach { char ->
        when {
            char == '"' -> append("\\\"")
            char == '\\' -> append("\\\\")
            char < ' ' -> append(String.format(Locale.ROOT, "\\u%04x", char.code))
            else -> append(char)
        }
    }
    append('"')
}
