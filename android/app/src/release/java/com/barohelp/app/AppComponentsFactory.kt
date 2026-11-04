package com.barohelp.app

import com.barohelp.app.engine.AssistantEngine
import com.barohelp.app.engine.AssistantReply
import com.barohelp.app.engine.AssistantRequest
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** 실제 엔진이 연결되기 전 release는 미연결을 알리고, 어떤 화면도 도움 대상으로 허용하지 않는다. */
fun createAppComponents(): AppComponents = AppComponents(
    speech = object : SpeechRecognitionEngine {
        override fun start(): SpeechRecognition = object : SpeechRecognition {
            override val events: Flow<SpeechEvent> =
                flowOf(SpeechEvent.Failed(EngineError.NOT_AVAILABLE))

            override fun finishSpeaking() = Unit
        }
    },
    assistant = object : AssistantEngine {
        override suspend fun respond(request: AssistantRequest): EngineResult<AssistantReply> =
            EngineResult.Failure(EngineError.NOT_AVAILABLE)
    },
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
    targets = emptySet(),
    devTools = null,
)
