package com.barohelp.app.ai

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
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
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 화면 추론 실험 실행기. 사례 폴더의 `<caseId>.input.json`을 Gemma에 보내 한 줄 명령(sr-v4부터는 행동 목록 번호)을 받고,
 * 결과를 docs/plan/screen-reasoning-io.md 5절 형식(`<runId>.jsonl` + `<runId>.run.json`)으로 쓴다.
 * 정답 파일은 읽지 않는다. 채점은 tools/screen-reasoning/eval.mjs score가 한다.
 *
 * 보통은 PC에서 `node tools/screen-reasoning/run-ai.mjs`로 부른다. 직접 부를 때:
 * adb shell am instrument -w -e class com.barohelp.app.ai.ScreenReasoningDeviceTest \
 *   -e cases <기기 사례 폴더> -e out <기기 결과 폴더> [-e runId <id>] [-e repeats 3] [-e inputs A,B] \
 *   [-e backend gpu|cpu] [-e model gemma-4-E2B-it.litertlm] [-e maxTokens 2048] [-e prompt sr-v2] [-e thinking <생각 토큰 예산>] [-e activation fp32|fp16|default] \
 *   [-e warmTimeoutMs 60000] [-e coldTimeoutMs 120000] [-e commit <SHA>] [-e runtime <버전>] com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner
 *
 * - 순서: 반복 1회차에 모든 사례(파일 이름순)·입력(A, B)을 돌고 다음 회차로 넘어간다.
 * - 입력 B는 `history`가 있는 사례만 돌린다(없으면 A와 같은 입력이다).
 * - 예열하지 않는다. 로딩 뒤 첫 호출은 `cold: true`이고 `modelMs`에 로딩 시간이 들어간다.
 * - 시간 제한은 웜 60초, 콜드 120초(2026-11-17 팀장 결정). 넘으면 `error: TIMEOUT`.
 */
@RunWith(AndroidJUnit4::class)
class ScreenReasoningDeviceTest {
    private val tag = "BaroScreenEval"

    private data class Attempt(val caseId: String, val case: JSONObject, val input: String, val repeat: Int)

    @OptIn(ExperimentalApi::class)
    @Test
    fun run(): Unit = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = context.getExternalFilesDir(null)!!
        // 다른 모델(예: E4B)과 비교할 때만 바꾼다. 파일은 앱 외부 저장소 files/에 있어야 한다.
        val modelName = args.getString("model") ?: MODEL_FILE
        assertTrue("model은 files/ 안의 .litertlm 파일 이름: $modelName", Regex("[A-Za-z0-9._-]+\\.litertlm").matches(modelName))
        val model = File(root, modelName)
        assumeTrue("모델 파일 없음: ${model.path}", model.isFile)

        val casesDir = File(args.getString("cases") ?: File(root, "screen-reasoning/cases").path)
        val outDir = File(args.getString("out") ?: File(root, "screen-reasoning/results").path)
        val runId = args.getString("runId") ?: ("ai-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()))
        val repeats = args.getString("repeats")?.toInt() ?: 3
        val inputs = args.getString("inputs")?.split(',')?.map { it.trim() } ?: listOf("A", "B")
        val backendName = args.getString("backend") ?: "gpu"
        val maxTokens = args.getString("maxTokens")?.toInt() ?: GemmaTripInterpreter.MAX_TOKENS
        val warmTimeoutMs = args.getString("warmTimeoutMs")?.toLong() ?: 60_000L
        val coldTimeoutMs = args.getString("coldTimeoutMs")?.toLong() ?: 120_000L
        val promptVersion = args.getString("prompt") ?: DEFAULT_PROMPT
        val system = ScreenReasoningPrompt.systemInstruction(promptVersion)
        val answerFormat = ScreenReasoningPrompt.answerFormat(promptVersion)
        // 0이면 생각하기를 끈다. 켜면 생각 토큰도 출력 길이와 엔진 한도(maxTokens) 안에 들어가야 한다.
        val thinkingBudget = args.getString("thinking")?.toInt() ?: 0
        val maxOutputTokens = MAX_OUTPUT_TOKENS + thinkingBudget
        // 앱(GemmaTripInterpreter)과 같이 GPU에만 적용한다. default는 라이브러리 기본(GPU FP16)이다.
        val activation = when (val name = args.getString("activation")) {
            null -> GemmaTripInterpreter.DEFAULT_ACTIVATION
            "default" -> null
            "fp32" -> ActivationDataType.FLOAT32
            "fp16" -> ActivationDataType.FLOAT16
            else -> error("activation은 fp32·fp16·default 중 하나: $name")
        }.takeIf { backendName == "gpu" }
        assertTrue("inputs는 A·B 중에서 고른다: $inputs", inputs.isNotEmpty() && inputs.all { it == "A" || it == "B" })

        val caseFiles = casesDir.listFiles { f -> f.name.endsWith(".input.json") }?.sortedBy { it.name }.orEmpty()
        assertTrue("사례 없음: ${casesDir.path}", caseFiles.isNotEmpty())
        outDir.mkdirs()
        val resultFile = File(outDir, "$runId.jsonl")
        val runFile = File(outDir, "$runId.run.json")
        assertFalse("이미 있는 실행 ID: $runId", resultFile.exists() || runFile.exists())

        val cases = caseFiles.map { it.name.removeSuffix(".input.json") to JSONObject(it.readText()) }
        val skippedB = cases.count { (_, case) -> "B" in inputs && !hasHistory(case) }
        val attempts = (1..repeats).flatMap { repeat ->
            cases.flatMap { (id, case) ->
                inputs.filter { it == "A" || hasHistory(case) }.map { Attempt(id, case, it, repeat) }
            }
        }

        val info = JSONObject()
            .put("runId", runId)
            .put("date", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date()))
            .put("device", Build.MODEL)
            .put("manufacturer", Build.MANUFACTURER)
            .put("os", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            .put("appCommit", args.getString("commit") ?: "미기록")
            .put("model", modelName)
            .put("modelSha256", sha256(model))
            .put("runtime", args.getString("runtime")?.let { "LiteRT-LM $it" } ?: "미기록")
            .put("backendRequested", backendName)
            .put("promptVersion", promptVersion)
            .put("answerFormat", answerFormat)
            .put("generation", JSONObject()
                .put("sampler", "topK=1, topP=1.0, temperature=0.0, seed=0")
                .put("maxTokens", maxTokens)
                .put("maxOutputTokens", maxOutputTokens)
                .put("thinkingBudget", thinkingBudget)
                .put("activation", activation?.name ?: "library-default")
                .put("warmUp", false)
                .put("benchmarkFlag", true))
            .put("timeoutsMs", JSONObject().put("warm", warmTimeoutMs).put("cold", coldTimeoutMs))
            .put("order", "반복 회차 → 사례(파일 이름순) → 입력(A, B). B는 history가 있는 사례만")
            .put("repeats", repeats)
            .put("inputs", inputs.joinToString(","))
            .put("cases", cases.size)
            .put("plannedAttempts", attempts.size)
            .put("skippedBWithoutHistory", skippedB)
            .put("deviceStateStart", deviceState())
            .put("background", "미기록")
        val pssStartKb = Debug.getPss()

        ExperimentalFlags.enableBenchmark = true
        var engine: Engine? = null
        var pssMaxKb = pssStartKb
        var written = 0
        var failures = 0
        val inputTokens = JSONObject()
        resultFile.bufferedWriter().use { out ->
            fun write(a: Attempt, raw: String?, error: String?, ms: Long, cold: Boolean, tokens: Int?, thought: Map<String, String> = emptyMap()) {
                val line = JSONObject()
                    .put("runId", runId).put("caseId", a.caseId).put("input", a.input).put("repeat", a.repeat)
                    .put("device", Build.MODEL)
                if (raw != null) line.put("raw", raw) else line.put("error", error)
                // 형식 1(command)은 생략한다. 채점기는 format이 없으면 형식 1로 본다.
                if (answerFormat != "command") line.put("format", answerFormat)
                line.put("modelMs", ms).put("cold", cold)
                if (tokens != null) line.put("inputTokens", tokens)
                // 생각 내용은 최종 출력(raw)이 아니다. 분석용으로 채널 이름별로 따로 남긴다.
                if (thought.isNotEmpty()) line.put("thought", JSONObject(thought))
                out.write(line.toString())
                out.newLine()
                out.flush()
                written++
                if (error != null) failures++
                Log.i(tag, "[$runId] ${a.caseId} ${a.input}#${a.repeat} ${raw?.let { "raw=${it.replace("\n", "⏎")}" } ?: "error=$error"} ${ms}ms cold=$cold in=$tokens")
            }

            for ((index, a) in attempts.withIndex()) {
                val cold = index == 0
                val message = ScreenReasoningPrompt.userMessage(a.case, a.input, promptVersion)
                val startedAt = SystemClock.elapsedRealtime()
                val limit = if (cold) coldTimeoutMs else warmTimeoutMs
                try {
                    val result = withTimeout(limit) {
                        val loaded = engine ?: load(model, context.cacheDir.path, backendName, maxTokens, activation).also {
                            engine = it
                            info.put("backend", backendName).put("loadMs", SystemClock.elapsedRealtime() - startedAt)
                        }
                        generate(loaded, system, message, maxOutputTokens, thinkingBudget)
                    }
                    write(a, result.raw, null, SystemClock.elapsedRealtime() - startedAt, cold, result.inputTokens, result.thought)
                    inputTokens.put("${a.caseId}:${a.input}", result.inputTokens)
                } catch (e: TimeoutCancellationException) {
                    write(a, null, "TIMEOUT", SystemClock.elapsedRealtime() - startedAt, cold, null)
                    // 로딩 중에 시간이 끝났으면 로딩 스레드가 아직 돌고 있다. 다음 시도가 모델을 한 번 더 올리지 않게 멈춘다.
                    if (engine == null) break
                } catch (e: Exception) {
                    Log.w(tag, "[$runId] ${a.caseId} 엔진 오류: ${e.javaClass.simpleName}: ${e.message}")
                    write(a, null, "ENGINE_ERROR", SystemClock.elapsedRealtime() - startedAt, cold, null)
                    // 로딩 자체가 실패했으면 나머지는 돌리지 않는다. 채점표에는 "결과 없는 사례"로 남는다.
                    if (engine == null) break
                }
                pssMaxKb = maxOf(pssMaxKb, Debug.getPss())
            }
        }
        runCatching { engine?.close() }

        info.put("attempts", written)
            .put("failures", failures)
            .put("inputTokens", inputTokens)
            .put("pssKb", JSONObject()
                .put("start", pssStartKb)
                .put("maxAfterCalls", pssMaxKb)
                .put("note", "Debug.getPss(), 호출마다 끝난 뒤 표본. GPU 메모리 포함 여부 미확인"))
            .put("deviceStateEnd", deviceState())
        runFile.writeText(info.toString(2))
        Log.i(tag, "[$runId] DONE attempts=$written/${attempts.size} failures=$failures out=${resultFile.path}")
        assertTrue("모든 시도를 기록하지 못함: $written/${attempts.size}", written == attempts.size)
    }

    private fun hasHistory(case: JSONObject) = (case.optJSONArray("history")?.length() ?: 0) > 0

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
        // initialize는 끊을 수 없는 네이티브 호출이다. 코루틴 자식으로 두면 시간 제한이 끝날 때까지 기다리므로
        // 별도 스레드에서 돌리고 결과만 취소 가능하게 기다린다.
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

    /** 최종 출력 원문, 엔진이 센 입력 토큰 수(시스템 프롬프트·대화 템플릿 포함), 채널별 생각 내용. */
    private class Generated(val raw: String, val inputTokens: Int, val thought: Map<String, String>)

    @OptIn(ExperimentalApi::class)
    private suspend fun generate(engine: Engine, system: String, userMessage: String, maxOutput: Int, thinkingBudget: Int): Generated {
        val conversation = engine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(system),
                samplerConfig = SamplerConfig(1, 1.0, 0.0, 0),
            ),
        )
        try {
            val channels = linkedMapOf<String, StringBuilder>()
            val output = suspendCancellableCoroutine { continuation ->
                val text = StringBuilder()
                continuation.invokeOnCancellation { runCatching { conversation.cancelProcess() } }
                conversation.sendMessageAsync(
                    userMessage,
                    object : MessageCallback {
                        override fun onMessage(message: Message) {
                            text.append(message.toString())
                            message.channels.forEach { (name, part) -> channels.getOrPut(name) { StringBuilder() }.append(part) }
                        }

                        override fun onDone() {
                            if (continuation.isActive) continuation.resume(text.toString())
                        }

                        override fun onError(throwable: Throwable) {
                            if (continuation.isActive) continuation.resumeWithException(throwable)
                        }
                    },
                    emptyMap(), null, null, null, maxOutput,
                    if (thinkingBudget > 0) ThinkingConfig(true, thinkingBudget) else null, null,
                )
            }
            return Generated(output, conversation.getBenchmarkInfo().lastPrefillTokenCount, channels.mapValues { it.value.toString() })
        } finally {
            // 시간 초과로 취소된 뒤에도 대화를 닫는다.
            withContext(NonCancellable + Dispatchers.IO) { runCatching { conversation.close() } }
        }
    }

    private fun deviceState(): JSONObject {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val battery: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val power = context.getSystemService(PowerManager::class.java)
        return JSONObject()
            .put("batteryPercent", battery?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100) })
            .put("charging", battery?.let { it.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 })
            .put("batteryTempC", battery?.let { it.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0 })
            .put("thermalStatus", power?.currentThermalStatus)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1 shl 20).use { stream ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val MODEL_FILE = "gemma-4-E2B-it.litertlm"

        /**
         * 팀 형식(모델 단독 판단)을 지키는 프롬프트 중 튜닝 사례 결과가 가장 좋은 것(2026-11-20 AI 담당 결정).
         * sr-v3는 앱이 확인한 사실을 넣어 형식 2절 6항과 달라 기본값으로 두지 않는다.
         */
        const val DEFAULT_PROMPT = "sr-v2"

        /** 가장 긴 명령(`type e47 departureStation`)도 충분히 들어가는 길이. 넘치면 잘린 원문이 형식 오류로 채점된다. */
        const val MAX_OUTPUT_TOKENS = 24
    }
}
