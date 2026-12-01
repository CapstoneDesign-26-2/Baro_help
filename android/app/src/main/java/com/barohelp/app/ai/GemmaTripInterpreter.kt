package com.barohelp.app.ai

import android.util.Log
import android.os.SystemClock
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.TripInterpretation
import com.barohelp.app.engine.TripInterpretationEngine
import com.barohelp.app.engine.TripInterpretationRequest
import com.google.ai.edge.litertlm.ActivationDataType
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.NoRepeatNgramConfig
import com.google.ai.edge.litertlm.RepetitionPenaltyConfig
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Gemma 4 E2B(LiteRT-LM)로 요청 문장을 예약 조건으로 해석한다.
 * 생성 즉시 백그라운드에서 모델을 로딩하고(GPU 우선, 실패 시 CPU), 첫 요청은 로딩 완료를 기다린다.
 * 요청마다 새 대화를 열고 닫으며, 요청은 한 번에 하나씩 처리한다.
 * 설계 선택과 근거는 docs/projects/baro-help/reference/ai-engine-tradeoffs.md를 따른다.
 */
class GemmaTripInterpreter(
    private val modelPath: String,
    private val cacheDir: String?,
    /** 강제하면 형식은 안정되지만 S25+에서 요청당 7~13초가 걸려 앱 해석 제한 8초를 넘는다(트레이드오프 문서 E). */
    private val useResponseFormat: Boolean = false,
    private val maxOutputTokens: Int = 256,
    /** 평가에서 프롬프트를 바꿔 비교할 때만 지정한다. */
    private val systemInstruction: String = TripJson.systemInstruction,
    /** 시도할 백엔드 순서("gpu", "cpu"). 평가에서 백엔드를 고정해 비교할 때만 바꾼다. */
    private val backends: List<String> = listOf("gpu", "cpu"),
    /** 입력과 출력을 합한 엔진 토큰 한도. */
    private val maxTokens: Int = MAX_TOKENS,
    /** true면 반복 억제를 명시적으로 끈다(repetition 1.0·presence/frequency 0·n-gram 0). null을 넘길 때 엔진 기본값이 적용되는지 비교하는 용도다. */
    private val neutralPenalty: Boolean = false,
    /**
     * true면 로딩 직후 짧은 생성을 한 번 돌려 첫 요청이 GPU 첫 실행 비용을 내지 않게 한다. 로딩 완료 시점은 그만큼 늦어진다.
     * S25+에서 예열은 약 1.2초, 로딩 뒤 첫 요청은 1.6~2.1초에서 1.1~1.2초로 줄었다(트레이드오프 문서).
     */
    private val warmUp: Boolean = true,
    /**
     * GPU 백엔드의 활성값 형식. null이면 라이브러리 기본값(GPU FP16)을 쓴다. CPU로 넘어가면 적용하지 않는다.
     * FP16에서는 입력이 2048토큰을 넘으면 앞의 값을 옮겨 적는 출력이 깨지고, FLOAT32는 깨지지 않지만 입력 처리가 약 절반 속도다(트레이드오프 문서).
     */
    private val activation: ActivationDataType? = DEFAULT_ACTIVATION,
    /**
     * true면 요청을 처리한 뒤 다음 요청용 대화를 미리 만들어 시스템 프롬프트를 처리해 둔다(`prefillPrefaceOnInit`).
     * 사용자가 말하는 동안 프롬프트 처리를 끝내 두려는 실험용이다. 기본은 끔.
     */
    private val prefillPreface: Boolean = false,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : TripInterpretationEngine, AutoCloseable {

    /** 로딩 결과. 모델 파일이 없거나 두 백엔드 모두 실패하면 null. */
    private val engine: Deferred<Engine?> = scope.async { load() }
    private val mutex = Mutex()

    @Volatile
    var backendName: String? = null
        private set

    /** 실측 테스트용 마지막 모델 원문. 로그로 내보내지 않는다(사용자 발화가 포함될 수 있음). */
    @Volatile
    var lastRawOutput: String? = null
        private set

    /** 로딩(예열 포함)이 끝날 때까지 기다린다. 모델을 쓸 수 있으면 true. 평가에서 로딩과 첫 요청 시간을 나눠 잴 때 쓴다. */
    internal suspend fun awaitReady(): Boolean = engine.await() != null

    /** [prefillPreface]일 때 다음 요청용 대화. 요청 처리(뮤텍스 안)와 로딩 직후 예열에서만 바꾼다. */
    @Volatile
    private var prepared: Deferred<Conversation>? = null

    /** 미리 만드는 다음 대화가 준비될 때까지 기다린다. 평가에서 사용자가 말하는 시간을 흉내 낼 때 쓴다. */
    internal suspend fun awaitPrepared() {
        runCatching { prepared?.await() }
    }

    override suspend fun interpret(request: TripInterpretationRequest): EngineResult<TripInterpretation> {
        val loaded = engine.await() ?: return EngineResult.Failure(EngineError.NOT_AVAILABLE)
        TripJson.fixedTimeAnswer(request)?.let { answer ->
            return EngineResult.Success(answer)
        }
        return mutex.withLock {
            val output = try {
                generate(loaded, TripJson.userMessage(request))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "생성 실패: ${e.javaClass.simpleName}")
                return@withLock EngineResult.Failure(EngineError.FAILED)
            }
            lastRawOutput = output
            TripJson.parse(output)?.let { parsed ->
                val previous = request.currentInterpretation
                val merged = previous?.let { mergeFollowUp(it, parsed) } ?: parsed
                val stationed = checkStations(request.userText, previous?.conditions, merged, request.answeringField)
                val dated = checkTravelDate(request.userText, request.referenceDateTime, previous?.conditions?.travelDate, stationed)
                val cared = checkDontCare(request.userText, previous?.conditions, dated, request.answeringField)
                val chosen = checkChoices(request.userText, previous?.conditions, cared)
                val counted = checkPassengers(request.userText, previous?.conditions?.passengers, chosen)
                val timed = checkDepartureTime(request.userText, previous?.conditions?.departureAfter, counted)
                EngineResult.Success(keepMentionedTime(request.userText, timed))
            } ?: run {
                Log.w(TAG, "JSON 파싱 실패(출력 ${output.length}자)")
                EngineResult.Failure(EngineError.FAILED)
            }
        }
    }

    private suspend fun load(): Engine? {
        if (!File(modelPath).isFile) {
            Log.w(TAG, "모델 파일 없음")
            return null
        }
        val startedAt = SystemClock.elapsedRealtime()
        for (name in backends) {
            val backend = when (name) {
                "gpu" -> Backend.GPU()
                "cpu" -> Backend.CPU()
                else -> continue
            }
            val gpuActivation = activation.takeIf { name == "gpu" }
            val config = if (gpuActivation == null) {
                EngineConfig(modelPath, backend, null, null, maxTokens, null, cacheDir)
            } else {
                EngineConfig(modelPath, backend, null, null, maxTokens, null, cacheDir, gpuActivation)
            }
            val candidate = Engine(config)
            try {
                candidate.initialize()
                backendName = name
                Log.i(TAG, "모델 로딩 완료: $name, ${SystemClock.elapsedRealtime() - startedAt}ms")
                if (warmUp) warm(candidate)
                return candidate
            } catch (e: Exception) {
                Log.w(TAG, "$name 백엔드 초기화 실패: ${e.javaClass.simpleName}")
                runCatching { candidate.close() }
            }
        }
        return null
    }

    /** 합성 문장으로 몇 토큰만 생성한다. 실패해도 로딩은 성공으로 두고, 원문([lastRawOutput])은 바꾸지 않는다. */
    private suspend fun warm(engine: Engine) {
        val startedAt = SystemClock.elapsedRealtime()
        try {
            generate(engine, TripJson.userMessage(TripInterpretationRequest("서울에서 부산", WARM_UP_REFERENCE)), WARM_UP_TOKENS)
            Log.i(TAG, "예열 완료: ${SystemClock.elapsedRealtime() - startedAt}ms")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "예열 실패: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun generate(engine: Engine, userMessage: String, maxOutput: Int = maxOutputTokens): String {
        val startedAt = SystemClock.elapsedRealtime()
        val ready = prepared?.also { prepared = null }
        val conversation = ready?.let { runCatching { it.await() }.getOrNull() } ?: newConversation(engine)
        if (ready != null) Log.i(TAG, "미리 만든 대화 사용: 대기 ${SystemClock.elapsedRealtime() - startedAt}ms")
        return try {
            suspendCancellableCoroutine { continuation ->
                val output = StringBuilder()
                val chunks = AtomicInteger()
                continuation.invokeOnCancellation {
                    Log.i(TAG, "생성 취소: ${SystemClock.elapsedRealtime() - startedAt}ms, 조각 ${chunks.get()}개")
                    runCatching { conversation.cancelProcess() }
                }
                conversation.sendMessageAsync(
                    userMessage,
                    object : MessageCallback {
                        override fun onMessage(message: Message) {
                            if (chunks.getAndIncrement() == 0) {
                                Log.i(TAG, "첫 출력: ${SystemClock.elapsedRealtime() - startedAt}ms")
                            }
                            output.append(message.toString())
                        }

                        override fun onDone() {
                            Log.i(TAG, "생성 완료: ${SystemClock.elapsedRealtime() - startedAt}ms, 조각 ${chunks.get()}개, ${output.length}자")
                            if (continuation.isActive) continuation.resume(output.toString())
                        }

                        override fun onError(throwable: Throwable) {
                            if (continuation.isActive) continuation.resumeWithException(throwable)
                        }
                    },
                    emptyMap(),
                    if (neutralPenalty) RepetitionPenaltyConfig(1f, 0f, 0f, null) else null,
                    if (neutralPenalty) NoRepeatNgramConfig(0, null) else null,
                    null,
                    maxOutput,
                    null,
                    if (useResponseFormat) ResponseFormat.json(TripJson.responseSchema) else null,
                )
            }
        } finally {
            if (prefillPreface) {
                // 이전 대화를 닫은 뒤 다음 대화를 만든다. 두 대화를 동시에 열지 않는다.
                prepared = scope.async {
                    runCatching { conversation.close() }
                    newConversation(engine)
                }
            } else {
                closeLater(conversation)
            }
        }
    }

    private fun newConversation(engine: Engine): Conversation {
        val startedAt = SystemClock.elapsedRealtime()
        return engine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(systemInstruction),
                samplerConfig = SamplerConfig(1, 1.0, 0.0, 0),
                enableResponseFormat = useResponseFormat,
                prefillPrefaceOnInit = prefillPreface,
            ),
        ).also {
            if (prefillPreface) Log.i(TAG, "대화 준비(프롬프트 미리 처리): ${SystemClock.elapsedRealtime() - startedAt}ms")
        }
    }

    /** 콜백 스레드에서 대화를 닫지 않도록 IO 스레드로 넘긴다. */
    private fun closeLater(conversation: Conversation) {
        scope.launch { runCatching { conversation.close() } }
    }

    override fun close() {
        scope.launch {
            mutex.withLock {
                prepared?.let { ready -> runCatching { ready.await().close() } }
                prepared = null
                runCatching { engine.await()?.close() }
            }
        }
    }

    companion object {
        private const val TAG = "GemmaTripInterpreter"
        private const val WARM_UP_REFERENCE = "2026-01-05T09:00:00+09:00"
        private const val WARM_UP_TOKENS = 4

        /** GPU 활성값 기본 형식. FP16의 2048토큰 이후 깨짐을 피한다. */
        @JvmField
        val DEFAULT_ACTIVATION: ActivationDataType = ActivationDataType.FLOAT32

        /**
         * 입력과 출력을 합한 엔진 토큰 한도. 넘친 입력은 실패로 끝난다.
         * GPU FP16에서는 입력이 2048토큰을 넘으면 출력이 깨져 이 값을 두었다. FLOAT32에서는 깨지지 않으므로, 늘리면 메모리 증가만 재면 된다.
         */
        const val MAX_TOKENS = 2048
    }
}
