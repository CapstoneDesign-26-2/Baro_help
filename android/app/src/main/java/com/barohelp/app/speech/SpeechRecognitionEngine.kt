package com.barohelp.app.speech

import com.barohelp.app.engine.EngineError
import kotlinx.coroutines.flow.Flow

/**
 * 단발 음성 인식의 연결 계약.
 * [SpeechRecognition.events]를 수집하면 시작하고, 수집을 취소하면 인식을 버린다.
 */
interface SpeechRecognitionEngine {
    fun start(languageTag: String = "ko-KR"): SpeechRecognition
}

interface SpeechRecognition {
    val events: Flow<SpeechEvent>

    /** 사용자가 말을 마쳤음을 알린다. 엔진은 확정 결과 또는 실패로 끝낸다. */
    fun finishSpeaking()
}

sealed interface SpeechEvent {
    data class Partial(val text: String) : SpeechEvent
    data class Final(val text: String) : SpeechEvent
    data class Failed(val error: EngineError) : SpeechEvent
}
