package com.barohelp.app.accessibility

import com.barohelp.app.engine.EngineError

/** 화면 좌표. Android 객체를 엔진 계약에 넘기지 않기 위해 값으로 복사한다. */
data class ScreenBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    fun contains(other: ScreenBounds) = other.left >= left && other.top >= top &&
        other.right <= right && other.bottom <= bottom && other.width > 0 && other.height > 0
}

/** 좌표·활성화는 조작 부모, 없으면 선택 부모 기준이다. 입력/스크롤은 자신, checked는 선택 조상도 반영한다. */
data class ObservedNode(
    val text: String?,
    val description: String?,
    val clickable: Boolean,
    val enabled: Boolean,
    val bounds: ScreenBounds,
    val checked: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val resourceId: String? = null,
)

/** 대상 화면을 읽은 시점의 값 복사본. 노드·창·기하·화면 지문이 달라지면 [version]이 증가한다. */
data class ScreenObservation(
    val version: Long,
    val packageName: String,
    val nodes: List<ObservedNode>,
    val windowId: Int = -1,
    val windowBounds: ScreenBounds = ScreenBounds(0, 0, 0, 0),
    val ocr: ScreenOcr? = null,
    val ocrFailure: EngineError? = null,
) {
    fun hasText(text: String): Boolean = nodes.any { it.text == text || it.description == text }

    /**
     * 동작 대상이 정확히 하나일 때만 반환한다. 같은 이름이 여럿이면 임의로 고르지 않는다.
     * 한 버튼의 글자와 설명이 함께 일치한 경우는 영역이 같으므로 하나로 센다.
     */
    fun findUnique(target: TargetRef): ObservedNode? =
        (if (target.ocrFrameId != null) ocr?.takeIf { it.frameId == target.ocrFrameId }?.nodes.orEmpty() else nodes)
            .filter { it.enabled && (it.clickable || it.editable || it.scrollable) && target.matches(it) }
            .distinctBy { it.bounds }
            .singleOrNull()
}

/** 앱 규칙의 대상 참조. 접근성은 실행 전 재탐색하고 OCR은 검증한 프레임/영역으로 제한한다. */
data class TargetRef(
    val label: String,
    val bounds: ScreenBounds? = null,
    val resourceId: String? = null,
    val ocrFrameId: Long? = null,
) {
    fun matches(text: CharSequence?, description: CharSequence?): Boolean =
        text?.toString() == label || description?.toString() == label
    fun matches(node: ObservedNode): Boolean = (bounds == null || bounds == node.bounds) &&
        (resourceId == null || resourceId == node.resourceId) &&
        (label.isEmpty() || matches(node.text, node.description))
}

/** 검증을 통과한 한 창의 OCR 복사본. 원본 이미지/접근성 노드는 보관하지 않는다. */
data class ScreenOcr(val frameId: Long, val nodes: List<ObservedNode>)

sealed interface ScreenAction {
    data object Click : ScreenAction
    data class SetText(val value: String) : ScreenAction
    data class Scroll(val forward: Boolean = true, val horizontal: Boolean = false) : ScreenAction
}

/** 닫히는 창에서 잠깐 남는 설명 전용 노드. 조작 가능 화면이나 실제 글자 한 줄은 보존한다. */
internal fun isTransitionPlaceholder(nodes: List<ObservedNode>): Boolean = nodes.singleOrNull()?.let {
    it.text.isNullOrBlank() && !it.clickable && !it.editable && !it.scrollable && !it.checked
} == true
