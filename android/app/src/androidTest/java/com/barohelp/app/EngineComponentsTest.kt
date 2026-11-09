package com.barohelp.app

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.dev.FakeTripInterpretationEngine
import com.barohelp.app.dev.FakeSpeechOutputEngine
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
    fun 대체_엔진의_계약을_실제_앱_구성과_독립적으로_검증한다() = runBlocking {
        val scenario = MutableStateFlow(DevScenario.SUCCESS)
        val reply = TripInterpretation(TripConditions())
        val interpreter = FakeTripInterpretationEngine(scenario, reply)
        assertEquals(
            EngineResult.Success(reply),
            interpreter.interpret(
                TripInterpretationRequest("요청", "2026-11-04T09:00:00+09:00"),
            ),
        )
        assertEquals(EngineResult.Success(Unit), FakeSpeechOutputEngine(scenario).speak("대체 안내"))
        val image = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        try {
            assertEquals(
                EngineResult.Success(OcrResult(7, emptyList())),
                FakeOcrEngine(scenario).recognize(OcrRequest(7, image)),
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
