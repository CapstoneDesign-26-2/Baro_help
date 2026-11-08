package com.barohelp.app.session

import com.barohelp.app.accessibility.ObservedNode
import com.barohelp.app.accessibility.ScreenGateway
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.accessibility.TapResult
import com.barohelp.app.accessibility.TargetRef
import com.barohelp.app.accessibility.ScreenAction
import com.barohelp.app.diagnostics.DiagnosticPhase
import com.barohelp.app.diagnostics.SessionDiagnostics
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.SpeechEvent
import com.barohelp.app.engine.SpeechRecognition
import com.barohelp.app.engine.SpeechRecognitionEngine
import com.barohelp.app.engine.SpeechOutputEngine
import com.barohelp.app.engine.PassengerCounts
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationEngine
import com.barohelp.app.engine.TripInterpretationRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class SessionTiming(
    val assistantTimeoutMillis: Long = 8_000,
    val speechTimeoutMillis: Long = 30_000,
    val targetWaitMillis: Long = 60_000,
    val actionDelayMillis: Long = 900,
    val progressTimeoutMillis: Long = 5_000,
    val maxSteps: Int = 100,
    val speechOutputTimeoutMillis: Long = 30_000,
    val screenReadRetryCount: Int = 2,
    val screenReadRetryDelayMillis: Long = 1_000,
)

/** 세션 상태와 확인 조건의 유일한 소유자. UI는 표시·명령, 규칙은 화면 단계 결정을 맡는다. */
class HelpSessionController(
    private val scope: CoroutineScope,
    private val speech: SpeechRecognitionEngine,
    private val interpreter: TripInterpretationEngine,
    private val rules: HelpFlowRules,
    private val screen: ScreenGateway,
    private val timing: SessionTiming = SessionTiming(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val speechOutput: SpeechOutputEngine? = null,
    private val monotonicMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val onSpeechOutputFailure: (EngineError) -> Unit = {},
    /** 진단 기록·debug HUD용. 세션 상태 전이를 결정하지 않는다. */
    val diagnostics: SessionDiagnostics = SessionDiagnostics(monotonicMillis = monotonicMillis),
) {
    private val _state = MutableStateFlow<HelpSessionState>(HelpSessionState.Idle)
    val state: StateFlow<HelpSessionState> = _state.asStateFlow()
    private var work: Job? = null
    private var recognition: SpeechRecognition? = null
    private var playback: Job? = null
    private var speechFailureNotified = false
    private var voiceOrigin: HelpSessionState? = null
    private var userRequest = ""
    private var goalConfirmed = false
    private var interpretation: TripInterpretation? = null
    private var confirmedConditions: TripConditions? = null
    var targetPackage: String? = null
        private set

    init {
        scope.launch {
            state.map(::spokenText).distinctUntilChanged().collectLatest { text ->
                // 늦게 예약된 이전 문장은 입력이 이미 시작됐다면 재생하지 않는다.
                if (text != null && spokenText(state.value) == text) {
                    val current = currentCoroutineContext()[Job]!!
                    playback = current
                    try {
                        val result = speechOutput?.let { engine ->
                            withTimeoutOrNull(timing.speechOutputTimeoutMillis) { engine.speak(text) }
                                ?: EngineResult.Failure(EngineError.TIMEOUT)
                        }
                        currentCoroutineContext().ensureActive()
                        if (result is EngineResult.Failure) diagnostics.event("tts.failed", "error" to result.error)
                        if (result is EngineResult.Failure && !speechFailureNotified) {
                            speechFailureNotified = true
                            onSpeechOutputFailure(result.error)
                        }
                    }
                    finally { if (playback === current) playback = null }
                }
            }
        }
        scope.launch {
            screen.connected.collect { connected ->
                if (!connected && _state.value is HelpSessionState.Assisting) {
                    fail(FailureReason.SERVICE_LOST, duringAssistance = true, code = "SERVICE_LOST")
                }
            }
        }
    }

    fun begin() {
        if (_state.value !is HelpSessionState.Idle && _state.value !is HelpSessionState.Finished) return
        cancelWork()
        clearRequest()
        rules.reset()
        speechFailureNotified = false
        targetPackage = screen.observation.value?.packageName
        diagnostics.startSession()
        diagnostics.event("session.target", "observed" to (targetPackage != null))
        move(HelpSessionState.Input(isRetry = false))
    }

    fun submitText(text: String) {
        val current = _state.value
        if (current !is HelpSessionState.Input && current !is HelpSessionState.Question) return
        interpretText(text, current)
    }

    fun answerQuestion(option: String) {
        val current = _state.value as? HelpSessionState.Question ?: return
        if (current.question.options.none { it.label == option }) return
        interpretText(option, current)
    }

    val passengers: PassengerCounts? get() = interpretation?.conditions?.passengers

    fun submitPassengers(adult: Int, senior: Int) {
        val current = _state.value as? HelpSessionState.Question ?: return
        if (current.question.field != "passengers") return
        val selected = PassengerCounts(adult = adult, senior = senior)
        if (!TripConditionPolicy.validPassengers(selected)) return
        val previous = interpretation ?: return
        cancelWork()
        confirmedConditions = null
        interpretation = previous.copy(conditions = previous.conditions.copy(passengers = selected))
        collectConditions()
    }

    fun startVoice() {
        val origin = _state.value
        if (origin !is HelpSessionState.Input && origin !is HelpSessionState.Question) return
        move(HelpSessionState.Listening(""))
        diagnostics.event("speech.started")
        val started = speech.start()
        launchWork {
            voiceOrigin = origin
            recognition = started
            // start()는 세션 객체만 만든다. 실제 인식 수집은 이전 발화 중단 완료 뒤 시작한다.
            playback?.cancelAndJoin()
            listen(started, origin)
        }
    }

    fun finishVoice() {
        if (_state.value is HelpSessionState.Listening) recognition?.finishSpeaking()
    }

    fun cancelVoice() {
        if (_state.value !is HelpSessionState.Listening) return
        val origin = voiceOrigin ?: HelpSessionState.Input(false)
        cancelWork()
        diagnostics.event("speech.finished", "result" to "CANCELLED")
        move(origin)
    }

    fun confirmGoal(confirmed: Boolean) {
        if (_state.value !is HelpSessionState.ConfirmGoal) return
        if (confirmed) {
            goalConfirmed = true
            collectConditions()
        } else {
            confirmedConditions = null
            move(HelpSessionState.Input(isRetry = true, editing = true))
        }
    }

    /** 수정할 때 원래 해석을 보존하고 새 조건은 다시 확인한다. */
    fun confirmPlan(confirmed: Boolean) {
        val current = _state.value as? HelpSessionState.ConfirmPlan ?: return
        confirmedConditions = null
        if (!confirmed) {
            move(HelpSessionState.Input(isRetry = false, editing = true))
            return
        }
        val question = interpretation?.let { TripConditionPolicy.question(it, nowMillis()) }
        if (question != null) {
            move(HelpSessionState.Question(question))
            return
        }
        confirmedConditions = current.plan.conditions
        move(HelpSessionState.ChooseMode)
    }

    fun chooseMode(mode: HelpMode) {
        if (_state.value !is HelpSessionState.ChooseMode) return
        val conditions = confirmedConditions ?: return
        val question = TripConditionPolicy.question(TripInterpretation(conditions), nowMillis())
        if (question != null) {
            confirmedConditions = null
            diagnostics.event("request.reconfirm", "field" to question.field)
            move(HelpSessionState.Question(question))
            return
        }
        if (!screen.connected.value) {
            fail(FailureReason.ACCESSIBILITY_OFF, duringAssistance = false, code = "ACCESSIBILITY_OFF")
            return
        }
        diagnostics.requestConfirmed(mode)
        move(HelpSessionState.WaitingForTarget(mode))
        rules.reset()
        launchWork { assist(mode, conditions) }
    }

    fun stop() {
        val current = _state.value
        if (current is HelpSessionState.Idle || current is HelpSessionState.Finished) return
        cancelWork()
        clearRequest()
        move(if (current is HelpSessionState.Assisting) HelpSessionState.Stopped else HelpSessionState.Idle, "USER_STOP")
    }

    /** 결과 확인으로 Idle이 되어도 진단의 마지막 종료 정보는 지우지 않는다. */
    fun reset() {
        if (_state.value is HelpSessionState.Finished) {
            clearRequest()
            diagnostics.event("result.confirmed")
            move(HelpSessionState.Idle)
        }
    }

    private suspend fun listen(started: SpeechRecognition, origin: HelpSessionState) {
        val last = withTimeoutOrNull(timing.speechTimeoutMillis) {
            started.events.firstOrNull { event ->
                currentCoroutineContext().ensureActive()
                // 중간 인식문 갱신은 전이가 아니므로 진단 이벤트를 남기지 않는다(글자도 기록하지 않음).
                if (event is SpeechEvent.Partial) _state.value = HelpSessionState.Listening(event.text)
                event !is SpeechEvent.Partial
            }
        }
        currentCoroutineContext().ensureActive()
        diagnostics.event("speech.finished", "result" to when (last) {
            is SpeechEvent.Final -> if (last.text.isBlank()) "FINAL_EMPTY" else "FINAL"
            is SpeechEvent.Failed -> "FAILED_${last.error}"
            else -> "TIMEOUT"
        })
        when (last) {
            is SpeechEvent.Final -> if (last.text.isBlank()) {
                move(origin)
            } else interpretText(last.text, origin)
            is SpeechEvent.Failed -> fail(last.error.toFailureReason(), duringAssistance = false, code = "SPEECH_${last.error}")
            else -> fail(FailureReason.ENGINE_TIMEOUT, duringAssistance = false, code = "SPEECH_TIMEOUT")
        }
    }

    private fun interpretText(text: String, origin: HelpSessionState) {
        if (text.isBlank()) return
        if (!goalConfirmed) userRequest = text.trim()
        val request = TripInterpretationRequest(
            userText = text.trim(),
            referenceDateTime = TripConditionPolicy.referenceDateTime(nowMillis()),
            currentInterpretation = interpretation,
            answeringField = (origin as? HelpSessionState.Question)?.question?.field,
        )
        confirmedConditions = null
        move(HelpSessionState.Understanding)
        diagnostics.event("interpret.started", "answeringField" to request.answeringField, "followUp" to (request.currentInterpretation != null))
        launchWork {
            val startedAt = diagnostics.now()
            val result = withTimeoutOrNull(timing.assistantTimeoutMillis) { interpreter.interpret(request) }
                ?: EngineResult.Failure(EngineError.TIMEOUT)
            currentCoroutineContext().ensureActive()
            diagnostics.event("interpret.finished", "result" to if (result is EngineResult.Failure) "FAILURE_${result.error}" else "SUCCESS",
                "durationMs" to diagnostics.now() - startedAt,
                "unresolvedCount" to (result as? EngineResult.Success)?.value?.unresolved?.size)
            when (result) {
                is EngineResult.Failure -> fail(result.error.toFailureReason(), duringAssistance = false, code = "INTERPRET_${result.error}")
                is EngineResult.Success -> {
                    interpretation = result.value
                    if (!goalConfirmed) {
                        move(HelpSessionState.ConfirmGoal(userRequest, TripConditionPolicy.summary(result.value.conditions)))
                    } else collectConditions()
                }
            }
        }
    }

    private fun collectConditions() {
        val current = interpretation ?: return
        val question = TripConditionPolicy.question(current, nowMillis())
        move(if (question != null) HelpSessionState.Question(question)
        else HelpSessionState.ConfirmPlan(TripConditionPolicy.plan(current.conditions)))
    }

    /** 정상 화면의 진행은 앱 규칙으로만 결정하며 AI를 호출하지 않는다. */
    private suspend fun assist(mode: HelpMode, conditions: TripConditions) {
        var observation = awaitTarget(mode, FailureReason.TARGET_NOT_AVAILABLE) ?: return
        var unrecognizedUntil: Long? = null
        var readRetries = 0
        var readFailure = "현재 화면을 확인하지 못했어요."
        var readFailureCode = "SCREEN_UNKNOWN"
        val retryLimit = timing.screenReadRetryCount.coerceAtLeast(0)
        repeat(timing.maxSteps) {
            if (TripConditionPolicy.queryTime(conditions, nowMillis()) == null) {
                fail(FailureReason.UNSUPPORTED_REQUEST, "출발 날짜가 지났어요. 조건을 다시 확인해 주세요.", true, "DATE_PASSED")
                return
            }
            move(HelpSessionState.Thinking(mode))
            val kind = rules.screenKind(observation)
            diagnostics.phase(DiagnosticPhase.EVALUATE, "$kind.evaluate", observationVersion = observation.version)
            val reading = if (rules.needsOcr(observation)) {
                val remaining = unrecognizedUntil?.minus(monotonicMillis())
                if (remaining != null && remaining <= 0) {
                    fail(FailureReason.UNSUPPORTED_REQUEST, readFailure, true, readFailureCode, exhausted = "TIME")
                    return
                }
                val readStartedAt = diagnostics.now()
                diagnostics.readStarted("$kind.read", readRetries, retryLimit, remaining, observation.version)
                val read = if (remaining == null) screen.readOcr(observation)
                else withTimeoutOrNull(remaining) { screen.readOcr(observation) } ?: run {
                    diagnostics.readFinished("READ_BUDGET_EXHAUSTED", readStartedAt, null, null)
                    fail(FailureReason.UNSUPPORTED_REQUEST, readFailure, true, readFailureCode, exhausted = "TIME")
                    return
                }
                diagnostics.readFinished(readResult(read), readStartedAt, read.ocr?.frameId, read.ocr?.nodes?.size)
                read
            } else observation
            currentCoroutineContext().ensureActive()
            val decision = rules.nextStep(conditions, reading)
            currentCoroutineContext().ensureActive()
            diagnostics.event("rule.evaluated", "decision" to decision.diagnosticName(), "reasonCode" to decision.diagnosticCode(),
                "screenKind" to kind, "observationVersion" to observation.version)
            val latest = screen.observation.value
            if (latest == null) {
                diagnostics.event("rule.discarded", "reasonCode" to "TARGET_GONE")
                observation = awaitTarget(mode, FailureReason.TARGET_LEFT) ?: return
                return@repeat
            }
            if (latest.version != observation.version) {
                diagnostics.event("rule.discarded", "reasonCode" to "STALE_VERSION", "latestVersion" to latest.version)
                observation = latest
                return@repeat
            }
            if (decision !is RuleDecision.Unrecognized) {
                unrecognizedUntil = null
                readRetries = 0
                diagnostics.recovered()
            }
            when (decision) {
                is RuleDecision.Unrecognized -> {
                    val deadline = unrecognizedUntil ?: (monotonicMillis() + timing.progressTimeoutMillis)
                        .also { unrecognizedUntil = it }
                    readFailure = decision.reason
                    readFailureCode = decision.code
                    val remaining = deadline - monotonicMillis()
                    if (remaining <= 0 || readRetries >= retryLimit) {
                        fail(FailureReason.UNSUPPORTED_REQUEST, decision.reason, true, decision.code,
                            exhausted = if (remaining <= 0) "TIME" else "COUNT")
                        return
                    }
                    readRetries++
                    val wait = minOf(remaining, timing.screenReadRetryDelayMillis.coerceAtLeast(1))
                    diagnostics.retryScheduled(readRetries, retryLimit, wait, decision.code, remaining)
                    delay(wait)
                    currentCoroutineContext().ensureActive()
                    screen.refresh()
                    observation = screen.observation.value ?: observation
                }
                is RuleDecision.Finished -> {
                    move(HelpSessionState.Completed(decision.message), "FINISHED")
                    return
                }
                is RuleDecision.Unsupported -> {
                    fail(FailureReason.UNSUPPORTED_REQUEST, decision.reason, true, decision.code)
                    return
                }
                is RuleDecision.Reconfirm -> {
                    requestConditions(decision.question)
                    return
                }
                is RuleDecision.UserAction -> {
                    move(HelpSessionState.WaitingForUser(mode, decision.title, decision.body))
                    diagnostics.phase(DiagnosticPhase.WAIT_USER, "$kind.user_action")
                    diagnostics.event("wait.enter", "kind" to "USER_ACTION")
                    observation = screen.observation.first { it != null && decision.expected.isMetBy(it) }!!
                    diagnostics.event("wait.resume", "kind" to "USER_ACTION", "observationVersion" to observation.version)
                }
                is RuleDecision.Next -> observation = when (mode) {
                    HelpMode.GUIDE -> guide(decision.step, reading, kind)
                    HelpMode.AUTOMATE -> act(decision.step, reading, kind)
                } ?: return
            }
        }
        fail(FailureReason.STEP_LIMIT, duringAssistance = true, code = "STEP_LIMIT")
    }

    /** 대상을 강조하고 사용자가 눌러 화면이 바뀔 때까지 기다린다. */
    private suspend fun guide(step: HelpStep, base: ScreenObservation, kind: String): ScreenObservation? {
        validTarget(step.target, step.expected, base) ?: return null
        val watchVisual = step.target.ocrFrameId != null || step.action is ScreenAction.Scroll
        if (watchVisual) {
            diagnostics.phase(DiagnosticPhase.VISUAL_CHECK, "$kind.visual_check")
            if (!screen.refreshVisual(base)) {
                fail(FailureReason.UNSUPPORTED_REQUEST, "현재 화면을 다시 확인할 수 없어 이전 좌표 안내를 멈췄어요.", true, "VISUAL_CHECK_FAILED")
                return null
            }
            val current = screen.observation.value ?: return awaitTarget(HelpMode.GUIDE, FailureReason.TARGET_LEFT)
            if (current.version != base.version) {
                diagnostics.event("guide.discarded", "reasonCode" to "VISUAL_CHANGED", "latestVersion" to current.version)
                return current
            }
        }
        move(HelpSessionState.Guiding(step, base.findUnique(step.target)!!.bounds))
        diagnostics.phase(DiagnosticPhase.GUIDE, "$kind.guide")
        diagnostics.event("guide.shown", "action" to step.action.diagnosticName(), "ocrTarget" to (step.target.ocrFrameId != null))
        while (true) {
            val changed = withTimeoutOrNull(1_000) { screen.observation.first { it?.version != base.version } }
            if (changed == null && screen.observation.value != null) {
                if (watchVisual) {
                    if (!screen.refreshVisual(base)) {
                        fail(FailureReason.UNSUPPORTED_REQUEST, "현재 화면을 다시 확인할 수 없어 이전 좌표 안내를 멈췄어요.", true, "VISUAL_CHECK_FAILED")
                        return null
                    }
                    screen.observation.value?.takeIf { it.version != base.version }?.let {
                        diagnostics.event("guide.observed", "result" to "VISUAL_CHANGED", "observationVersion" to it.version)
                        return it
                    }
                }
                continue
            }
            // 사용자가 기대와 다른 곳을 눌렀어도 이전 안내를 유지하지 않고 조건부터 다시 대조한다.
            diagnostics.event("guide.observed", "result" to if (changed != null) "CHANGED" else "TARGET_GONE",
                "observationVersion" to changed?.version)
            return changed ?: awaitTarget(HelpMode.GUIDE, FailureReason.TARGET_LEFT)
        }
    }

    /** 한 번만 누르고 기대한 변화를 확인한다. 변화가 없으면 재시도하지 않고 멈춘다. */
    private suspend fun act(step: HelpStep, base: ScreenObservation, kind: String): ScreenObservation? {
        val node = validTarget(step.target, step.expected, base) ?: return null
        move(HelpSessionState.Automating(step, node.bounds))
        diagnostics.phase(DiagnosticPhase.ACTION_DELAY, "$kind.act", limitMillis = timing.actionDelayMillis)
        diagnostics.event("action.proposed", "action" to step.action.diagnosticName(), "ocrTarget" to (step.target.ocrFrameId != null))
        delay(timing.actionDelayMillis)

        val result = screen.perform(step.action, step.target, base.version)
        diagnostics.event(if (result == TapResult.SENT) "action.sent" else "action.not_sent", "result" to result)
        when (result) {
            TapResult.SENT -> Unit
            TapResult.SCREEN_CHANGED -> return screen.observation.value ?: leftTarget()
            TapResult.FAILED -> {
                fail(FailureReason.ACTION_REJECTED, duringAssistance = true, code = "ACTION_REJECTED")
                return null
            }
        }

        diagnostics.phase(DiagnosticPhase.ACTION_CONFIRM, limitMillis = timing.progressTimeoutMillis)
        val progressed = withTimeoutOrNull(timing.progressTimeoutMillis) {
            // 코레일톡 시트 전환에서 기존 창의 노드가 잠시 0개가 된다. 한 번 누른 뒤
            // 재조작 없이 제한 시간 안에 새 대상 창의 기대 상태를 기다린다.
            screen.observation.first { it != null && it.version != base.version && step.expected.isMetBy(it) }
        }
        if (progressed != null) {
            diagnostics.event("action.observed", "result" to "EXPECTED_MET", "observationVersion" to progressed.version)
            return progressed
        }
        if (screen.observation.value == null) {
            diagnostics.event("action.uncertain", "reasonCode" to "TARGET_GONE")
            return leftTarget()
        }
        if (step.acceptUnchangedScroll && step.action is ScreenAction.Scroll) {
            diagnostics.event("action.observed", "result" to "UNCHANGED_SCROLL_ACCEPTED")
            return screen.observation.value
        }
        step.onNoProgress?.let {
            diagnostics.event("action.uncertain", "reasonCode" to "NO_PROGRESS_RECONFIRM")
            requestConditions(it)
            return null
        }
        diagnostics.event("action.uncertain", "reasonCode" to "NO_PROGRESS")
        fail(FailureReason.NO_PROGRESS, duringAssistance = true, code = "NO_PROGRESS")
        return null
    }

    /**
     * 앱 규칙의 실행 단계를 다시 검사한다. 대상이 정확히 하나여야 하고,
     * 기대 조건이 이미 충족돼 있으면 누른 효과를 확인할 수 없으므로 거부한다.
     */
    private fun validTarget(target: TargetRef, expected: ExpectedChange, base: ScreenObservation): ObservedNode? {
        val found = base.findUnique(target)
        val node = found.takeUnless { expected.isMetBy(base) }
        if (node == null) fail(FailureReason.INVALID_PROPOSAL, duringAssistance = true,
            code = if (found == null) "TARGET_NOT_UNIQUE" else "EXPECTED_ALREADY_MET")
        return node
    }

    private fun leftTarget(): ScreenObservation? {
        fail(FailureReason.TARGET_LEFT, duringAssistance = true, code = "TARGET_GONE_AFTER_ACTION")
        return null
    }

    private suspend fun awaitTarget(mode: HelpMode, failure: FailureReason): ScreenObservation? {
        screen.observation.value?.let { return it }
        move(HelpSessionState.WaitingForTarget(mode))
        diagnostics.phase(DiagnosticPhase.WAIT_TARGET, limitMillis = timing.targetWaitMillis, reasonCode = failure.name)
        diagnostics.event("wait.enter", "kind" to "TARGET", "reasonCode" to failure)
        val found = withTimeoutOrNull(timing.targetWaitMillis) {
            screen.observation.first { it != null }
        }
        if (found == null) fail(failure, duringAssistance = true, code = "TARGET_WAIT_TIMEOUT")
        else diagnostics.event("wait.resume", "kind" to "TARGET", "observationVersion" to found.version)
        return found
    }

    private fun launchWork(block: suspend () -> Unit) {
        cancelWork()
        // 즉시 완료한 음성이 여기서 다음 해석을 시작해도 새 작업 참조를 덮지 않는다.
        val next = scope.launch(start = CoroutineStart.LAZY) { block() }
        work = next
        next.start()
    }

    private fun cancelWork() {
        work?.cancel()
        work = null
        recognition = null
        voiceOrigin = null
    }

    private fun clearRequest() {
        userRequest = ""
        goalConfirmed = false
        interpretation = null
        confirmedConditions = null
    }

    private fun requestConditions(question: ConditionQuestion) {
        cancelWork()
        confirmedConditions = null
        diagnostics.event("request.reconfirm", "field" to question.field)
        diagnostics.phase(DiagnosticPhase.REQUEST, stepId = null)
        move(HelpSessionState.Question(question))
    }

    /** 상태 변경 지점에서 바로 기록한다. 같은 값의 재설정(예: Thinking 반복)도 남긴다. */
    private fun move(next: HelpSessionState, code: String? = null) {
        val previous = _state.value
        _state.value = next
        diagnostics.event("state", "state" to next.diagnosticName(), "mode" to (next as? HelpSessionState.Assisting)?.mode,
            "repeated" to (previous == next))
        when (next) {
            is HelpSessionState.Completed -> diagnostics.end("COMPLETED", code)
            HelpSessionState.Stopped -> diagnostics.end("STOPPED", code)
            is HelpSessionState.Failed -> diagnostics.end("FAILED", code ?: next.reason.name,
                "failureReason" to next.reason, "duringAssistance" to next.duringAssistance)
            HelpSessionState.Idle -> if (previous !is HelpSessionState.Finished) diagnostics.end("CLOSED", code)
            else -> Unit
        }
    }

    /** 새 상태·입력 시작·종료로 이동하면 collectLatest가 이전 실제 재생을 취소한다. */
    private fun spokenText(state: HelpSessionState): String? = when (state) {
        is HelpSessionState.Input -> if (state.editing) "고칠 조건을 말씀하시거나 입력해 주세요." else "어디로 가실지 말씀하시거나 입력해 주세요."
        is HelpSessionState.ConfirmGoal -> state.summary.summary
        is HelpSessionState.Question -> state.question.question + state.question.note.orEmpty()
        is HelpSessionState.ConfirmPlan -> "조건을 확인해 주세요." + state.plan.rows.joinToString(" · ") { it.label + " " + it.value }
        HelpSessionState.ChooseMode -> "안내받기와 자동 수행 중 골라 주세요."
        is HelpSessionState.Guiding -> state.step.title + " " + state.step.body
        is HelpSessionState.Automating -> state.step.description
        is HelpSessionState.WaitingForUser -> state.title + " " + state.body
        is HelpSessionState.Completed -> state.message
        is HelpSessionState.Failed -> "더 진행하지 못했어요. " + state.detail.orEmpty()
        else -> null
    }

    /** [code]는 진단용 고정 코드다. 사용자 안내 [detail]은 기록하지 않는다. */
    private fun fail(reason: FailureReason, detail: String? = null, duringAssistance: Boolean, code: String? = null, exhausted: String? = null) {
        cancelWork()
        if (exhausted != null) diagnostics.event("retry.exhausted", "reasonCode" to code, "limit" to exhausted)
        move(HelpSessionState.Failed(reason, detail, duringAssistance), code)
    }

    private fun readResult(read: ScreenObservation): String = when {
        read.ocr != null -> if (read.ocr.nodes.isEmpty()) "OCR_EMPTY" else "OCR_OK"
        read.ocrFailure != null -> "OCR_${read.ocrFailure}"
        else -> "OCR_MISSING"
    }

    private fun Any.diagnosticName(): String = this::class.simpleName ?: "Unknown"

    private fun RuleDecision.diagnosticCode(): String? = when (this) {
        is RuleDecision.Unsupported -> code
        is RuleDecision.Unrecognized -> code
        is RuleDecision.Reconfirm -> "RECONFIRM_${question.field}"
        else -> null
    }

    private fun EngineError.toFailureReason(): FailureReason = when (this) {
        EngineError.NOT_AVAILABLE -> FailureReason.ENGINE_NOT_AVAILABLE
        EngineError.TIMEOUT -> FailureReason.ENGINE_TIMEOUT
        EngineError.FAILED -> FailureReason.ENGINE_FAILED
    }
}
