package com.barohelp.app.ocr

import android.graphics.Bitmap
import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.OcrEngine
import com.barohelp.app.engine.OcrLine
import com.barohelp.app.engine.OcrRequest
import com.barohelp.app.engine.OcrResult
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** 캡처·저장·로깅 없이 원문과 입력 이미지 좌표를 반환한다. 앱 구성 연결은 AppComponentsFactory에서 한다. */
class MlKitOcrEngine : OcrEngine {
    override suspend fun recognize(request: OcrRequest): EngineResult<OcrResult> =
        withContext<EngineResult<OcrResult>>(Dispatchers.Default) {
            ensureActive()
            // ML Kit Task에는 취소 API가 없다. 취소 반환 후에도 입력에 접근하지 않도록 복사한다.
            val owned = try {
                request.image.copy(Bitmap.Config.ARGB_8888, false)
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: IllegalStateException) {
                null
            } ?: return@withContext EngineResult.Failure(EngineError.FAILED)
            val frameId = request.frameId
            val recognizer = try {
                TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
            } catch (_: Exception) {
                owned.recycle()
                return@withContext EngineResult.Failure(EngineError.NOT_AVAILABLE)
            }
            suspendCancellableCoroutine<EngineResult<OcrResult>> { continuation ->
                if (!continuation.isActive) {
                    recognizer.close()
                    owned.recycle()
                } else {
                    try {
                        recognizer.process(InputImage.fromBitmap(owned, 0))
                            .addOnCompleteListener { task ->
                                try {
                                    if (continuation.isActive) {
                                        val result = if (task.isSuccessful) {
                                            val lines = task.result.textBlocks.flatMap { it.lines }
                                                .mapNotNull { line ->
                                                    val box = line.boundingBox ?: return@mapNotNull null
                                                    val left = box.left.coerceIn(0, owned.width)
                                                    val top = box.top.coerceIn(0, owned.height)
                                                    val right = box.right.coerceIn(0, owned.width)
                                                    val bottom = box.bottom.coerceIn(0, owned.height)
                                                    if (left >= right || top >= bottom) null
                                                    else OcrLine(line.text, ScreenBounds(left, top, right, bottom))
                                                }
                                            EngineResult.Success(OcrResult(frameId, lines))
                                        } else {
                                            EngineResult.Failure(EngineError.FAILED)
                                        }
                                        continuation.resume(result)
                                    }
                                } finally {
                                    // 취소 시에도 실제 Task 완료 시점에 엔진 소유 자원만 정리한다.
                                    recognizer.close()
                                    owned.recycle()
                                }
                            }
                    } catch (_: Exception) {
                        recognizer.close()
                        owned.recycle()
                        if (continuation.isActive) {
                            continuation.resume(EngineResult.Failure(EngineError.FAILED))
                        }
                    }
                }
            }
        }
}
