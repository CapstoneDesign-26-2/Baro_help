package com.barohelp.app.engine

import kotlinx.coroutines.flow.Flow

/**
 * 단발 음성 인식의 연결 계약.
 * [SpeechRecognition.events]를 수집하면 시작하고, 수집을 취소하면 인식을 버린다.
 */
interface SpeechRecognitionEngine {
    fun start(): SpeechRecognition
}

interface SpeechRecognition {
    val events: Flow<SpeechEvent>

    /** 사용자가 말을 마쳤음을 알린다. 엔진은 확정 결과 또는 실패로 끝낸다. */
    fun finishSpeaking()
}

sealed interface SpeechEvent {
    /** 이전 작업/자원을 기다리는 단계. 마이크 사용 준비가 아니다. */
    data object Preparing : SpeechEvent
    /** 마이크 녹음이 실제로 시작된 뒤 전달한다. */
    data object Ready : SpeechEvent
    /** 수동/자동 녹음 종료 뒤 추론 전에 전달한다. */
    data object Processing : SpeechEvent
    data class Partial(val text: String) : SpeechEvent
    data class Final(val text: String) : SpeechEvent
    data class Failed(val error: EngineError) : SpeechEvent
}
