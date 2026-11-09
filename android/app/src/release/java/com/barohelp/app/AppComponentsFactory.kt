package com.barohelp.app

import android.content.Context
import com.barohelp.app.engine.AssistantEngine
import com.barohelp.app.engine.AssistantReply
import com.barohelp.app.engine.AssistantRequest
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.SpeechEvent
import com.barohelp.app.engine.SpeechRecognition
import com.barohelp.app.engine.SpeechRecognitionEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** 실제 엔진이 연결되기 전 release는 미연결을 알리고, 어떤 화면도 도움 대상으로 허용하지 않는다. */
fun createAppComponents(@Suppress("UNUSED_PARAMETER") context: Context): AppComponents = AppComponents(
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
    targets = emptySet(),
    devTools = null,
)
