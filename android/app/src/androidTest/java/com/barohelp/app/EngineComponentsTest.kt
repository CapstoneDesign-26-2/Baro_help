package com.barohelp.app

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.dev.FakeOcrEngine
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.OcrLine
import com.barohelp.app.engine.OcrRequest
import com.barohelp.app.engine.OcrResult
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** 합성 이미지만 쓴다. 실제 OCR·음성·모델 기능 검증이 아니다. */
@RunWith(AndroidJUnit4::class)
class EngineComponentsTest {
    @Test
    fun 새_엔진은_debug_구성에서_대체_구현으로_호출된다() = runBlocking {
        val components = createAppComponents(InstrumentationRegistry.getInstrumentation().targetContext)
        assertEquals(
            EngineResult.Success(TripInterpretation(TripConditions(
                departureStation = "서울", arrivalStation = "부산", travelDate = "2026-11-05",
            ))),
            components.tripInterpreter.interpret(
                TripInterpretationRequest("요청", "2026-11-04T09:00:00+09:00"),
            ),
        )
        assertEquals(EngineResult.Success(Unit), components.speechOutput.speak("대체 안내"))
        val image = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        try {
            assertEquals(
                EngineResult.Success(OcrResult(7, emptyList())),
                components.ocr.recognize(OcrRequest(7, image)),
            )
            assertFalse(image.isRecycled)
        } finally {
            image.recycle()
        }
    }

    @Test
    fun 대체_OCR은_호출별_식별자와_지정한_좌표를_보존하고_입력은_앱이_해제한다() = runBlocking {
        val line = OcrLine("09:30", ScreenBounds(1, 2, 15, 10))
        val engine = FakeOcrEngine(MutableStateFlow(DevScenario.SUCCESS), listOf(line))
        val image = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        try {
            for (id in listOf(8L, 9L)) {
                assertEquals(
                    EngineResult.Success(OcrResult(id, listOf(line))),
                    engine.recognize(OcrRequest(id, image)),
                )
                assertFalse(image.isRecycled)
            }
        } finally {
            image.recycle()
        }
    }

    @Test
    fun 대체_OCR은_실패와_취소를_구분하고_취소된_입력을_해제하지_않는다() = runBlocking {
        val scenario = MutableStateFlow(DevScenario.FAILURE)
        val engine = FakeOcrEngine(scenario)
        val image = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        try {
            val request = OcrRequest(10, image)
            assertEquals(EngineResult.Failure(EngineError.FAILED), engine.recognize(request))
            scenario.value = DevScenario.TIMEOUT
            assertNull(withTimeoutOrNull(50) { engine.recognize(request) })
            assertFalse(image.isRecycled)
        } finally {
            image.recycle()
        }
    }
}
