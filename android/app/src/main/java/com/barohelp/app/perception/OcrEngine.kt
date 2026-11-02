package com.barohelp.app.perception

import com.barohelp.app.engine.EngineResult

/** 화면 이미지를 글자와 위치로 바꾸는 연결 계약. 캡처 연결은 후속 작업이다. */
interface OcrEngine {
    suspend fun recognize(image: OcrImage): EngineResult<OcrResult>
}

/**
 * [screenVersion]과 좌표 정보를 결과까지 유지해 오래된 화면의 글자를 현재 화면으로 오해하지 않게 한다.
 * [argbPixels]는 메모리에서만 처리하고 저장하거나 로그로 남기지 않는다.
 */
class OcrImage(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
    val rotationDegrees: Int,
    val screenLeft: Int,
    val screenTop: Int,
    val screenVersion: Long,
)

data class OcrResult(val screenVersion: Long, val blocks: List<OcrTextBlock>)

/** OCR 글자는 관찰값이다. 접근성 노드가 아니므로 그대로 동작 대상으로 쓰지 않는다. */
data class OcrTextBlock(val text: String, val confidence: Float?, val bounds: ScreenBounds)
