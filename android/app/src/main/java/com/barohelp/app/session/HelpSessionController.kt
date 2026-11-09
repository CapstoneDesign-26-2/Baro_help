package com.barohelp.app.session

import com.barohelp.app.accessibility.ObservedNode
import com.barohelp.app.accessibility.ScreenGateway
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.accessibility.TapResult
import com.barohelp.app.accessibility.TargetRef
import com.barohelp.app.engine.AssistantEngine
import com.barohelp.app.engine.AssistantReply
import com.barohelp.app.engine.AssistantRequest
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.ExpectedChange
import com.barohelp.app.engine.HelpMode
import com.barohelp.app.engine.QuestionAnswer
import com.barohelp.app.engine.SpeechEvent
import com.barohelp.app.engine.SpeechRecognition
import com.barohelp.app.engine.SpeechRecognitionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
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
 * 도움 세션의 유일한 상태 소유자. 화면과 오버레이는 [state]를 표시하고 명령만 호출한다.
 *
 * 규칙 두 가지만 기억하면 읽을 수 있다.
 * 1. 오래 걸리는 일은 [work] 하나만 돈다. 새 일을 시작하거나 멈추면 이전 일은 취소되어 늦은 결과가 적용되지 않는다.
 * 2. [guide]·[act]처럼 관찰값을 돌려주는 함수가 null을 돌려주면 세션이 이미 끝난 것이다.
 *
 * scope의 단일 스레드에서 호출한다.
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

    private var work: Job? = null
    private var recognition: SpeechRecognition? = null
    private var userRequest = ""
    private var goalConfirmed = false
    private val answers = mutableListOf<QuestionAnswer>()

    init {
        scope.launch {
            screen.connected.collect { connected ->
                if (!connected && _state.value is HelpSessionState.Assisting) {
                    fail(FailureReason.SERVICE_LOST, duringAssistance = true)
                }
            }
        }
    }

    // ---- 요청 받기: 앱 패널에서 호출한다 ----

    fun begin() {
        if (_state.value !is HelpSessionState.Idle && _state.value !is HelpSessionState.Finished) return
        cancelWork()
        _state.value = HelpSessionState.Input(isRetry = false)
    }

    fun startVoice() {
        if (_state.value !is HelpSessionState.Input) return
        _state.value = HelpSessionState.Listening(partialText = "")
        val started = speech.start()
        launchWork { listen(started) }
        recognition = started
    }

    fun finishVoice() {
        val listening = _state.value as? HelpSessionState.Listening ?: return
        val current = recognition ?: return
        if (listening.isFinishing) return
        _state.value = listening.copy(isFinishing = true)
        current.finishSpeaking()
    }

    fun cancelVoice() {
        if (_state.value !is HelpSessionState.Listening) return
        cancelWork()
        _state.value = HelpSessionState.Input(isRetry = false)
    }

    fun submitText(text: String) {
        if (_state.value !is HelpSessionState.Input || text.isBlank()) return
        startRequest(text)
    }

    fun confirmGoal(confirmed: Boolean) {
        if (_state.value !is HelpSessionState.ConfirmGoal) return
        if (confirmed) {
            goalConfirmed = true
            interpret()
        } else {
            _state.value = HelpSessionState.Input(isRetry = true)
        }
    }

    fun answerQuestion(option: String) {
        val current = _state.value as? HelpSessionState.Question ?: return
        if (current.reply.options.none { it.label == option }) return
        answers += QuestionAnswer(current.reply.question, option)
        interpret()
    }

    /** 거절하면 모은 조건을 버리고 질문부터 다시 받는다. */
    fun confirmPlan(confirmed: Boolean) {
        if (_state.value !is HelpSessionState.ConfirmPlan) return
        if (confirmed) {
            _state.value = HelpSessionState.ChooseMode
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

    // ---- 끝내기 ----

    /** 진행 중인 일을 취소한다. 이미 OS에 전달한 동작은 되돌리지 않는다. */
    fun stop() {
        val current = _state.value
        if (current is HelpSessionState.Idle || current is HelpSessionState.Finished) return
        cancelWork()
        _state.value = if (current is HelpSessionState.Assisting) HelpSessionState.Stopped else HelpSessionState.Idle
    }

    fun reset() {
        if (_state.value is HelpSessionState.Finished) _state.value = HelpSessionState.Idle
    }

    // ---- 요청 해석 ----

    private suspend fun listen(started: SpeechRecognition) {
        val last = withTimeoutOrNull(timing.speechTimeoutMillis) {
            started.events.firstOrNull { event ->
                if (event is SpeechEvent.Partial) {
                    val listening = _state.value as? HelpSessionState.Listening
                    if (listening != null && !listening.isFinishing) _state.value = listening.copy(partialText = event.text)
                }
                event !is SpeechEvent.Partial
            }
        }
        when (last) {
            is SpeechEvent.Final -> startRequest(last.text)
            is SpeechEvent.Failed -> fail(last.error.toFailureReason(), duringAssistance = false)
            else -> fail(FailureReason.ENGINE_TIMEOUT, duringAssistance = false)
        }
    }

    private fun startRequest(text: String) {
        userRequest = text.trim()
        if (userRequest.isEmpty()) {
            _state.value = HelpSessionState.Input(isRetry = true)
            return
        }
        goalConfirmed = false
        answers.clear()
        interpret()
    }

    private fun interpret() {
        _state.value = HelpSessionState.Understanding
        launchWork {
            val reply = when (val result = ask(mode = null, observation = null)) {
                is EngineResult.Failure -> {
                    fail(result.error.toFailureReason(), duringAssistance = false)
                    return@launchWork
                }
                is EngineResult.Success -> result.value
            }
            _state.value = when {
                reply is AssistantReply.ConfirmGoal && !goalConfirmed ->
                    HelpSessionState.ConfirmGoal(userRequest, reply)
                reply is AssistantReply.Clarify && goalConfirmed -> HelpSessionState.Question(reply)
                reply is AssistantReply.ConfirmPlan && goalConfirmed -> HelpSessionState.ConfirmPlan(reply)
                reply is AssistantReply.Unsupported -> {
                    fail(FailureReason.UNSUPPORTED_REQUEST, reply.reason, duringAssistance = false)
                    return@launchWork
                }
                else -> {
                    fail(FailureReason.INVALID_PROPOSAL, duringAssistance = false)
                    return@launchWork
                }
            }
        }
    }

    // ---- 도움 진행: 묻기 → 안내 또는 누르기 → 새 화면 확인을 반복한다 ----

    private suspend fun assist(mode: HelpMode) {
        var observation = awaitTarget(mode, FailureReason.TARGET_NOT_AVAILABLE) ?: return
        repeat(timing.maxSteps) {
            _state.value = HelpSessionState.Thinking(mode)
            val reply = when (val result = ask(mode, observation)) {
                is EngineResult.Failure -> {
                    fail(result.error.toFailureReason(), duringAssistance = true)
                    return
                }
                is EngineResult.Success -> result.value
            }
            if (reply is AssistantReply.Finished) {
                _state.value = HelpSessionState.Completed(reply.message)
                return
            }
            if (reply is AssistantReply.Unsupported) {
                fail(FailureReason.UNSUPPORTED_REQUEST, reply.reason, duringAssistance = true)
                return
            }
            // 제안을 기다리는 동안 화면이 바뀌었으면 옛 화면 기준 제안을 버리고 다시 묻는다.
            val latest = screen.observation.value
            if (latest != null && latest.version != observation.version) {
                observation = latest
                return@repeat
            }
            observation = when {
                reply is AssistantReply.GuideStep && mode == HelpMode.GUIDE -> guide(reply, observation)
                reply is AssistantReply.ActionStep && mode == HelpMode.AUTOMATE -> act(reply, observation)
                else -> {
                    fail(FailureReason.INVALID_PROPOSAL, duringAssistance = true)
                    null
                }
            } ?: return
        }
        fail(FailureReason.STEP_LIMIT, duringAssistance = true)
    }

    /** 대상을 강조하고 사용자가 눌러 화면이 바뀔 때까지 기다린다. */
    private suspend fun guide(step: AssistantReply.GuideStep, base: ScreenObservation): ScreenObservation? {
        validTarget(step.target, step.expected, base) ?: return null
        var current = base
        while (true) {
            val node = current.findUnique(step.target)
            if (node == null || step.expected.isMetBy(current)) return current
            _state.value = HelpSessionState.Guiding(step, node.bounds)
            val changed = screen.observation.first { it?.version != current.version }
            current = changed ?: awaitTarget(HelpMode.GUIDE, FailureReason.TARGET_LEFT) ?: return null
        }
    }

    /** 한 번만 누르고 기대한 변화를 확인한다. 변화가 없으면 재시도하지 않고 멈춘다. */
    private suspend fun act(step: AssistantReply.ActionStep, base: ScreenObservation): ScreenObservation? {
        val node = validTarget(step.target, step.expected, base) ?: return null
        _state.value = HelpSessionState.Automating(step, node.bounds)
        delay(timing.actionDelayMillis)

        when (screen.tap(step.target, base.version)) {
            TapResult.SENT -> Unit
            TapResult.SCREEN_CHANGED -> return screen.observation.value ?: leftTarget()
            TapResult.FAILED -> {
                fail(FailureReason.ACTION_REJECTED, duringAssistance = true)
                return null
            }
        }

        val progressed = withTimeoutOrNull(timing.progressTimeoutMillis) {
            screen.observation.first { it == null || step.expected.isMetBy(it) }
        }
        if (progressed != null) return progressed
        if (screen.observation.value == null) return leftTarget()
        fail(FailureReason.NO_PROGRESS, duringAssistance = true)
        return null
    }

    /**
     * AI 제안을 믿지 않고 검사한다. 대상이 정확히 하나여야 하고,
     * 기대 조건이 이미 충족돼 있으면 누른 효과를 확인할 수 없으므로 거부한다.
     */
    private fun validTarget(target: TargetRef, expected: ExpectedChange, base: ScreenObservation): ObservedNode? {
        val node = base.findUnique(target).takeUnless { expected.isMetBy(base) }
        if (node == null) fail(FailureReason.INVALID_PROPOSAL, duringAssistance = true)
        return node
    }

    private fun leftTarget(): ScreenObservation? {
        fail(FailureReason.TARGET_LEFT, duringAssistance = true)
        return null
    }

    private suspend fun awaitTarget(mode: HelpMode, failure: FailureReason): ScreenObservation? {
        screen.observation.value?.let { return it }
        _state.value = HelpSessionState.WaitingForTarget(mode)
        val found = withTimeoutOrNull(timing.targetWaitMillis) {
            screen.observation.first { it != null }
        }
        if (found == null) fail(failure, duringAssistance = true)
        return found
    }

    // ---- 공통 ----

    private suspend fun ask(mode: HelpMode?, observation: ScreenObservation?): EngineResult<AssistantReply> {
        val result = withTimeoutOrNull(timing.assistantTimeoutMillis) {
            assistant.respond(AssistantRequest(userRequest, answers.toList(), goalConfirmed, mode, observation))
        } ?: EngineResult.Failure(EngineError.TIMEOUT)
        // 취소에 협조하지 않는 엔진의 늦은 응답도 여기서 버린다.
        currentCoroutineContext().ensureActive()
        return result
    }

    private fun launchWork(block: suspend () -> Unit) {
        cancelWork()
        work = scope.launch { block() }
    }

    private fun cancelWork() {
        work?.cancel()
        work = null
        recognition = null
    }

    private fun fail(reason: FailureReason, detail: String? = null, duringAssistance: Boolean) {
        cancelWork()
        _state.value = HelpSessionState.Failed(reason, detail, duringAssistance)
    }

    private fun EngineError.toFailureReason(): FailureReason = when (this) {
        EngineError.NOT_AVAILABLE -> FailureReason.ENGINE_NOT_AVAILABLE
        EngineError.TIMEOUT -> FailureReason.ENGINE_TIMEOUT
        EngineError.FAILED -> FailureReason.ENGINE_FAILED
    }
}
