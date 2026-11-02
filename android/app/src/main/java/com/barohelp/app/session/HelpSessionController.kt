package com.barohelp.app.session

import com.barohelp.app.accessibility.DispatchResult
import com.barohelp.app.accessibility.ScreenCommand
import com.barohelp.app.accessibility.ScreenGateway
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.model.AllowedAction
import com.barohelp.app.model.AssistantEngine
import com.barohelp.app.model.AssistantReply
import com.barohelp.app.model.AssistantRequest
import com.barohelp.app.model.HelpMode
import com.barohelp.app.model.QuestionAnswer
import com.barohelp.app.perception.ScreenObservation
import com.barohelp.app.speech.SpeechEvent
import com.barohelp.app.speech.SpeechRecognition
import com.barohelp.app.speech.SpeechRecognitionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class SessionTiming(
    val assistantTimeoutMillis: Long = 8_000,
    val speechTimeoutMillis: Long = 30_000,
    val targetWaitMillis: Long = 60_000,
    val actionDelayMillis: Long = 900,
    val progressTimeoutMillis: Long = 5_000,
    val maxSteps: Int = 30,
)

/**
 * 화면 수명과 분리된 도움 세션의 유일한 상태 소유자. 전달받은 scope의 단일 스레드에서 호출한다.
 * 한 번에 작업 하나만 돌리며, 상태를 바꾸는 명령은 이전 작업을 취소해 늦은 결과가 적용되지 않게 한다.
 */
class HelpSessionController(
    private val scope: CoroutineScope,
    private val speech: SpeechRecognitionEngine,
    private val assistant: AssistantEngine,
    private val screen: ScreenGateway,
    private val timing: SessionTiming = SessionTiming(),
) {
    private val _state = MutableStateFlow<HelpSessionState>(HelpSessionState.Idle)
    val state: StateFlow<HelpSessionState> = _state.asStateFlow()

    private var sessionId = 0L
    private var requestId = 0L
    private var work: Job? = null
    private var recognition: SpeechRecognition? = null
    private var userRequest = ""
    private var goalConfirmed = false
    private var goalSummary = ""
    private val answers = mutableListOf<QuestionAnswer>()

    init {
        scope.launch {
            screen.connected.collect { connected ->
                if (!connected && _state.value is HelpSessionState.Assisting) {
                    fail(FailureReason.SERVICE_LOST)
                }
            }
        }
    }

    fun begin() {
        if (_state.value !is HelpSessionState.Idle && _state.value !is HelpSessionState.Finished) return
        cancelWork()
        sessionId++
        userRequest = ""
        resetGoal()
        _state.value = HelpSessionState.Input(isRetry = false)
    }

    fun startVoice() {
        if (_state.value !is HelpSessionState.Input) return
        val started = speech.start()
        recognition = started
        _state.value = HelpSessionState.Listening(partialText = "")
        launchWork { collectSpeech(started) }
    }

    fun finishVoice() {
        if (_state.value is HelpSessionState.Listening) recognition?.finishSpeaking()
    }

    fun cancelVoice() {
        if (_state.value !is HelpSessionState.Listening) return
        cancelWork()
        _state.value = HelpSessionState.Input(isRetry = false)
    }

    fun submitText(text: String) {
        if (_state.value !is HelpSessionState.Input) return
        val request = text.trim()
        if (request.isEmpty()) return
        userRequest = request
        resetGoal()
        interpret()
    }

    fun answerQuestion(option: String) {
        val current = _state.value as? HelpSessionState.Question ?: return
        if (current.options.none { it.label == option }) return
        answers += QuestionAnswer(current.question, option)
        interpret()
    }

    fun confirmGoal(confirmed: Boolean) {
        val current = _state.value as? HelpSessionState.ConfirmGoal ?: return
        if (confirmed) {
            goalConfirmed = true
            goalSummary = current.summary
            interpret()
        } else {
            _state.value = HelpSessionState.Input(isRetry = true)
        }
    }

    /** 거절하면 모은 조건을 버리고 질문부터 다시 받는다. */
    fun confirmPlan(confirmed: Boolean) {
        if (_state.value !is HelpSessionState.ConfirmPlan) return
        if (confirmed) {
            _state.value = HelpSessionState.ChooseMode(goalSummary)
        } else {
            answers.clear()
            interpret()
        }
    }

    fun chooseMode(mode: HelpMode) {
        if (_state.value !is HelpSessionState.ChooseMode) return
        if (!screen.connected.value) {
            fail(FailureReason.ACCESSIBILITY_OFF, duringAssistance = false)
            return
        }
        _state.value = HelpSessionState.WaitingForTarget(mode)
        launchWork { assist(mode) }
    }

    /** 진행 중인 인식·해석·안내·실행의 후속 동작을 모두 막는다. 이미 OS에 전달한 동작은 되돌리지 않는다. */
    fun stop() {
        val current = _state.value
        if (current is HelpSessionState.Idle || current is HelpSessionState.Finished) return
        cancelWork()
        _state.value = HelpSessionState.Stopped(duringAssistance = current is HelpSessionState.Assisting)
    }

    fun reset() {
        if (_state.value !is HelpSessionState.Finished) return
        cancelWork()
        _state.value = HelpSessionState.Idle
    }

    private fun resetGoal() {
        answers.clear()
        goalConfirmed = false
        goalSummary = ""
    }

    private fun launchWork(block: suspend () -> Unit) {
        cancelWork()
        work = scope.launch { block() }
    }

    private fun cancelWork() {
        requestId++
        work?.cancel()
        work = null
        recognition = null
    }

    private suspend fun collectSpeech(started: SpeechRecognition) {
        val finished = withTimeoutOrNull(timing.speechTimeoutMillis) {
            started.events.collect { event ->
                when (event) {
                    is SpeechEvent.Partial -> _state.value = HelpSessionState.Listening(event.text)
                    is SpeechEvent.Final -> {
                        userRequest = event.text.trim()
                        resetGoal()
                        recognition = null
                        if (userRequest.isEmpty()) {
                            _state.value = HelpSessionState.Input(isRetry = true)
                        } else {
                            interpret()
                        }
                        currentCoroutineContext().ensureActive()
                    }
                    is SpeechEvent.Failed -> {
                        fail(event.error.toFailureReason(), duringAssistance = false)
                        currentCoroutineContext().ensureActive()
                    }
                }
            }
            true
        }
        if (finished == null) fail(FailureReason.ENGINE_TIMEOUT, duringAssistance = false)
    }

    private fun interpret() {
        _state.value = HelpSessionState.Understanding(userRequest)
        launchWork {
            when (val result = ask(mode = null, observation = null)) {
                is EngineResult.Failure -> fail(result.error.toFailureReason(), duringAssistance = false)
                is EngineResult.Success -> when (val reply = result.value) {
                    is AssistantReply.Clarify -> _state.value = HelpSessionState.Question(
                        userRequest,
                        reply.question,
                        reply.options,
                        reply.note,
                        reply.position,
                        reply.total,
                    )
                    is AssistantReply.ConfirmGoal ->
                        if (goalConfirmed) {
                            fail(FailureReason.INVALID_PROPOSAL, duringAssistance = false)
                        } else {
                            _state.value = HelpSessionState.ConfirmGoal(userRequest, reply.summary, reply.emphasized)
                        }
                    is AssistantReply.ConfirmPlan ->
                        if (goalConfirmed) {
                            _state.value = HelpSessionState.ConfirmPlan(reply.rows)
                        } else {
                            fail(FailureReason.INVALID_PROPOSAL, duringAssistance = false)
                        }
                    is AssistantReply.Unsupported ->
                        fail(FailureReason.UNSUPPORTED_REQUEST, reply.reason, duringAssistance = false)
                    else -> fail(FailureReason.INVALID_PROPOSAL, duringAssistance = false)
                }
            }
        }
    }

    private suspend fun assist(mode: HelpMode) {
        val first = awaitTarget(mode, failure = FailureReason.TARGET_NOT_AVAILABLE) ?: return
        var observation: ScreenObservation = first
        repeat(timing.maxSteps) {
            _state.value = HelpSessionState.Thinking(mode)
            val result = ask(mode, observation)
            val next = when (result) {
                is EngineResult.Failure -> {
                    fail(result.error.toFailureReason())
                    return
                }
                is EngineResult.Success -> when (val reply = result.value) {
                    is AssistantReply.Finished -> {
                        _state.value = HelpSessionState.Completed(reply.message)
                        return
                    }
                    is AssistantReply.Unsupported -> {
                        fail(FailureReason.UNSUPPORTED_REQUEST, reply.reason)
                        return
                    }
                    is AssistantReply.GuideStep ->
                        if (mode == HelpMode.GUIDE) guide(reply, observation) else null
                    is AssistantReply.ActionStep ->
                        if (mode == HelpMode.AUTOMATE) act(reply, observation) else null
                    else -> null
                }
            }
            observation = next ?: run {
                if (_state.value is HelpSessionState.Assisting) fail(FailureReason.INVALID_PROPOSAL)
                return
            }
        }
        fail(FailureReason.STEP_LIMIT)
    }

    /** 대상을 강조하고 사용자의 조작으로 화면이 바뀔 때까지 기다린 뒤 다음 관찰을 돌려준다. */
    private suspend fun guide(step: AssistantReply.GuideStep, base: ScreenObservation): ScreenObservation? {
        var current = base
        // 제안을 기다리는 동안 화면이 바뀌었으면 옛 화면 기준 제안을 표시하지 않고 다시 묻는다.
        val latest = screen.observation.value
        if (latest != null && latest.version != base.version) return latest
        if (step.expected.isMetBy(base)) return null
        base.findUnique(step.target) ?: return null
        while (true) {
            val node = current.findUnique(step.target)
            if (node == null || step.expected.isMetBy(current)) return current
            _state.value = HelpSessionState.Guiding(step.title, step.body, node.bounds, step.plan)
            val changed = screen.observation.first { it?.version != current.version }
            current = changed ?: run {
                _state.value = HelpSessionState.WaitingForTarget(HelpMode.GUIDE)
                awaitTarget(HelpMode.GUIDE, failure = FailureReason.TARGET_LEFT) ?: return null
            }
        }
    }

    /** 한 동작만 전달하고 새 관찰의 기대 조건을 확인한다. 진척이 없으면 재시도하지 않고 멈춘다. */
    private suspend fun act(step: AssistantReply.ActionStep, base: ScreenObservation): ScreenObservation? {
        val latest = screen.observation.value
        if (latest != null && latest.version != base.version) return latest
        // 이미 충족된 조건은 진척을 증명하지 못하므로, 같은 버튼을 반복해 누르지 않도록 제안을 거부한다.
        if (step.expected.isMetBy(base)) return null
        val node = base.findUnique(step.target) ?: return null
        _state.value = HelpSessionState.Automating(step.description, node.bounds, step.plan)
        delay(timing.actionDelayMillis)

        val dispatched = screen.perform(ScreenCommand(step.action, step.target, base.version))
        when (dispatched) {
            DispatchResult.DISPATCHED -> Unit
            DispatchResult.SCREEN_CHANGED -> return screen.observation.value ?: failLeft()
            DispatchResult.UNAVAILABLE -> {
                fail(FailureReason.SERVICE_LOST)
                return null
            }
            DispatchResult.TARGET_NOT_FOUND, DispatchResult.REJECTED -> {
                fail(FailureReason.ACTION_REJECTED)
                return null
            }
        }

        val progressed = withTimeoutOrNull(timing.progressTimeoutMillis) {
            screen.observation.first { it == null || step.expected.isMetBy(it) }
        }
        return when {
            progressed != null -> progressed
            screen.observation.value == null -> failLeft()
            else -> {
                fail(FailureReason.NO_PROGRESS)
                null
            }
        }
    }

    private fun failLeft(): ScreenObservation? {
        fail(FailureReason.TARGET_LEFT)
        return null
    }

    private suspend fun awaitTarget(mode: HelpMode, failure: FailureReason): ScreenObservation? {
        screen.observation.value?.let { return it }
        _state.value = HelpSessionState.WaitingForTarget(mode)
        val found = withTimeoutOrNull(timing.targetWaitMillis) {
            screen.observation.first { it != null }
        }
        if (found == null) fail(failure)
        return found
    }

    private suspend fun ask(mode: HelpMode?, observation: ScreenObservation?): EngineResult<AssistantReply> {
        val id = ++requestId
        val result = withTimeoutOrNull(timing.assistantTimeoutMillis) {
            assistant.respond(
                AssistantRequest(
                    sessionId = sessionId,
                    requestId = id,
                    userRequest = userRequest,
                    answers = answers.toList(),
                    goalConfirmed = goalConfirmed,
                    mode = mode,
                    allowedActions = setOf(AllowedAction.TAP),
                    observation = observation,
                ),
            )
        } ?: EngineResult.Failure(EngineError.TIMEOUT)
        // 취소에 협조하지 않는 엔진의 늦은 응답도 여기서 버린다.
        currentCoroutineContext().ensureActive()
        return result
    }

    private fun fail(reason: FailureReason, detail: String? = null, duringAssistance: Boolean = true) {
        cancelWork()
        _state.value = HelpSessionState.Failed(reason, detail, duringAssistance)
    }

    private fun EngineError.toFailureReason(): FailureReason = when (this) {
        EngineError.NOT_AVAILABLE -> FailureReason.ENGINE_NOT_AVAILABLE
        EngineError.TIMEOUT -> FailureReason.ENGINE_TIMEOUT
        EngineError.FAILED -> FailureReason.ENGINE_FAILED
    }
}
