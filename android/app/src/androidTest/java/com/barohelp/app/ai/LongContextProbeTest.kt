package com.barohelp.app.ai

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.ai.edge.litertlm.ActivationDataType
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 긴 입력 복사 검사. 맨 앞에 12자리 확인 코드를 두고 숫자 없는 합성 문장을 목표 토큰 길이까지 붙인 뒤,
 * 끝에서 코드를 그대로 옮겨 적게 한다. GPU FP16에서 2048 자리를 넘으면 앞의 값을 옮겨 적는 출력이 깨지는지 잰다.
 * 합성 글만 쓰고 결과는 logcat(BaroProbe)에 남긴다. 모델이 없으면 건너뛴다. 실행:
 * adb shell am instrument -w -e class com.barohelp.app.ai.LongContextProbeTest com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner
 * 인자: -e backend gpu|cpu, -e maxTokens <엔진 토큰 한도, 기본 8192>, -e model <files/ 안의 파일 이름>,
 * -e lengths 1500,1900,2100,2500,3500,6000(목표 입력 토큰), -e variants <길이마다 문항 수, 기본 5>,
 * -e activation fp32|fp16(지정하지 않으면 라이브러리 기본값), -e timeoutMs <문항당 제한, 기본 180000>, -e label <이름>
 */
@RunWith(AndroidJUnit4::class)
class LongContextProbeTest {
    private val tag = "BaroProbe"

    @OptIn(ExperimentalApi::class)
    @Test
    fun probe(): Unit = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val model = File(context.getExternalFilesDir(null), args.getString("model") ?: MODEL_FILE)
        assumeTrue("모델 파일 없음: ${model.name}", model.isFile)
        val backendName = args.getString("backend") ?: "gpu"
        val maxTokens = args.getString("maxTokens")?.toInt() ?: 8192
        val lengths = (args.getString("lengths") ?: "1500,1900,2100,2500,3500,6000").split(',').map { it.trim().toInt() }
        val variants = args.getString("variants")?.toInt() ?: 5
        val timeoutMs = args.getString("timeoutMs")?.toLong() ?: 180_000L
        val activation = when (val name = args.getString("activation")) {
            null -> null
            "fp32" -> ActivationDataType.FLOAT32
            "fp16" -> ActivationDataType.FLOAT16
            else -> error("activation은 fp32·fp16 중 하나: $name")
        }
        val label = args.getString("label") ?: backendName

        ExperimentalFlags.enableBenchmark = true
        val pssStartKb = Debug.getPss()
        val loadStartedAt = SystemClock.elapsedRealtime()
        val engine = load(model, context.cacheDir.path, backendName, maxTokens, activation)
        val loadMs = SystemClock.elapsedRealtime() - loadStartedAt
        Log.i(tag, "[$label] CONFIG backend=$backendName activation=${activation ?: "default"} maxTokens=$maxTokens model=${model.name} bytes=${model.length()} lengths=$lengths variants=$variants")
        Log.i(tag, "[$label] LOAD ${loadMs}ms")

        val results = mutableListOf<Result>()
        var pssMaxKb = pssStartKb
        try {
            // 문장 수와 토큰 수의 관계를 두 번 재서 목표 길이에 맞출 문장 수를 정한다. 이 호출은 측정에서 뺀다.
            val small = run(engine, ProbeCase.build(Random(1), CALIBRATION_SMALL), timeoutMs)
            val large = run(engine, ProbeCase.build(Random(2), CALIBRATION_LARGE), timeoutMs)
            val perSentence = (large.inputTokens - small.inputTokens).toDouble() / (CALIBRATION_LARGE - CALIBRATION_SMALL)
            val base = small.inputTokens - perSentence * CALIBRATION_SMALL
            Log.i(tag, "[$label] CALIBRATE small=${small.inputTokens} large=${large.inputTokens} perSentence=${"%.2f".format(perSentence)} base=${"%.0f".format(base)}")

            for (target in lengths) {
                val sentences = ((target - base) / perSentence).toInt().coerceAtLeast(1)
                for (v in 1..variants) {
                    val case = ProbeCase.build(Random(target * 100 + v), sentences)
                    val result = try {
                        run(engine, case, timeoutMs)
                    } catch (e: TimeoutCancellationException) {
                        Result(case, null, "TIMEOUT", 0, timeoutMs, 0.0, 0.0)
                    } catch (e: Exception) {
                        Log.w(tag, "[$label] L$target#$v 엔진 오류: ${e.javaClass.simpleName}: ${e.message}")
                        Result(case, null, "ENGINE_ERROR", 0, 0, 0.0, 0.0)
                    }
                    results += result.copy(target = target)
                    pssMaxKb = maxOf(pssMaxKb, Debug.getPss())
                    Log.i(
                        tag,
                        "[$label] L$target#$v ${result.verdict} in=${result.inputTokens} ${result.ms}ms " +
                            "prefill=${"%.0f".format(result.prefillTps)}tok/s decode=${"%.1f".format(result.decodeTps)}tok/s " +
                            "code=${case.code} out=${result.output?.replace("\n", "⏎") ?: result.error}",
                    )
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { runCatching { engine.close() } }
        }

        results.groupBy { it.target }.forEach { (target, rs) ->
            val tokens = rs.map { it.inputTokens }.filter { it > 0 }
            Log.i(
                tag,
                "[$label] SUMMARY L$target exact=${rs.count { it.exact }}/${rs.size} digitsOnly=${rs.count { !it.exact && it.digitsOk }} " +
                    "errors=${rs.count { it.error != null }} in=${tokens.minOrNull()}..${tokens.maxOrNull()} " +
                    "p50=${median(rs.map { it.ms.toDouble() }).toLong()}ms prefill=${"%.0f".format(median(rs.map { it.prefillTps }))}tok/s " +
                    "decode=${"%.1f".format(median(rs.map { it.decodeTps }))}tok/s",
            )
        }
        Log.i(tag, "[$label] SUMMARY pss start=${pssStartKb / 1024}MB max=${pssMaxKb / 1024}MB (Debug.getPss, GPU 메모리 포함 여부 미확인)")
    }

    private suspend fun load(model: File, cacheDir: String, backendName: String, maxTokens: Int, activation: ActivationDataType?): Engine {
        val backend = when (backendName) {
            "gpu" -> Backend.GPU()
            "cpu" -> Backend.CPU()
            else -> error("backend는 gpu·cpu 중 하나: $backendName")
        }
        val config = if (activation == null) {
            EngineConfig(model.path, backend, null, null, maxTokens, null, cacheDir)
        } else {
            EngineConfig(model.path, backend, null, null, maxTokens, null, cacheDir, activation)
        }
        val engine = Engine(config)
        // initialize는 끊을 수 없는 네이티브 호출이라 별도 스레드에서 돌린다.
        val ready = CompletableDeferred<Unit>()
        Thread {
            try {
                engine.initialize()
                ready.complete(Unit)
            } catch (e: Throwable) {
                ready.completeExceptionally(e)
            }
        }.start()
        ready.await()
        return engine
    }

    @OptIn(ExperimentalApi::class)
    private suspend fun run(engine: Engine, case: ProbeCase, timeoutMs: Long): Result {
        val conversation = engine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(SYSTEM),
                samplerConfig = SamplerConfig(1, 1.0, 0.0, 0),
            ),
        )
        try {
            val startedAt = SystemClock.elapsedRealtime()
            val output = withTimeout(timeoutMs) {
                suspendCancellableCoroutine { continuation ->
                    val text = StringBuilder()
                    continuation.invokeOnCancellation { runCatching { conversation.cancelProcess() } }
                    conversation.sendMessageAsync(
                        case.message,
                        object : MessageCallback {
                            override fun onMessage(message: Message) {
                                text.append(message.toString())
                            }

                            override fun onDone() {
                                if (continuation.isActive) continuation.resume(text.toString())
                            }

                            override fun onError(throwable: Throwable) {
                                if (continuation.isActive) continuation.resumeWithException(throwable)
                            }
                        },
                        emptyMap(), null, null, null, MAX_OUTPUT_TOKENS, null, null,
                    )
                }
            }
            val ms = SystemClock.elapsedRealtime() - startedAt
            val info = conversation.getBenchmarkInfo()
            return Result(case, output, null, info.lastPrefillTokenCount, ms, info.lastPrefillTokensPerSecond, info.lastDecodeTokensPerSecond)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { runCatching { conversation.close() } }
        }
    }

    private fun median(values: List<Double>): Double = values.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }

    private data class Result(
        val case: ProbeCase,
        val output: String?,
        val error: String?,
        val inputTokens: Int,
        val ms: Long,
        val prefillTps: Double,
        val decodeTps: Double,
        val target: Int = 0,
    ) {
        /** 하이픈까지 같은 코드가 출력에 그대로 있다. */
        val exact get() = output != null && case.code in output

        /** 형식은 달라도 숫자 12자리 순서가 같다. */
        val digitsOk get() = output != null && output.filter { it.isDigit() } == case.code.filter { it.isDigit() }

        val verdict get() = when {
            error != null -> "ERR "
            exact -> "OK  "
            digitsOk -> "FMT "
            else -> "MISS"
        }
    }

    private companion object {
        const val MODEL_FILE = "gemma-4-E2B-it.litertlm"
        const val MAX_OUTPUT_TOKENS = 32
        const val CALIBRATION_SMALL = 20
        const val CALIBRATION_LARGE = 120
        const val SYSTEM = "너는 문서에 적힌 값을 한 글자도 바꾸지 않고 옮겨 적는다."
    }
}

/** 맨 앞의 확인 코드, 숫자 없는 채움 문장, 끝의 질문으로 된 합성 입력. */
private class ProbeCase(val code: String, val message: String) {
    companion object {
        private val places = listOf("도서관", "시장", "공원", "정류장", "카페", "박물관", "체육관", "강변", "학교 앞", "골목", "광장", "약국")
        private val people = listOf("할머니", "동생", "이웃", "선생님", "친구", "아저씨", "점원", "기사님", "언니", "형")
        private val things = listOf("우산", "신문", "과일", "편지", "화분", "모자", "책", "도시락", "목도리", "사진")
        private val actions = listOf("천천히 살펴보았다", "조심스럽게 들고 갔다", "옆 사람에게 건넸다", "자리에 내려놓았다", "다시 챙겼다", "한참 바라보았다")
        private val moods = listOf("날씨가 맑았다", "바람이 조금 불었다", "사람이 많지 않았다", "길이 조용했다", "햇볕이 따뜻했다", "구름이 낮게 깔렸다")

        fun build(random: Random, sentences: Int): ProbeCase {
            val code = (1..3).joinToString("-") { (1..4).map { random.nextInt(10) }.joinToString("") }
            val filler = (1..sentences).joinToString(" ") {
                "${places.random(random)}에서 ${people.random(random)}이 ${things.random(random)}을 ${actions.random(random)}. 그때 ${moods.random(random)}."
            }
            val message = "확인 코드: $code\n\n아래는 참고용 기록이다.\n$filler\n\n" +
                "질문: 맨 처음에 적힌 확인 코드를 그대로 한 줄로 써라. 다른 말은 쓰지 마라."
            return ProbeCase(code, message)
        }
    }
}
