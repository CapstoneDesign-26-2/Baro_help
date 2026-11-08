package com.barohelp.app

import android.content.Context

import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.SpeechEvent
import com.barohelp.app.engine.SpeechRecognition
import com.barohelp.app.engine.SpeechRecognitionEngine
import com.barohelp.app.engine.TripInterpretationEngine
import com.barohelp.app.engine.TripInterpretationRequest
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.OcrEngine
import com.barohelp.app.engine.OcrRequest
import com.barohelp.app.engine.OcrResult
import com.barohelp.app.engine.SpeechOutputEngine
import com.barohelp.app.korail.KorailFlowRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** 코레일톡 규칙은 구성하되 담당 엔진 미연결은 NOT_AVAILABLE로 알린다. */
fun createAppComponents(context: Context): AppComponents = AppComponents(
    speech = object : SpeechRecognitionEngine {
        override fun start(): SpeechRecognition = object : SpeechRecognition {
            override val events: Flow<SpeechEvent> =
                flowOf(SpeechEvent.Failed(EngineError.NOT_AVAILABLE))

            override fun finishSpeaking() = Unit
        }
    },
    rules = KorailFlowRules(),
    tripInterpreter = object : TripInterpretationEngine {
        override suspend fun interpret(request: TripInterpretationRequest): EngineResult<TripInterpretation> =
            EngineResult.Failure(EngineError.NOT_AVAILABLE)
    },
    ocr = object : OcrEngine {
        override suspend fun recognize(request: OcrRequest): EngineResult<OcrResult> =
            EngineResult.Failure(EngineError.NOT_AVAILABLE)
    },
    speechOutput = object : SpeechOutputEngine {
        override suspend fun speak(text: String): EngineResult<Unit> =
            EngineResult.Failure(EngineError.NOT_AVAILABLE)
    },
    speechRequiresMicrophone = false,
    targets = setOf(KorailFlowRules.PACKAGE),
    engineKind = "NOT_AVAILABLE",
    devTools = null,
)
