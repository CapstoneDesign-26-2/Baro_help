package com.barohelp.app.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** 진단에서만 쓰는 처리 단계. [com.barohelp.app.session.HelpSessionState]의 의미를 바꾸지 않는다. */
enum class DiagnosticPhase {
    IDLE, REQUEST, WAIT_TARGET, EVALUATE, READ, CAPTURE, ENGINE, RETRY_WAIT,
    GUIDE, VISUAL_CHECK, ACTION_DELAY, ACTION_CONFIRM, WAIT_USER, STABILIZE, RECOVERY, FINISHED,
}

/** 세션이 끝난 뒤 UI 확인·Idle 전환과 무관하게 남기는 마지막 종료 정보. */
data class DiagnosticEnd(
    val sessionId: String,
    val outcome: String,
    val reasonCode: String?,
    val phase: DiagnosticPhase,
    val stepId: String?,
    val retryIndex: Int?,
    val retryLimit: Int?,
)

/**
 * debug HUD와 로그 파일이 함께 쓰는 현재 진행 값. HUD·writer는 따로 세거나 시간을 재지 않는다.
 * 시각은 [SessionDiagnostics.now]와 같은 단조 시계다. 화면/음성/요청 원문은 담지 않는다.
 */
data class DiagnosticSnapshot(
    val sessionId: String? = null,
    val active: Boolean = false,
    val requestRevision: Int = 0,
    val phase: DiagnosticPhase = DiagnosticPhase.IDLE,
    val phaseStartedAt: Long = 0,
    val phaseLimitMillis: Long? = null,
    val stepId: String? = null,
    val attemptId: String? = null,
    /** 0은 최초 읽기, 1..[retryLimit]은 추가 재시도다. */
    val retryIndex: Int? = null,
    val retryLimit: Int? = null,
    val reasonCode: String? = null,
    val observationVersion: Long? = null,
    val frameId: Long? = null,
    val captureRequested: Int = 0,
    val captureSucceeded: Int = 0,
    val engineStarted: Int = 0,
    val engineFinished: Int = 0,
    val lastEnd: DiagnosticEnd? = null,
)

/**
 * 기록할 한 줄. [fields]의 문자열은 고정 코드 형식만 남고 나머지는 [REDACTED]로 바뀐다.
 * 예외는 스위치를 켠 debug의 `raw.` 이벤트뿐이다([SessionDiagnostics.rawText]).
 */
class DiagnosticEvent(
    val seq: Long,
    val wallMillis: Long,
    val elapsedMillis: Long,
    val processRunId: String,
    val sessionId: String?,
    val name: String,
    val fields: Map<String, Any?>,
) {
    val terminal: Boolean get() = name == SESSION_END
    companion object {
        const val SESSION_START = "session.start"
        const val SESSION_END = "session.end"
        const val REDACTED = "REDACTED"
    }
}

/** debug는 파일 writer, release는 연결하지 않는다. 호출은 짧게 끝나야 하며 Main을 막지 않는다. */
fun interface DiagnosticSink {
    fun record(event: DiagnosticEvent)
}

/**
 * 세션·게이트웨이가 같은 순서 번호와 세션 맥락으로 진단 이벤트를 남기고 HUD 스냅샷을 갱신한다.
 * 상태 전이의 소유자는 여전히 세션이며 이 객체는 기록·표시용 값만 가진다.
 */
class SessionDiagnostics(
    private val sink: DiagnosticSink? = null,
    private val monotonicMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val wallMillis: () -> Long = System::currentTimeMillis,
    val processRunId: String = UUID.randomUUID().toString().take(8),
    /** debug에서 adb로 켠 동안만 참이다. release는 sink가 없어 켜져도 기록하지 않는다. */
    private val rawTextEnabled: () -> Boolean = { false },
) {
    private val startedAt = monotonicMillis()
    private val lock = Any()
    private var seq = 0L
    private var sessionCount = 0
    private var attemptCount = 0
    private var lastEventAt = startedAt
    private val _snapshot = MutableStateFlow(DiagnosticSnapshot(phaseStartedAt = startedAt))
    val snapshot: StateFlow<DiagnosticSnapshot> = _snapshot.asStateFlow()

    fun now(): Long = monotonicMillis()

    fun event(name: String, vararg fields: Pair<String, Any?>) {
        val current = _snapshot.value
        val context = listOf("stepId" to current.stepId, "attemptId" to current.attemptId,
            "requestRevision" to current.requestRevision.takeIf { current.sessionId != null })
        record(name, current.sessionId, context + fields)
    }

    /**
     * 요청·답변·모델 원문과 해석값, 요청 단계 화면 문구만 남기는 경로(2026-11-10 사용자 결정).
     * 스위치가 꺼져 있으면 아무것도 기록하지 않는다. 화면·OCR 원문은 이 경로로도 넘기지 않는다.
     * 이벤트 이름은 `raw.`으로 시작하며 [event]의 원문 차단 규칙은 바뀌지 않는다.
     */
    fun rawText(name: String, vararg fields: Pair<String, Any?>) {
        if (sink == null || !rawTextEnabled()) return
        val current = _snapshot.value
        val context = listOf("stepId" to current.stepId, "requestRevision" to current.requestRevision.takeIf { current.sessionId != null })
        record("raw.$name", current.sessionId, context + fields, raw = true)
    }

    fun startSession(): String = synchronized(lock) {
        val id = "$processRunId-${++sessionCount}"
        val previous = _snapshot.value
        _snapshot.value = DiagnosticSnapshot(sessionId = id, active = true, phase = DiagnosticPhase.REQUEST,
            phaseStartedAt = now(), lastEnd = previous.lastEnd)
        attemptCount = 0
        record(DiagnosticEvent.SESSION_START, id, emptyList())
        id
    }

    fun requestConfirmed(mode: Enum<*>) {
        update { it.copy(requestRevision = it.requestRevision + 1) }
        event("request.confirmed", "mode" to mode)
    }

    /** 단계가 바뀌면 경과 시간을 새로 잰다. 같은 단계의 재설정도 이벤트로 남는다. */
    fun phase(
        phase: DiagnosticPhase,
        stepId: String? = _snapshot.value.stepId,
        limitMillis: Long? = null,
        observationVersion: Long? = _snapshot.value.observationVersion,
        reasonCode: String? = _snapshot.value.reasonCode,
    ) {
        update {
            it.copy(phase = phase, phaseStartedAt = now(), phaseLimitMillis = limitMillis, stepId = stepId,
                observationVersion = observationVersion, reasonCode = reasonCode)
        }
        event("phase", "phase" to phase, "limitMs" to limitMillis, "observationVersion" to observationVersion)
    }

    /** 읽기 시도 하나를 시작한다. retryIndex 0은 최초 시도다. */
    fun readStarted(stepId: String, retryIndex: Int, retryLimit: Int, budgetMillis: Long?, observationVersion: Long): String {
        val id = synchronized(lock) { "a-${++attemptCount}" }
        update {
            it.copy(phase = DiagnosticPhase.READ, phaseStartedAt = now(), phaseLimitMillis = budgetMillis, stepId = stepId,
                attemptId = id, retryIndex = retryIndex, retryLimit = retryLimit, observationVersion = observationVersion)
        }
        event("read.attempt.started", "retryIndex" to retryIndex, "retryLimit" to retryLimit,
            "budgetMs" to budgetMillis, "observationVersion" to observationVersion)
        return id
    }

    fun readFinished(result: String, startedAt: Long, frameId: Long?, lineCount: Int?) {
        update { it.copy(reasonCode = result.takeUnless { r -> r == "OCR_OK" }, frameId = frameId ?: it.frameId) }
        event("read.attempt.finished", "result" to result, "durationMs" to now() - startedAt,
            "frameId" to frameId, "lineCount" to lineCount)
    }

    fun retryScheduled(retryIndex: Int, retryLimit: Int, delayMillis: Long, reasonCode: String, remainingMillis: Long) {
        update {
            it.copy(phase = DiagnosticPhase.RETRY_WAIT, phaseStartedAt = now(), phaseLimitMillis = delayMillis,
                retryIndex = retryIndex, retryLimit = retryLimit, reasonCode = reasonCode)
        }
        event("retry.scheduled", "retryIndex" to retryIndex, "retryLimit" to retryLimit, "delayMs" to delayMillis,
            "reasonCode" to reasonCode, "remainingMs" to remainingMillis)
    }

    /** 전환·미분류 화면 안정화 대기. 경과 시간은 같은 복구 episode의 시작부터 잰다. */
    fun stabilizing(stepId: String, reasonCode: String, episodeStartedAt: Long, budgetMillis: Long) {
        update {
            it.copy(phase = DiagnosticPhase.STABILIZE, phaseStartedAt = episodeStartedAt, phaseLimitMillis = budgetMillis,
                stepId = stepId, reasonCode = reasonCode, retryIndex = null, retryLimit = null)
        }
        event("stabilize.wait", "reasonCode" to reasonCode, "elapsedMs" to now() - episodeStartedAt, "budgetMs" to budgetMillis)
    }

    /** 규칙이 미분류가 아닌 결정을 내려 읽기 복구가 끝나면 이전 재시도·원인 표시를 지운다. */
    fun recovered() {
        val current = _snapshot.value
        if (current.retryIndex == null && current.reasonCode == null) return
        update { it.copy(retryIndex = null, retryLimit = null, reasonCode = null) }
    }

    fun readStage(stage: DiagnosticPhase) {
        if (stage != DiagnosticPhase.CAPTURE && stage != DiagnosticPhase.ENGINE && stage != DiagnosticPhase.READ) return
        update { it.copy(phase = stage, phaseStartedAt = now()) }
    }

    fun captureRequested(purpose: String, observationVersion: Long) {
        update { it.copy(captureRequested = it.captureRequested + 1) }
        event("capture.requested", "purpose" to purpose, "observationVersion" to observationVersion)
    }

    fun captureFinished(result: String, startedAt: Long, errorCode: Int? = null, width: Int? = null, height: Int? = null) {
        if (result == "OK") update { it.copy(captureSucceeded = it.captureSucceeded + 1) }
        else update { it.copy(reasonCode = result) }
        event(if (result == "OK") "capture.succeeded" else "capture.failed", "result" to result,
            "errorCode" to errorCode, "durationMs" to now() - startedAt, "width" to width, "height" to height)
    }

    fun engineStarted(frameId: Long) {
        update { it.copy(engineStarted = it.engineStarted + 1, frameId = frameId) }
        event("ocr.started", "frameId" to frameId)
    }

    fun engineFinished(frameId: Long, result: String, startedAt: Long, lineCount: Int?) {
        update { it.copy(engineFinished = it.engineFinished + 1) }
        event("ocr.finished", "frameId" to frameId, "result" to result, "durationMs" to now() - startedAt, "lineCount" to lineCount)
    }

    /** 성공·실패·중단 모두 마지막 단계와 원인을 보존한다. 결과 확인·Idle 전환으로 지우지 않는다. */
    fun end(outcome: String, reasonCode: String?, vararg fields: Pair<String, Any?>) {
        val current = _snapshot.value
        val id = current.sessionId ?: return
        if (!current.active) return
        val end = DiagnosticEnd(id, outcome, reasonCode?.let(::code), current.phase, current.stepId, current.retryIndex, current.retryLimit)
        event(DiagnosticEvent.SESSION_END, "outcome" to outcome, "reasonCode" to reasonCode, "lastPhase" to current.phase,
            "retryIndex" to current.retryIndex, "retryLimit" to current.retryLimit,
            "observationVersion" to current.observationVersion, "frameId" to current.frameId,
            "captureRequested" to current.captureRequested, "captureSucceeded" to current.captureSucceeded,
            "engineStarted" to current.engineStarted, "engineFinished" to current.engineFinished, *fields)
        update {
            it.copy(active = false, phase = DiagnosticPhase.FINISHED, phaseStartedAt = now(), phaseLimitMillis = null, lastEnd = end)
        }
    }

    /** 도움 중 오래 이벤트가 없을 때만 남겨 대기 중임을 파일로도 알 수 있게 한다. */
    fun heartbeatIfDue(intervalMillis: Long = HEARTBEAT_MILLIS) {
        val current = _snapshot.value
        if (!current.active || now() - synchronized(lock) { lastEventAt } < intervalMillis) return
        event("heartbeat", "phase" to current.phase, "phaseElapsedMs" to now() - current.phaseStartedAt,
            "retryIndex" to current.retryIndex, "retryLimit" to current.retryLimit)
    }

    private fun update(change: (DiagnosticSnapshot) -> DiagnosticSnapshot) = synchronized(lock) {
        _snapshot.value = change(_snapshot.value)
    }

    private fun record(name: String, sessionId: String?, fields: List<Pair<String, Any?>>, raw: Boolean = false) {
        val event = synchronized(lock) {
            lastEventAt = now()
            DiagnosticEvent(++seq, wallMillis(), lastEventAt - startedAt, processRunId, sessionId, code(name),
                fields.filter { (key, value) -> value != null && KEY.matches(key) }
                    .associate { (key, value) -> key to if (raw) rawValue(value) else sanitize(value) })
        }
        sink?.record(event)
    }

    companion object {
        const val HEARTBEAT_MILLIS = 10_000L
        /** 원문 한 값의 최대 길이. 모델 출력 상한(256토큰)보다 넉넉하다. */
        private const val MAX_RAW_CHARS = 4_000
        private val KEY = Regex("[a-zA-Z][a-zA-Z0-9]{0,31}")
        private val CODE = Regex("[A-Za-z0-9_.:\\-]{1,64}")

        /** 고정 코드 형식이 아닌 문자열(화면·요청 원문 등)은 기록하지 않는다. */
        fun code(value: String): String = if (CODE.matches(value)) value else DiagnosticEvent.REDACTED

        private fun sanitize(value: Any?): Any? = when (value) {
            null, is Boolean, is Int, is Long -> value
            is Enum<*> -> value.name
            is String -> code(value)
            else -> DiagnosticEvent.REDACTED
        }

        private fun rawValue(value: Any?): Any? = when (value) {
            null, is Boolean, is Int, is Long -> value
            is Enum<*> -> value.name
            is Collection<*> -> value.joinToString(" | ").take(MAX_RAW_CHARS)
            else -> value.toString().take(MAX_RAW_CHARS)
        }
    }
}
