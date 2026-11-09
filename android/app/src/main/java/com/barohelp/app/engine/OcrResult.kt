package com.barohelp.app.engine

import android.graphics.Bitmap
import com.barohelp.app.accessibility.ScreenBounds

/** 호출자는 완료/취소까지 정방향 입력을 변경하거나 recycle하지 않는다. */
data class OcrRequest(val frameId: Long, val image: Bitmap)
data class OcrResult(val frameId: Long, val lines: List<OcrLine>)
data class OcrLine(val text: String, val bounds: ScreenBounds)
