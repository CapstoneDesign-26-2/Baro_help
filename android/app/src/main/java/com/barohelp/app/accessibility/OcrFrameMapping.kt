package com.barohelp.app.accessibility

import com.barohelp.app.engine.OcrResult
import kotlin.math.ceil
import kotlin.math.floor

/** 입력값을 저장·수정하지 않고 검증된 화면 좌표 사본만 만든다. */
object OcrFrameMapping {
    fun map(
        result: OcrResult, frameId: Long, width: Int, height: Int,
        captured: ScreenObservation, current: ScreenObservation?,
    ): ScreenOcr? {
        if (result.frameId != frameId || width <= 0 || height <= 0 || current == null ||
            captured.version != current.version || captured.windowId != current.windowId ||
            captured.packageName != current.packageName || captured.windowBounds != current.windowBounds
        ) return null
        val area = captured.windowBounds
        if (area.width <= 0 || area.height <= 0) return null
        // 인셋/잘림을 배율 차이로 오인하지 않는다. 가로세로 비가 맞는 창 캡처만 허용한다.
        if (kotlin.math.abs(width.toLong() * area.height - height.toLong() * area.width) > maxOf(area.width, area.height)) return null
        val image = ScreenBounds(0, 0, width, height)
        if (result.lines.any { !image.contains(it.bounds) }) return null
        return ScreenOcr(frameId, result.lines.filter { it.text.isNotBlank() }.map { line ->
            val b = line.bounds
            ObservedNode(line.text, null, true, true, ScreenBounds(
                area.left + floor(b.left.toDouble() * area.width / width).toInt(),
                area.top + floor(b.top.toDouble() * area.height / height).toInt(),
                area.left + ceil(b.right.toDouble() * area.width / width).toInt(),
                area.top + ceil(b.bottom.toDouble() * area.height / height).toInt(),
            ))
        })
    }
}
