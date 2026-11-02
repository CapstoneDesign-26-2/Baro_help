package com.barohelp.app.model

import com.barohelp.app.engine.EngineResult
import com.barohelp.app.perception.ScreenObservation
import com.barohelp.app.perception.TargetRef

/**
 * 요청 해석과 다음 단계 제안의 연결 계약(초안). 최종 자료형은 모델 담당자와 합의해 고친다.
 * 제안은 앱이 검증한 뒤에만 표시·실행한다. Android 객체를 전달하지 않는다.
 */
interface AssistantEngine {
    suspend fun respond(request: AssistantRequest): EngineResult<AssistantReply>
}

enum class HelpMode { GUIDE, AUTOMATE }

enum class AllowedAction { TAP }

data class QuestionAnswer(val question: String, val answer: String)

data class AssistantRequest(
    val sessionId: Long,
    val requestId: Long,
    val userRequest: String,
    val answers: List<QuestionAnswer>,
    /** null이면 요청 해석 단계, 값이 있으면 확인된 요청의 다음 단계를 묻는다. */
    val mode: HelpMode?,
    val allowedActions: Set<AllowedAction>,
    val observation: ScreenObservation?,
)

sealed interface AssistantReply {
    /** 조건이 부족해 사용자에게 물어야 한다. */
    data class Clarify(val question: String, val options: List<String>) : AssistantReply

    /** 해석을 마쳐 사용자의 확인이 필요하다. */
    data class ConfirmGoal(val summary: String) : AssistantReply

    /** 사용자가 직접 누를 대상을 안내한다. */
    data class GuideStep(
        val target: TargetRef,
        val title: String,
        val body: String,
        val expected: ExpectedChange,
    ) : AssistantReply

    /** 앱이 대신 실행할 한 동작을 제안한다. */
    data class ActionStep(
        val action: AllowedAction,
        val target: TargetRef,
        val description: String,
        val expected: ExpectedChange,
    ) : AssistantReply

    data class Finished(val message: String) : AssistantReply

    data class Unsupported(val reason: String) : AssistantReply
}

/** 동작 뒤 새 관찰에서 확인할 조건. 클릭 API의 반환값을 완료로 해석하지 않기 위해 둔다. */
data class ExpectedChange(val visibleText: String) {
    fun isMetBy(observation: ScreenObservation): Boolean = observation.hasText(visibleText)
}
