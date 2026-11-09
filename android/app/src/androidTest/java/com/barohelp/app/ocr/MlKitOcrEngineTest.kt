package com.barohelp.app.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.OcrRequest
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MlKitOcrEngineTest {
    private fun image() = Bitmap.createBitmap(1000, 400, Bitmap.Config.ARGB_8888)
        .apply { eraseColor(Color.WHITE) }

    @Test fun blankReturnsEmptyAndPreservesInput() = runBlocking {
        val bitmap = image()
        try {
            val result = withTimeout(30_000) { MlKitOcrEngine().recognize(OcrRequest(42, bitmap)) }
            assertTrue(result is EngineResult.Success)
            val value = (result as EngineResult.Success).value
            assertEquals(42L, value.frameId)
            assertTrue(value.lines.isEmpty())
            assertFalse(bitmap.isRecycled)
        } finally { bitmap.recycle() }
    }

    @Test fun koreanTextHasInputCoordinates() = runBlocking {
        val bitmap = image()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 64f }
        Canvas(bitmap).drawText("서울 부산 09:30", 60f, 140f, paint)
        try {
            val result = withTimeout(30_000) { MlKitOcrEngine().recognize(OcrRequest(7, bitmap)) }
            assertTrue(result is EngineResult.Success)
            val value = (result as EngineResult.Success).value
            assertEquals(7L, value.frameId)
            val text = value.lines.joinToString(" ") { it.text }
            assertTrue(text.contains("서울"))
            assertTrue(text.contains("부산"))
            assertTrue(text.contains("09:30"))
            assertTrue(value.lines.all { line ->
                val b = line.bounds
                b.left >= 0 && b.top >= 0 && b.right <= bitmap.width && b.bottom <= bitmap.height &&
                    b.left < b.right && b.top < b.bottom
            })
            assertFalse(bitmap.isRecycled)
        } finally { bitmap.recycle() }
    }

    @Test fun cancellationDoesNotOwnCallerBitmap() = runBlocking {
        val bitmap = image()
        val work = async(start = CoroutineStart.LAZY) { MlKitOcrEngine().recognize(OcrRequest(1, bitmap)) }
        work.start()
        work.cancelAndJoin()
        assertTrue(work.isCancelled)
        assertFalse(bitmap.isRecycled)
        bitmap.recycle()
        // 취소 후 다음 요청이 가능함을 확인한다. 정확한 Task 도중 취소 타이밍은 수동 검증 대상이다.
        val next = image()
        try {
            assertTrue(withTimeout(30_000) { MlKitOcrEngine().recognize(OcrRequest(2, next)) } is EngineResult.Success)
        } finally { next.recycle() }
    }
}
