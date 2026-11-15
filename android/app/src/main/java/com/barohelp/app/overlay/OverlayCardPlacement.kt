package com.barohelp.app.overlay

import com.barohelp.app.accessibility.ScreenBounds

/** 시스템 영역 안에서 사용자 위치를 유지하되 현재 조작 대상과의 겹침은 피한다. */
internal fun cardPlacement(
    area: ScreenBounds, width: Int, height: Int, target: ScreenBounds?, preferred: Pair<Int, Int>?,
): ScreenBounds {
    val w = width.coerceIn(1, area.width.coerceAtLeast(1))
    val h = height.coerceIn(1, area.height.coerceAtLeast(1))
    fun at(x: Int, y: Int): ScreenBounds {
        val left = x.coerceIn(area.left, area.right - w)
        val top = y.coerceIn(area.top, area.bottom - h)
        return ScreenBounds(left, top, left + w, top + h)
    }
    fun overlap(b: ScreenBounds): Long = if (target == null) 0 else
        (minOf(b.right, target.right) - maxOf(b.left, target.left)).coerceAtLeast(0).toLong() *
            (minOf(b.bottom, target.bottom) - maxOf(b.top, target.top)).coerceAtLeast(0)
    preferred?.let { at(it.first, it.second) }?.takeIf { overlap(it) == 0L }?.let { return it }
    val top = at(area.right - w, area.top)
    val bottom = at(area.right - w, area.bottom - h)
    val candidates = if (target != null && target.top + target.bottom > area.top + area.bottom)
        listOf(top, bottom, at(area.left, area.top), at(area.left, area.bottom - h))
    else listOf(bottom, top, at(area.left, area.bottom - h), at(area.left, area.top))
    return candidates.minBy { overlap(it) }
}
