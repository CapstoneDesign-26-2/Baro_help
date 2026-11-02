package com.barohelp.app.accessibility

/** 화면 좌표. Android 객체를 엔진 계약에 넘기지 않기 위해 값으로 복사한다. */
data class ScreenBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** [bounds]·[clickable]·[enabled]는 자신 또는 가장 가까운 클릭 가능 조상 기준이다. */
data class ObservedNode(
    val text: String?,
    val description: String?,
    val clickable: Boolean,
    val enabled: Boolean,
    val bounds: ScreenBounds,
)

/** 대상 화면을 읽은 시점의 값 복사본. 내용이 달라질 때만 [version]이 증가한다. */
data class ScreenObservation(
    val version: Long,
    val packageName: String,
    val nodes: List<ObservedNode>,
) {
    fun hasText(text: String): Boolean = nodes.any { it.text == text }

    /**
     * 동작 대상이 정확히 하나일 때만 반환한다. 같은 이름이 여럿이면 임의로 고르지 않는다.
     * 한 버튼의 글자와 설명이 함께 일치한 경우는 영역이 같으므로 하나로 센다.
     */
    fun findUnique(target: TargetRef): ObservedNode? =
        nodes.filter { it.clickable && it.enabled && target.matches(it.text, it.description) }
            .distinctBy { it.bounds }
            .singleOrNull()
}

/** 화면 요소를 가리키는 값. 좌표나 노드 객체를 제안에 싣지 않고 실행 직전에 다시 찾는다. */
data class TargetRef(val label: String) {
    fun matches(text: CharSequence?, description: CharSequence?): Boolean =
        text?.toString() == label || description?.toString() == label
}
