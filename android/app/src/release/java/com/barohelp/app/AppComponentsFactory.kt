package com.barohelp.app

import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.model.AssistantEngine
import com.barohelp.app.model.AssistantReply
import com.barohelp.app.model.AssistantRequest
import com.barohelp.app.perception.OcrEngine
import com.barohelp.app.perception.OcrImage
import com.barohelp.app.perception.OcrResult
import com.barohelp.app.speech.SpeechEvent
import com.barohelp.app.speech.SpeechRecognition
import com.barohelp.app.speech.SpeechRecognitionEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** 실제 엔진이 연결되기 전 release는 미연결을 알리고, 어떤 화면도 도움 대상으로 허용하지 않는다. */
fun createAppComponents(): AppComponents = AppComponents(
    speech = object : SpeechRecognitionEngine {
        override fun start(languageTag: String): SpeechRecognition = object : SpeechRecognition {
            override val events: Flow<SpeechEvent> =
                flowOf(SpeechEvent.Failed(EngineError.NOT_AVAILABLE))

            override fun finishSpeaking() = Unit
        }
    },
    ocr = object : OcrEngine {
        override suspend fun recognize(image: OcrImage): EngineResult<OcrResult> =
            EngineResult.Failure(EngineError.NOT_AVAILABLE)
    },
    assistant = object : AssistantEngine {
        override suspend fun respond(request: AssistantRequest): EngineResult<AssistantReply> =
            EngineResult.Failure(EngineError.NOT_AVAILABLE)
    },
    targets = emptyList(),
    devTools = null,
)
