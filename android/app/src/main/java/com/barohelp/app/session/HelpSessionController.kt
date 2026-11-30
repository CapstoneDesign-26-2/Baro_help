package com.barohelp.app.session

import com.barohelp.app.accessibility.ObservedNode
import com.barohelp.app.accessibility.ScreenGateway
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.accessibility.TapResult
import com.barohelp.app.accessibility.TargetRef
import com.barohelp.app.accessibility.ScreenAction
import com.barohelp.app.accessibility.ScreenGap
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
import com.barohelp.app.engine.TripTask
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 시간·횟수 정책. 화면 전환, OCR 읽기, 대상 이탈, 보낸 조작 확인의 예산을 서로 나눈다.
 * 값은 [리팩토링 계획] 8.2의 구현 초깃값 제안이며 실측 후 조정한다.
 */
data class SessionTiming(
    val assistantTimeoutMillis: Long = 8_000,
    /**
     * 실제 녹음 시작부터의 최대 시간. 준비/추론 시간은 포함하지 않는다.
     * 엔진이 녹음 상한(Whisper 30초)에서 스스로 Processing으로 넘어갈 수 있도록 상한보다 여유를 둔다.
     */
    val speechTimeoutMillis: Long = 35_000,
    /** 대상 화면이 보이지 않을 때 안내하며 기다리는 시간. 지나면 복구 대기로 바꾸며 실패로 끝내지 않는다. */
    val targetWaitMillis: Long = 60_000,
    val actionDelayMillis: Long = 900,
    /** 보낸 조작의 결과를 새 관찰로 확인하는 시간. 지나면 결과 미확인 복구 대기로 바꾸며 다시 보내지 않는다. */
    val progressTimeoutMillis: Long = 15_000,
    /** 실제로 안내·실행·사용자 대기를 시작한 단계 수 상한. 재시도와 화면 변화 재판정은 세지 않는다. */
    val maxSteps: Int = 100,
    val speechOutputTimeoutMillis: Long = 30_000,
    /** OCR 읽기 복구: 최초 1회 뒤 추가 재시도 수. 한 호출의 시간은 OcrTiming이 제한한다. */
    val screenReadRetryCount: Int = 5,
    /** OCR 추가 재시도 사이 간격. 그 전에 화면이 바뀌면 바로 다시 읽는다. */
    val screenReadRetryDelayMillis: Long = 2_000,
    /** 같은 화면의 OCR 읽기 복구 한 번(episode)의 최대 시간. 호출 도중 자르지 않고 다음 시도 전에 검사한다. */
    val readEpisodeMillis: Long = 90_000,
    /** 전환·로딩·미분류 화면과 계속 바뀌는 화면을 다시 볼 간격과 최대 대기. */
    val transitionPollMillis: Long = 500,
    val transitionWaitMillis: Long = 15_000,
    /** 판정 중 화면이 연속으로 바뀐 횟수 상한. 시간 상한과 함께 무한 재판정을 막는다. */
    val maxStaleEvaluations: Int = 50,
    /** 직접 로그인 등 한 번의 사용자 처리 대기. 앱 이탈·복귀로 예산을 새로 주지 않는다. */
    val userActionWaitMillis: Long = 120_000,
    /** 이전 네이티브 계산·TTS 정리·마이크 준비 대기 상한. */
    val speechPreparationTimeoutMillis: Long = 30_000,
    /** 수동/자동 녹음 종료 후 추론 상한. */
    val speechProcessingTimeoutMillis: Long = 30_000,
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
    private var confirmedRequest: TripInterpretation? = null
    var targetPackage: String? = null
        private set
    /** 복구 대기에서 사용자가 다시 확인을 누를 때마다 증가한다. 놓치지 않도록 SharedFlow 대신 값으로 둔다. */
    private val resumeTicket = MutableStateFlow(0)
    private val recoveryBackTicket = MutableStateFlow(0)
    /** 전달했지만 결과를 확인하지 못한 조작. 같은 조작을 다시 보내지 않기 위해 세션 동안 보관한다. */
    private var uncertainAction: PendingAction? = null
    private var recoveryBackSentVersion: Long? = null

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
        if (current.question.field == TASK_FIELD) {
            chooseTask(option)
            return
        }
        interpretText(option, current)
    }

    /**
     * 작업 질문·결제 여부 질문의 선택 버튼. 사용자가 직접 고른 값이라 AI를 부르지 않고, 방금 고른 작업을 다시 묻지 않는다.
     * 결제 여부를 고를 때는 앞서 말한 표 정보를 유지한다. 말이나 글로 답하면 기존처럼 `answeringField="task"`로 해석한다.
     */
    private fun chooseTask(option: String) {
        val task = TASK_CHOICES[option] ?: return
        cancelWork()
        confirmedRequest = null
        diagnostics.event("request.taskChosen", "task" to task)
        val ticket = interpretation?.takeIf { it.task == TripTask.CANCEL_TICKET }?.conditions ?: TripConditions()
        val chosen = TripInterpretation(ticket, task = task)
        interpretation = chosen
        goalConfirmed = true
        routeTask(chosen)
    }

    val passengers: PassengerCounts? get() = interpretation?.conditions?.passengers

    /** 현재 해석한 작업. 패널이 모드 설명을 작업에 맞게 고를 때만 읽는다. */
    val task: TripTask? get() = interpretation?.task

    fun submitPassengers(adult: Int, senior: Int) {
        val current = _state.value as? HelpSessionState.Question ?: return
        if (current.question.field != "passengers") return
        val selected = PassengerCounts(adult = adult, senior = senior)
        if (!TripConditionPolicy.validPassengers(selected)) return
        val previous = interpretation ?: return
        cancelWork()
        confirmedRequest = null
        interpretation = previous.copy(conditions = previous.conditions.copy(passengers = selected))
        collectConditions()
    }

    /**
     * 미해결 질문의 출구. 사용자가 직접 고른 철회라 AI 없이 미해결 항목을 뺀 사본을 만든다(2026-11-22 팀장 결정).
     * 승객 직접 입력처럼 이전 해석 객체는 수정하지 않는다.
     */
    fun dropUnresolved() {
        val current = _state.value as? HelpSessionState.Question ?: return
        if (current.question.field != "unresolved") return
        val previous = interpretation ?: return
        cancelWork()
        confirmedRequest = null
        diagnostics.event("request.unresolvedDropped", "count" to previous.unresolved.size)
        interpretation = previous.copy(unresolved = emptyList())
        collectConditions()
    }

    fun startVoice() {
        val origin = _state.value
        if (origin !is HelpSessionState.Input && origin !is HelpSessionState.Question) return
        move(HelpSessionState.Listening("", isPreparing = true))
        diagnostics.event("speech.started")
        val started = speech.start()
        launchWork {
            voiceOrigin = origin
            recognition = started
            // listen의 준비 예산에 이전 TTS 정리도 포함한다.
            listen(started, origin)
        }
    }

    fun finishVoice() {
        val listening = _state.value as? HelpSessionState.Listening ?: return
        val current = recognition ?: return
        if (listening.isPreparing || listening.isFinishing) return
        _state.value = listening.copy(isFinishing = true)
        current.finishSpeaking()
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
            confirmedRequest = null
            // 예매가 아닌 작업에는 고칠 조건이 없다. 잘못 알아들은 요청으로 보고 처음부터 다시 받는다.
            if (interpretation?.task != TripTask.BOOK) {
                interpretation = null
                move(HelpSessionState.Input(isRetry = true))
            } else move(HelpSessionState.Input(isRetry = true, editing = true))
        }
    }

    /** 수정할 때 원래 해석을 보존하고 새 조건은 다시 확인한다. */
    fun confirmPlan(confirmed: Boolean) {
        val current = _state.value as? HelpSessionState.ConfirmPlan ?: return
        confirmedRequest = null
        if (!confirmed) {
            move(HelpSessionState.Input(isRetry = false, editing = true))
            return
        }
        val currentInterpretation = interpretation ?: return
        val question = TripConditionPolicy.question(currentInterpretation, nowMillis())
        if (question != null) {
            move(HelpSessionState.Question(question))
            return
        }
        confirmedRequest = currentInterpretation.copy(conditions = current.plan.conditions)
        move(HelpSessionState.ChooseMode)
    }

    fun chooseMode(mode: HelpMode, requestedPackage: String? = targetPackage) {
        if (_state.value !is HelpSessionState.ChooseMode) return
        val confirmed = confirmedRequest ?: return
        val question = if (confirmed.task == TripTask.BOOK) TripConditionPolicy.question(confirmed, nowMillis()) else null
        if (question != null) {
            confirmedRequest = null
            diagnostics.event("request.reconfirm", "field" to question.field)
            move(HelpSessionState.Question(question))
            return
        }
        if (!screen.connected.value) {
            fail(FailureReason.ACCESSIBILITY_OFF, duringAssistance = false, code = "ACCESSIBILITY_OFF")
            return
        }
        targetPackage = requestedPackage
        diagnostics.requestConfirmed(mode)
        move(HelpSessionState.WaitingForTarget(mode))
        rules.reset()
        launchWork { assist(mode, confirmed) }
    }

    /** 복구 대기에서 다시 확인·계속하기. 조작을 보내지 않고 현재 화면부터 다시 판단한다. */
    fun resumeRecovery() {
        if (_state.value !is HelpSessionState.Recovering) return
        diagnostics.event("recovery.request")
        resumeTicket.update { it + 1 }
    }

    fun goBackForRecovery() {
        val current = _state.value as? HelpSessionState.Recovering ?: return
        if (!recoveryCanGoBack(current.reason)) return
        recoveryBackTicket.update { it + 1 }
    }

    fun stop() {
        val current = _state.value
        if (current is HelpSessionState.Idle || current is HelpSessionState.Finished) return
        cancelWork()
        clearRequest()
        move(if (current is HelpSessionState.Assisting) HelpSessionState.Stopped else HelpSessionState.Idle, "USER_STOP")
    }

    /** 앱 종료 뒤 같은 프로세스로 다시 열려도 이전 세션을 표시하지 않는다. */
    fun exit() {
        cancelWork()
        clearRequest()
        rules.reset()
        if (_state.value !is HelpSessionState.Idle) move(HelpSessionState.Idle, "USER_EXIT")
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
        var watchdog: Job? = null
        var phase = ""
        fun enter(next: String, budget: Long) {
            if (phase == next) return
            phase = next
            watchdog?.cancel()
            diagnostics.event("speech.phase", "phase" to next, "limitMs" to budget)
            watchdog = scope.launch {
                delay(budget)
                // 이전 요청의 타이머가 새 요청을 취소하지 않는다.
                if (recognition === started) {
                    diagnostics.event("speech.finished", "result" to "TIMEOUT", "phase" to next)
                    fail(FailureReason.ENGINE_TIMEOUT, duringAssistance = false, code = "SPEECH_${next}_TIMEOUT")
                }
            }
        }
        enter("PREPARING", timing.speechPreparationTimeoutMillis)
        val last = try {
            playback?.cancelAndJoin()
            started.events.firstOrNull { event ->
                currentCoroutineContext().ensureActive()
                val listening = _state.value as? HelpSessionState.Listening
                when (event) {
                    SpeechEvent.Preparing -> Unit // 대기 이벤트로 준비 예산을 재설정하지 않는다.
                    SpeechEvent.Ready -> if (phase == "PREPARING") {
                        enter("RECORDING", timing.speechTimeoutMillis)
                        if (listening != null) _state.value = listening.copy(isPreparing = false)
                    }
                    SpeechEvent.Processing -> {
                        enter("PROCESSING", timing.speechProcessingTimeoutMillis)
                        if (listening != null) _state.value = listening.copy(isPreparing = false, isFinishing = true)
                    }
                    is SpeechEvent.Partial -> if (phase != "PROCESSING") {
                        // 이전 계약의 부분 결과도 녹음이 시작됐다는 근거로 인정한다.
                        if (phase == "PREPARING") enter("RECORDING", timing.speechTimeoutMillis)
                        if (listening != null && !listening.isFinishing) {
                            _state.value = listening.copy(partialText = event.text, isPreparing = false)
                        }
                    }
                    is SpeechEvent.Final, is SpeechEvent.Failed -> Unit
                }
                event is SpeechEvent.Final || event is SpeechEvent.Failed
            }
        } finally { watchdog?.cancel() }
        currentCoroutineContext().ensureActive()
        diagnostics.event("speech.finished", "result" to when (last) {
            is SpeechEvent.Final -> if (last.text.isBlank()) "FINAL_EMPTY" else "FINAL"
            is SpeechEvent.Failed -> "FAILED_${last.error}"
            else -> "EMPTY"
        })
        when (last) {
            is SpeechEvent.Final -> if (last.text.isBlank()) move(origin) else interpretText(last.text, origin)
            is SpeechEvent.Failed -> fail(last.error.toFailureReason(), duringAssistance = false, code = "SPEECH_${last.error}")
            else -> fail(FailureReason.ENGINE_FAILED, duringAssistance = false, code = "SPEECH_EMPTY")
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
        confirmedRequest = null
        move(HelpSessionState.Understanding)
        diagnostics.event("interpret.started", "answeringField" to request.answeringField, "followUp" to (request.currentInterpretation != null))
        diagnostics.rawText("interpret.input", "text" to request.userText, "answeringField" to request.answeringField)
        launchWork {
            val startedAt = diagnostics.now()
            val result = withTimeoutOrNull(timing.assistantTimeoutMillis) { interpreter.interpret(request) }
                ?: EngineResult.Failure(EngineError.TIMEOUT)
            currentCoroutineContext().ensureActive()
            val parsed = (result as? EngineResult.Success)?.value
            diagnostics.event("interpret.finished", "result" to if (result is EngineResult.Failure) "FAILURE_${result.error}" else "SUCCESS",
                "durationMs" to diagnostics.now() - startedAt,
                "unresolvedCount" to parsed?.unresolved?.size,
                "travelDateSet" to parsed?.let { it.conditions.travelDate != null },
                "departureAfterSet" to parsed?.let { it.conditions.departureAfter != null })
            parsed?.let { diagnostics.rawText("interpret.result", *it.rawFields()) }
            when (result) {
                is EngineResult.Failure -> fail(result.error.toFailureReason(), duringAssistance = false, code = "INTERPRET_${result.error}")
                is EngineResult.Success -> {
                    val value = result.value
                    if (value.task != interpretation?.task) {
                        goalConfirmed = false
                        // 작업 질문에 답한 말은 요청 자체가 아니므로 첫 확인에는 처음 요청을 그대로 보인다.
                        if (request.answeringField != TASK_FIELD) userRequest = request.userText
                    }
                    interpretation = value
                    routeTask(value)
                }
            }
        }
    }

    /** 해석한 작업으로 다음 단계를 정한다. AI 해석과 선택 버튼이 같은 분기를 쓴다. */
    private fun routeTask(value: TripInterpretation) {
        val goal = when (value.task) {
            null -> {
                requestConditions(TASK_QUESTION)
                return
            }
            TripTask.CANCEL_TICKET -> {
                requestConditions(paymentQuestion(value.conditions))
                return
            }
            TripTask.UNSUPPORTED -> {
                fail(FailureReason.UNSUPPORTED_REQUEST, "지원하는 도움은 기차표 예매, 내 티켓 확인, 결제 전 예약 취소예요.",
                    duringAssistance = false, code = "TASK_UNSUPPORTED")
                return
            }
            // 결제한 표의 반환 갈래. 화면 규칙(KorailFlowRules의 RETURN_TICKET)을 구현하기 전까지는 여기서 바로 끝낸다.
            TripTask.RETURN_TICKET -> {
                fail(FailureReason.UNSUPPORTED_REQUEST, "결제한 표 반환은 아직 지원하지 않아요.",
                    duringAssistance = false, code = "RETURN_TICKET_UNSUPPORTED")
                return
            }
            TripTask.BOOK -> TripConditionPolicy.summary(value.conditions)
            TripTask.CHECK_TICKETS -> GoalSummary("이용할 수 있는 승차권을 확인할까요?")
            TripTask.CANCEL_RESERVATION -> TripConditionPolicy.ticketLabel(value.conditions)
                ?.let { GoalSummary("$it 예약을 취소할까요?", listOf(it)) } ?: GoalSummary("결제 전 예약 취소를 도와드릴까요?")
        }
        if (goalConfirmed) collectConditions()
        else move(HelpSessionState.ConfirmGoal(userRequest, goal))
    }

    /** 결제 여부를 말하지 않은 취소. 표를 특정했으면 질문에 넣어 무엇을 알아들었는지 함께 보인다. */
    private fun paymentQuestion(ticket: TripConditions) = ConditionQuestion(
        TASK_FIELD,
        (TripConditionPolicy.ticketLabel(ticket)?.let { "$it 표를" } ?: "취소하실 표를") + " 이미 결제하셨나요?",
        PAYMENT_OPTIONS.keys.map { QuestionOption(it) },
    )

    private fun collectConditions() {
        val current = interpretation ?: return
        if (current.task != TripTask.BOOK) {
            confirmedRequest = current
            move(HelpSessionState.ChooseMode)
            return
        }
        val question = TripConditionPolicy.question(current, nowMillis())
        move(if (question != null) HelpSessionState.Question(question)
        else HelpSessionState.ConfirmPlan(TripConditionPolicy.plan(current.conditions)))
    }

    /** 정상 화면의 진행은 앱 규칙으로만 결정하며 AI를 호출하지 않는다. */
    private suspend fun assist(mode: HelpMode, confirmed: TripInterpretation) {
        val task = confirmed.task ?: return
        val booking = task == TripTask.BOOK
        /** 확인한 예매 조건. 말하지 않은 날짜·시간은 사용자가 대상 앱에서 고른 뒤에만 채운다. */
        var conditions = confirmed.conditions
        var observation = awaitTarget(mode, FailureReason.TARGET_NOT_AVAILABLE, pinned = targetPackage) ?: return
        // 처음 확인한 대상 앱에 고정한다. 허용된 다른 앱이 보이면 진행 화면이 아니라 이탈로 본다.
        val pinned = observation.packageName
        var steps = 0
        var episode: RecoveryEpisode? = null
        var staleSince: Long? = null
        var staleCount = 0
        /** 안내했지만 아직 기대 화면을 보지 못한 단계. 사용자의 조작이 관찰되면 그때 규칙의 진행을 확정한다. */
        var pendingGuided: HelpStep? = null
        var userWaitStartedAt: Long? = null
        /** 대기 시간을 재는 직접 처리. 같은 처리는 앱 이탈·복귀에도 남은 시간만 쓰고, 다른 처리(달력 → 로그인)는 새로 잰다. */
        var userWaitTitle: String? = null
        val readLimit = timing.screenReadRetryCount.coerceAtLeast(0)

        /** 일시 실패를 같은 종류·같은 화면 단위(episode)로 묶어 횟수와 시간을 따로 제한한다. 다 쓰면 복구 대기로 간다. */
        suspend fun retry(ocr: Boolean, kind: String, code: String, base: ScreenObservation): ScreenObservation? {
            val key = (if (ocr) "READ:" else "TRANSITION:") + kind
            val current = episode?.takeIf { it.key == key } ?: RecoveryEpisode(key, monotonicMillis()).also {
                episode = it
                diagnostics.event("recovery.episode", "kind" to if (ocr) "READ" else "TRANSITION", "reasonCode" to code)
            }
            val budget = if (ocr) timing.readEpisodeMillis else timing.transitionWaitMillis
            val elapsed = monotonicMillis() - current.startedAt
            val countOut = ocr && current.attempts >= readLimit
            if (countOut || elapsed >= budget) {
                diagnostics.event("retry.exhausted", "reasonCode" to code, "limit" to if (countOut) "COUNT" else "TIME",
                    "attempts" to current.attempts, "elapsedMs" to elapsed)
                episode = null
                pendingGuided = null
                return recover(mode, if (ocr) RecoveryReason.READ_FAILED else if (code == "SCREEN_UNKNOWN")
                    RecoveryReason.SCREEN_UNKNOWN else RecoveryReason.SCREEN_UNSTABLE, code, pinned)
            }
            current.attempts++
            val wait = minOf(budget - elapsed, (if (ocr) timing.screenReadRetryDelayMillis else timing.transitionPollMillis).coerceAtLeast(1))
            if (ocr) diagnostics.retryScheduled(current.attempts, readLimit, wait, code, budget - elapsed)
            else diagnostics.stabilizing("$kind.stabilize", code, current.startedAt, budget)
            // 다음 시도 전에 화면이 바뀌면 바로 다시 읽는다. 조작은 하지 않는다.
            withTimeoutOrNull(wait) { screen.observation.first { it?.version != base.version } }
            currentCoroutineContext().ensureActive()
            screen.refresh()
            return screen.observation.value?.takeIf { it.packageName == pinned } ?: base
        }

        while (true) {
            // 고를 날짜·시간이 남아 있으면 조회 시각은 아직 없다. 지난 날짜는 질문으로 다시 받는다.
            val invalid = if (booking) TripConditionPolicy.question(TripInterpretation(conditions), nowMillis()) else null
            if (booking && (invalid != null || (!TripConditionPolicy.picksScheduleOnScreen(conditions) &&
                    TripConditionPolicy.queryTime(conditions, nowMillis()) == null))) {
                if (invalid != null) requestConditions(invalid)
                else fail(FailureReason.UNSUPPORTED_REQUEST, "출발 날짜가 지났어요. 조건을 다시 확인해 주세요.", true, "DATE_PASSED")
                return
            }
            pendingGuided?.let { guided ->
                if (guided.expected.isMetBy(observation)) {
                    guided.onExecuted?.invoke()
                    pendingGuided = null
                    diagnostics.event("rule.committed", "by" to "GUIDED", "observationVersion" to observation.version)
                }
            }
            move(HelpSessionState.Thinking(mode))
            val kind = if (booking) rules.screenKind(observation) else task.name.lowercase()
            diagnostics.phase(DiagnosticPhase.EVALUATE, "$kind.evaluate", observationVersion = observation.version)
            val ocr = booking && rules.needsOcr(observation)
            val reading = if (ocr) {
                // 한 OCR 호출은 게이트웨이의 캡처·인식 상한만 받는다. 이전 전환 대기의 남은 시간으로 자르지 않는다.
                val readStartedAt = diagnostics.now()
                diagnostics.readStarted("$kind.read", episode?.takeIf { it.key == "READ:$kind" }?.attempts ?: 0, readLimit,
                    null, observation.version)
                screen.readOcr(observation).also {
                    diagnostics.readFinished(readResult(it), readStartedAt, it.ocr?.frameId, it.ocr?.nodes?.size)
                }
            } else observation
            currentCoroutineContext().ensureActive()
            val decision = if (booking) rules.nextStep(conditions, reading) else rules.nextStep(task, conditions, reading)
            currentCoroutineContext().ensureActive()
            diagnostics.event("rule.evaluated", "decision" to decision.diagnosticName(), "reasonCode" to decision.diagnosticCode(),
                "screenKind" to kind, "observationVersion" to observation.version)
            val latest = screen.observation.value
            if (latest == null || latest.packageName != pinned) {
                diagnostics.event("rule.discarded", "reasonCode" to if (latest == null) "TARGET_GONE" else "OTHER_TARGET")
                observation = awaitTarget(mode, FailureReason.TARGET_LEFT, pinned) ?: return
                continue
            }
            if (latest.version != observation.version) {
                // 판정 중 바뀐 화면은 다시 본다. 계속 바뀌면 단계 수가 아니라 별도 시간·횟수 상한으로 막는다.
                val since = staleSince ?: monotonicMillis().also { staleSince = it }
                staleCount++
                diagnostics.event("rule.discarded", "reasonCode" to "STALE_VERSION", "latestVersion" to latest.version, "staleCount" to staleCount)
                if (staleCount >= timing.maxStaleEvaluations || monotonicMillis() - since >= timing.transitionWaitMillis) {
                    staleSince = null; staleCount = 0
                    observation = recover(mode, RecoveryReason.SCREEN_UNSTABLE, "SCREEN_KEEPS_CHANGING", pinned) ?: return
                } else observation = latest
                continue
            }
            staleSince = null; staleCount = 0
            // 실행 단계가 아닌 판단은 화면이 그대로일 때만 확정한다. 버린 판단은 규칙의 진행에 남지 않는다.
            if (decision !is RuleDecision.Next) {
                rules.commit()
                diagnostics.event("rule.committed", "by" to "ACCEPTED", "decision" to decision.diagnosticName())
            }
            fun progressed() {
                if (episode != null) diagnostics.event("recovery.episode.end", "reasonCode" to "PROGRESS")
                episode = null
            }
            // 표시는 정상 판단이 나오면 지운다. 복구 예산(episode)은 실제 진척이 있을 때만 끝낸다.
            if (decision !is RuleDecision.Unrecognized) diagnostics.recovered()
            if (decision !is RuleDecision.Unrecognized && decision !is RuleDecision.Next) progressed()
            when (decision) {
                is RuleDecision.Recover -> {
                    pendingGuided = null
                    observation = recover(mode, decision.reason, decision.code, pinned,
                        backExpected = decision.backExpected, backTarget = decision.backTarget) ?: return
                }
                is RuleDecision.Unrecognized -> observation = retry(ocr, kind, decision.code, observation) ?: return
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
                is RuleDecision.ScheduleChosen -> {
                    // 채울 필드가 없는데 반복되면 단계 수 없이 같은 화면을 다시 판단하게 되므로 받지 않는다.
                    val chosen = if (!booking || !TripConditionPolicy.picksScheduleOnScreen(conditions)) null
                        else TripConditionPolicy.withChosenSchedule(conditions, decision.travelDate, decision.departureAfter, nowMillis())
                    diagnostics.event("schedule.chosen", "accepted" to (chosen != null),
                        "dateFilled" to (conditions.travelDate == null), "timeFilled" to (conditions.departureAfter == null))
                    if (chosen == null) {
                        fail(FailureReason.UNSUPPORTED_REQUEST, "고르신 날짜와 시간을 확인하지 못했어요. 다시 시작해 주세요.", true, "SCHEDULE_INVALID")
                        return
                    }
                    // 승객 직접 입력과 같이 이전 해석 객체를 고치지 않고 고른 필드만 바꾼 사본을 보관한다.
                    interpretation = interpretation?.let { it.copy(conditions = it.conditions.copy(
                        travelDate = it.conditions.travelDate ?: chosen.travelDate,
                        departureAfter = it.conditions.departureAfter ?: chosen.departureAfter)) }
                    conditions = chosen
                    confirmedRequest = confirmed.copy(conditions = chosen)
                }
                is RuleDecision.UserAction -> {
                    if (steps++ >= timing.maxSteps) { fail(FailureReason.STEP_LIMIT, duringAssistance = true, code = "STEP_LIMIT"); return }
                    move(HelpSessionState.WaitingForUser(mode, decision.title, decision.body, decision.avoidBounds, decision.highlight))
                    diagnostics.phase(DiagnosticPhase.WAIT_USER, "$kind.user_action")
                    diagnostics.event("wait.enter", "kind" to "USER_ACTION")
                    if (userWaitTitle != decision.title) { userWaitTitle = decision.title; userWaitStartedAt = null }
                    val started = userWaitStartedAt ?: monotonicMillis().also { userWaitStartedAt = it }
                    val remaining = timing.userActionWaitMillis - (monotonicMillis() - started)
                    val resumed = if (remaining <= 0) null else withTimeoutOrNull(remaining) {
                        screen.observation.first { it == null || it.packageName != pinned || decision.expected.isMetBy(it) }
                        true
                    }
                    if (resumed == null) {
                        diagnostics.event("wait.timeout", "kind" to "USER_ACTION")
                        pendingGuided = null
                        observation = recover(mode, RecoveryReason.USER_WAIT_TIMEOUT, "USER_ACTION_TIMEOUT", pinned) ?: return
                        userWaitStartedAt = null
                    } else {
                        observation = screen.observation.value?.takeIf { it.packageName == pinned }
                            ?: awaitTarget(mode, FailureReason.TARGET_LEFT, pinned) ?: return
                        if (decision.expected.isMetBy(observation)) userWaitStartedAt = null
                        diagnostics.event("wait.resume", "kind" to "USER_ACTION", "observationVersion" to observation.version)
                    }
                }
                is RuleDecision.Next -> {
                    // 단계 상한은 실제로 안내·실행해 화면이 이어진 단계만 센다. 다시 읽기는 복구 예산이 따로 막는다.
                    if (steps >= timing.maxSteps) { fail(FailureReason.STEP_LIMIT, duringAssistance = true, code = "STEP_LIMIT"); return }
                    val outcome = when (mode) {
                        HelpMode.GUIDE -> guide(decision.step, reading, kind, pinned)
                        HelpMode.AUTOMATE -> act(decision.step, reading, kind, pinned)
                    }
                    if (mode == HelpMode.GUIDE && outcome is StepOutcome.Continue) pendingGuided = decision.step
                    observation = when (outcome) {
                        is StepOutcome.Continue -> { steps++; progressed(); outcome.observation }
                        is StepOutcome.ReadFailed -> retry(true, kind, outcome.code, outcome.observation) ?: return
                        StepOutcome.Stop -> return
                    }
                }
            }
        }
    }

    /** 대상을 강조하고 사용자가 눌러 화면이 바뀔 때까지 기다린다. */
    private suspend fun guide(step: HelpStep, base: ScreenObservation, kind: String, pinned: String): StepOutcome {
        validTarget(step.target, step.expected, base) ?: return StepOutcome.Stop
        val watchVisual = step.target.ocrFrameId != null || step.action is ScreenAction.Scroll

        /** 픽셀 재확인 실패: 화면이 바뀐 경우와 같은 화면에서 캡처만 실패한 경우를 나눈다. 이전 좌표 강조는 즉시 멈춘다. */
        suspend fun visualFailed(): StepOutcome {
            val current = screen.observation.value
            if (current == null || current.packageName != pinned) return continueWith(awaitTarget(HelpMode.GUIDE, FailureReason.TARGET_LEFT, pinned))
            if (current.version != base.version) return StepOutcome.Continue(current)
            return StepOutcome.ReadFailed("VISUAL_CHECK_FAILED", current)
        }

        if (watchVisual) {
            diagnostics.phase(DiagnosticPhase.VISUAL_CHECK, "$kind.visual_check")
            if (!screen.refreshVisual(base)) return visualFailed()
            val current = screen.observation.value ?: return continueWith(awaitTarget(HelpMode.GUIDE, FailureReason.TARGET_LEFT, pinned))
            if (current.version != base.version) {
                diagnostics.event("guide.discarded", "reasonCode" to "VISUAL_CHANGED", "latestVersion" to current.version)
                return StepOutcome.Continue(current)
            }
        }
        move(HelpSessionState.Guiding(step, base.findUnique(step.target)!!.bounds))
        diagnostics.phase(DiagnosticPhase.GUIDE, "$kind.guide")
        diagnostics.event("guide.shown", "action" to step.action.diagnosticName(), "ocrTarget" to (step.target.ocrFrameId != null))
        while (true) {
            val changed = withTimeoutOrNull(1_000) { screen.observation.first { it?.version != base.version } }
            if (changed == null && screen.observation.value != null) {
                if (watchVisual) {
                    if (!screen.refreshVisual(base)) return visualFailed()
                    screen.observation.value?.takeIf { it.version != base.version }?.let { moved ->
                        // 사용자가 목록을 움직였다. 멈춘 뒤의 화면으로 다시 읽는다(F12).
                        diagnostics.event("guide.observed", "result" to "VISUAL_CHANGED", "observationVersion" to moved.version)
                        screen.awaitStill(moved)
                        return StepOutcome.Continue(screen.observation.value?.takeIf { it.packageName == pinned } ?: moved)
                    }
                }
                continue
            }
            // 사용자가 기대와 다른 곳을 눌렀어도 이전 안내를 유지하지 않고 조건부터 다시 대조한다.
            diagnostics.event("guide.observed", "result" to if (changed != null) "CHANGED" else "TARGET_GONE",
                "observationVersion" to changed?.version)
            return continueWith(changed ?: awaitTarget(HelpMode.GUIDE, FailureReason.TARGET_LEFT, pinned))
        }
    }

    /**
     * 한 번만 누르고 기대한 변화를 확인한다. 결과를 확인하지 못하면 같은 조작을 다시 보내지 않고 복구 대기로 간다.
     * OS가 조작을 받지 않았으면(FAILED) 보낸 것이 없으므로 다시 읽어 판단한다.
     */
    private suspend fun act(step: HelpStep, base: ScreenObservation, kind: String, pinned: String): StepOutcome {
        val node = validTarget(step.target, step.expected, base) ?: return StepOutcome.Stop
        uncertainAction?.let { pending ->
            if (pending.matches(step)) {
                diagnostics.event("action.blocked", "reasonCode" to "RESEND_BLOCKED")
                return continueWith(recover(HelpMode.AUTOMATE, RecoveryReason.ACTION_UNCERTAIN, "RESEND_BLOCKED", pinned,
                    resumeWhen = { it.version != base.version && step.expected.isMetBy(it) }))
            }
        }
        move(HelpSessionState.Automating(step, node.bounds))
        diagnostics.phase(DiagnosticPhase.ACTION_DELAY, "$kind.act", limitMillis = timing.actionDelayMillis)
        diagnostics.event("action.proposed", "action" to step.action.diagnosticName(), "ocrTarget" to (step.target.ocrFrameId != null))
        delay(timing.actionDelayMillis)

        val result = screen.perform(step.action, step.target, base.version)
        diagnostics.event(if (result == TapResult.SENT) "action.sent" else "action.not_sent", "result" to result)
        if (result == TapResult.SENT) {
            // 전달한 조작은 결과와 무관하게 규칙의 진행으로 확정한다(예: 예매를 실행했다는 사실).
            step.onExecuted?.invoke()
            diagnostics.event("rule.committed", "by" to "SENT")
        }
        when (result) {
            TapResult.SENT -> Unit
            TapResult.SCREEN_CHANGED -> return continueWith(screen.observation.value?.takeIf { it.packageName == pinned }
                ?: awaitTarget(HelpMode.AUTOMATE, FailureReason.TARGET_LEFT, pinned))
            TapResult.FAILED -> return StepOutcome.ReadFailed("ACTION_NOT_SENT", screen.observation.value?.takeIf { it.packageName == pinned } ?: base)
        }

        diagnostics.phase(DiagnosticPhase.ACTION_CONFIRM, limitMillis = timing.progressTimeoutMillis)
        val progressed = withTimeoutOrNull(timing.progressTimeoutMillis) {
            // 코레일톡 시트 전환에서 기존 창의 노드가 잠시 0개가 된다. 한 번 누른 뒤
            // 재조작 없이 제한 시간 안에 새 대상 창의 기대 상태를 기다린다.
            screen.observation.first { it != null && it.version != base.version && step.expected.isMetBy(it) }
        }
        if (progressed != null) {
            uncertainAction = null
            diagnostics.event("action.observed", "result" to "EXPECTED_MET", "observationVersion" to progressed.version)
            return StepOutcome.Continue(progressed)
        }
        val current = screen.observation.value?.takeIf { it.packageName == pinned }
        if (current != null && step.acceptUnchangedScroll && step.action is ScreenAction.Scroll) {
            diagnostics.event("action.observed", "result" to "UNCHANGED_SCROLL_ACCEPTED")
            return StepOutcome.Continue(current)
        }
        if (current != null) step.onNoProgress?.let {
            diagnostics.event("action.uncertain", "reasonCode" to "NO_PROGRESS_RECONFIRM")
            requestConditions(it)
            return StepOutcome.Stop
        }
        // 전달은 됐지만 결과를 모른다. 늦게 나타난 기대 화면은 받아들이되 같은 조작은 보내지 않는다.
        uncertainAction = PendingAction(step)
        diagnostics.event("action.uncertain", "reasonCode" to if (current == null) "TARGET_GONE" else "NO_PROGRESS")
        val resumed = recover(HelpMode.AUTOMATE, RecoveryReason.ACTION_UNCERTAIN, if (current == null) "TARGET_GONE_AFTER_ACTION" else "NO_PROGRESS",
            pinned, resumeWhen = { it.version != base.version && step.expected.isMetBy(it) })
        if (resumed != null && resumed.version != base.version && step.expected.isMetBy(resumed)) uncertainAction = null
        return continueWith(resumed)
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

    /**
     * 고정한 대상 화면이 다시 보일 때까지 기다린다. 자사 패널·전환 공백은 이탈로 보지 않는다.
     * [SessionTiming.targetWaitMillis]가 지나면 복구 대기로 바꾸며 실패로 끝내지 않는다.
     * 자동 수행 중 다른 앱에 다녀왔으면 돌아와도 사용자가 계속을 확인해야 조작을 이어간다.
     */
    private suspend fun awaitTarget(mode: HelpMode, reason: FailureReason, pinned: String?): ScreenObservation? {
        fun isTarget(o: ScreenObservation?) = o != null && (pinned == null || o.packageName == pinned)
        screen.observation.value?.takeIf(::isTarget)?.let { return it }
        move(HelpSessionState.WaitingForTarget(mode))
        diagnostics.phase(DiagnosticPhase.WAIT_TARGET, limitMillis = timing.targetWaitMillis, reasonCode = reason.name)
        diagnostics.event("wait.enter", "kind" to "TARGET", "reasonCode" to reason, "gap" to screen.gap.value)
        var elsewhere = false
        val found = withTimeoutOrNull(timing.targetWaitMillis) {
            combine(screen.observation, screen.gap) { o, g -> o to g }.first { (o, g) ->
                if (g == ScreenGap.OTHER_APP || (o != null && !isTarget(o))) elsewhere = true
                isTarget(o)
            }.first
        }
        val needsConfirm = elsewhere && mode == HelpMode.AUTOMATE && pinned != null
        if (found == null) {
            diagnostics.event("wait.timeout", "kind" to "TARGET", "elsewhere" to elsewhere)
            val back = recover(mode, RecoveryReason.TARGET_AWAY, "TARGET_WAIT_TIMEOUT", pinned,
                resumeWhen = { isTarget(it) }) ?: return null
            return if (needsConfirm) recover(mode, RecoveryReason.CONFIRM_RETURN, "RETURNED_FROM_OTHER_APP", pinned) else back
        }
        diagnostics.event("wait.resume", "kind" to "TARGET", "observationVersion" to found.version, "elsewhere" to elsewhere)
        return if (needsConfirm) recover(mode, RecoveryReason.CONFIRM_RETURN, "RETURNED_FROM_OTHER_APP", pinned) else found
    }

    /**
     * 복구 대기. 사용자의 다시 확인([resumeRecovery]) 또는 [resumeWhen]을 만족하는 새 관찰로 이어간다.
     * 기본은 조작하지 않으며 사용자가 뒤로 가기를 누른 1회만 검증해 실행한다. 그만하기는 [stop]이 취소한다.
     */
    private suspend fun recover(
        mode: HelpMode,
        reason: RecoveryReason,
        code: String,
        pinned: String?,
        resumeWhen: ((ScreenObservation) -> Boolean)? = null,
        backExpected: ExpectedChange? = null,
        backTarget: ((ScreenObservation) -> TargetRef?)? = null,
    ): ScreenObservation? {
        move(HelpSessionState.Recovering(mode, reason))
        diagnostics.phase(DiagnosticPhase.RECOVERY, reasonCode = code)
        diagnostics.event("recovery.enter", "reason" to reason, "reasonCode" to code)
        while (true) {
            val ticket = resumeTicket.value
            val backTicket = recoveryBackTicket.value
            val user = resumeTicket.filter { it != ticket }.map { RESUMED_BY_USER }
            val back = recoveryBackTicket.filter { it != backTicket }.map { BACK_BY_USER }
            val auto = if (resumeWhen == null) emptyFlow() else screen.observation.filter { o ->
                o != null && (pinned == null || o.packageName == pinned) && resumeWhen(o)
            }
            val resumed = merge(user, back, auto).first()
            if (resumed === BACK_BY_USER) {
                if (!recoveryCanGoBack(reason) || uncertainAction != null || pinned == null) continue
                screen.refresh()
                val visible = screen.observation.value ?: if (screen.gap.value == ScreenGap.OWN_UI) {
                    // 앱 패널의 같은 버튼은 패널을 닫은 뒤 대상 창이 돌아오는 것을 먼저 기다린다.
                    withTimeoutOrNull(timing.progressTimeoutMillis) { screen.observation.first { it != null } }
                } else null
                val base = visible?.takeIf { it.packageName == pinned } ?: continue
                if (base.version == recoveryBackSentVersion) continue
                val target = backTarget?.invoke(base)?.takeIf { base.findUnique(it) != null }
                val result = if (target != null) screen.perform(ScreenAction.Click, target, base.version) else screen.goBack(base.version)
                diagnostics.event("recovery.back", "result" to result, "kind" to if (target == null) "SYSTEM" else "CLOSE", "observationVersion" to base.version)
                if (result != TapResult.SENT) continue
                recoveryBackSentVersion = base.version
                val next = withTimeoutOrNull(timing.progressTimeoutMillis) {
                    // 전환 중의 빈 읽기는 복귀 완료가 아니다. 다음 실제 관찰까지 복구 목적·닫기 대상을 유지한다.
                    screen.observation.first { it != null && it.version != base.version }
                }
                if (next == null) return recover(mode, RecoveryReason.ACTION_UNCERTAIN, "RECOVERY_BACK_NO_PROGRESS", pinned)
                if (next.packageName == pinned && backExpected?.isMetBy(next) == false) continue
            }
            diagnostics.event("recovery.resume", "by" to if (resumed === BACK_BY_USER) "BACK" else if (resumed === RESUMED_BY_USER) "USER" else "AUTO", "reason" to reason)
            if (resumed is ScreenObservation) return resumed
            screen.refresh()
            val current = screen.observation.value?.takeIf { pinned == null || it.packageName == pinned }
            return current ?: awaitTarget(mode, FailureReason.TARGET_LEFT, pinned)
        }
    }

    private fun continueWith(observation: ScreenObservation?): StepOutcome =
        observation?.let { StepOutcome.Continue(it) } ?: StepOutcome.Stop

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
        uncertainAction = null
        recoveryBackSentVersion = null
        userRequest = ""
        goalConfirmed = false
        interpretation = null
        confirmedRequest = null
    }

    private fun requestConditions(question: ConditionQuestion) {
        cancelWork()
        confirmedRequest = null
        diagnostics.event("request.reconfirm", "field" to question.field)
        diagnostics.phase(DiagnosticPhase.REQUEST, stepId = null)
        move(HelpSessionState.Question(question))
    }

    /** 상태 변경 지점에서 바로 기록한다. 같은 값의 재설정(예: Thinking 반복)도 남긴다. */
    private fun move(next: HelpSessionState, code: String? = null) {
        val previous = _state.value
        _state.value = next
        diagnostics.event("state", "state" to next.diagnosticName(), "mode" to (next as? HelpSessionState.Assisting)?.mode,
            "field" to (next as? HelpSessionState.Question)?.question?.field, "repeated" to (previous == next))
        requestStageText(next)?.let { diagnostics.rawText("display", "state" to next.diagnosticName(), "text" to it) }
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
        is HelpSessionState.Input -> if (state.editing) "고칠 조건을 말씀하시거나 입력해 주세요." else "무엇을 도와드릴까요? 말씀하시거나 입력해 주세요."
        is HelpSessionState.ConfirmGoal -> state.summary.summary
        is HelpSessionState.Question -> state.question.question + state.question.note.orEmpty()
        is HelpSessionState.ConfirmPlan -> "조건을 확인해 주세요." + state.plan.rows.joinToString(" · ") { it.label + " " + it.value }
        HelpSessionState.ChooseMode -> "안내받기와 자동 수행 중 골라 주세요."
        is HelpSessionState.Guiding -> state.step.title + " " + state.step.body
        is HelpSessionState.Automating -> state.step.description
        is HelpSessionState.WaitingForUser -> state.title + " " + state.body
        is HelpSessionState.Recovering -> recoveryTitle(state.reason) + " " + recoveryBody(state)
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

    /** 원문 기록용: 요청 단계 패널에 보인 문구. 화면 관찰에서 만든 안내·실패 문구는 넣지 않는다. */
    private fun requestStageText(state: HelpSessionState): String? = when (state) {
        is HelpSessionState.ConfirmGoal -> state.summary.summary
        is HelpSessionState.Question -> listOfNotNull(
            state.question.question,
            state.question.note,
            state.question.options.joinToString(" / ") { it.label }.ifEmpty { null },
        ).joinToString(" | ")
        is HelpSessionState.ConfirmPlan -> state.plan.rows.joinToString(" | ") { "${it.label}=${it.value}" }
        else -> null
    }

    /** 원문 기록용: 엔진이 돌려준 조건 전체. 미언급(null)도 구분되도록 키를 모두 남긴다. */
    private fun TripInterpretation.rawFields(): Array<Pair<String, Any?>> = with(conditions) {
        arrayOf(
            "departureStation" to (departureStation ?: "null"), "arrivalStation" to (arrivalStation ?: "null"),
            "travelDate" to (travelDate ?: "null"), "departureAfter" to (departureAfter ?: "null"),
            "passengers" to (passengers ?: "null"), "trainType" to (trainType ?: "null"),
            "trainNumber" to (trainNumber ?: "null"), "cabinClass" to (cabinClass ?: "null"),
            "seatPosition" to (seatPosition ?: "null"), "seatDirection" to (seatDirection ?: "null"),
            "unresolved" to unresolved, "task" to task,
        )
    }

    private fun RuleDecision.diagnosticCode(): String? = when (this) {
        is RuleDecision.Unsupported -> code
        is RuleDecision.Unrecognized -> code
        is RuleDecision.Recover -> code
        is RuleDecision.Reconfirm -> "RECONFIRM_${question.field}"
        else -> null
    }

    private class RecoveryEpisode(val key: String, val startedAt: Long) { var attempts = 0 }

    /** 결과를 확인하지 못한 조작의 식별. 같은 대상·같은 종류의 조작이면 다시 보내지 않는다. */
    private class PendingAction(step: HelpStep) {
        private val target = step.target
        private val action = step.action::class
        fun matches(step: HelpStep) = step.target == target && step.action::class == action
    }

    private sealed interface StepOutcome {
        data class Continue(val observation: ScreenObservation) : StepOutcome
        /** 보낸 조작 없이 다시 읽어야 한다. 같은 화면의 OCR 읽기 복구 예산을 쓴다. */
        data class ReadFailed(val code: String, val observation: ScreenObservation) : StepOutcome
        data object Stop : StepOutcome
    }

    private companion object {
        const val TASK_FIELD = "task"
        /** 작업 질문의 선택지. '표 취소'를 고르면 결제 여부를 이어서 묻는다. */
        val TASK_OPTIONS = linkedMapOf(
            "기차표 예매" to TripTask.BOOK,
            "내 티켓 확인" to TripTask.CHECK_TICKETS,
            "표 취소" to TripTask.CANCEL_TICKET,
        )
        /** 결제 여부 질문의 선택지. 사용자가 결제 여부를 알 때 답하며, 결제한 표는 반환 갈래로 간다. */
        val PAYMENT_OPTIONS = linkedMapOf(
            "결제했어요" to TripTask.RETURN_TICKET,
            "아직 안 했어요" to TripTask.CANCEL_RESERVATION,
        )
        val TASK_CHOICES = TASK_OPTIONS + PAYMENT_OPTIONS
        val TASK_QUESTION = ConditionQuestion(
            TASK_FIELD, "기차표 예매, 내 티켓 확인, 표 취소 중 어떤 도움이 필요하세요?",
            TASK_OPTIONS.keys.map { QuestionOption(it) },
        )
    }

    private object ResumedByUser
    private val RESUMED_BY_USER: Any = ResumedByUser
    private object BackByUser
    private val BACK_BY_USER: Any = BackByUser

    private fun EngineError.toFailureReason(): FailureReason = when (this) {
        EngineError.NOT_AVAILABLE -> FailureReason.ENGINE_NOT_AVAILABLE
        EngineError.TIMEOUT -> FailureReason.ENGINE_TIMEOUT
        EngineError.FAILED -> FailureReason.ENGINE_FAILED
    }
}
