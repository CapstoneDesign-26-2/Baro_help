package com.barohelp.app.ai

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretationRequest
import com.google.ai.edge.litertlm.ActivationDataType
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 기기에 둔 모델로 [TripEvalSet]을 실행하고 필드별 결과를 logcat(BaroEval)에 남긴다. 합성 문장만 기록한다.
 * 모델이 없으면 건너뛴다. 실행:
 * adb shell am instrument -w -e class com.barohelp.app.ai.TripEvalDeviceTest com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner
 * 인자: -e prompt <기기 경로>(시스템 프롬프트 파일로 교체), -e only S01,M03(일부만), -e label <이름>,
 * -e set holdout|fresh|sealed(일반화 확인용 [TripHoldoutSet]·[TripFreshSet]·봉인 세트 [TripSealedSet]), -e backend gpu|cpu(백엔드 고정), -e maxTokens <수>(엔진 토큰 한도), -e neutralPenalty true(반복 억제 명시 끔), -e warmUp true(로딩 직후 예열), -e activation fp32|fp16|default(GPU 활성값 형식, 없으면 엔진 기본값, default는 라이브러리 기본값)
 */
@RunWith(AndroidJUnit4::class)
class TripEvalDeviceTest {
    private val tag = "BaroEval"

    @Test
    fun evaluate(): Unit = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val model = File(context.getExternalFilesDir(null), "gemma-4-E2B-it.litertlm")
        assumeTrue("모델 파일 없음", model.isFile)
        val prompt = args.getString("prompt")?.let { File(it).readText() } ?: TripJson.systemInstruction
        val only = args.getString("only")?.split(',')?.toSet()
        val label = args.getString("label") ?: "current"
        val set = when (args.getString("set")) {
            "holdout" -> TripHoldoutSet.cases
            "fresh" -> TripFreshSet.cases
            "sealed" -> TripSealedSet.cases
            "blind2" -> TripBlind2Set.cases
            else -> TripEvalSet.cases
        }
        val cases = set.filter { only == null || it.id in only }
        val backends = args.getString("backend")?.let { listOf(it) } ?: listOf("gpu", "cpu")
        val maxTokens = args.getString("maxTokens")?.toInt() ?: GemmaTripInterpreter.MAX_TOKENS
        val neutralPenalty = args.getString("neutralPenalty") == "true"
        val warmUp = args.getString("warmUp")?.toBoolean() ?: true
        val activation = when (val name = args.getString("activation")) {
            null -> GemmaTripInterpreter.DEFAULT_ACTIVATION
            "default" -> null
            "fp32" -> ActivationDataType.FLOAT32
            "fp16" -> ActivationDataType.FLOAT16
            else -> error("activation은 fp32·fp16·default 중 하나: $name")
        }

        // 켜면 문항마다 다음 대화 준비가 끝난 뒤 시간을 잰다(사용자가 말하는 동안 준비가 끝난다고 가정).
        val prefillPreface = args.getString("prefillPreface") == "true"

        val createdAt = SystemClock.elapsedRealtime()
        val engine = GemmaTripInterpreter(
            model.path, context.cacheDir.path, systemInstruction = prompt,
            backends = backends, maxTokens = maxTokens, neutralPenalty = neutralPenalty, warmUp = warmUp, activation = activation,
            prefillPreface = prefillPreface,
        )
        engine.use {
            // 로딩과 첫 요청은 문항 측정에서 빼고 따로 기록한다.
            engine.awaitReady()
            val readyMs = SystemClock.elapsedRealtime() - createdAt
            val firstAt = SystemClock.elapsedRealtime()
            engine.interpret(TripInterpretationRequest("서울에서 부산", TripEvalSet.REFERENCE))
            val firstMs = SystemClock.elapsedRealtime() - firstAt
            Log.i(tag, "[$label] CONFIG backend=${engine.backendName} maxTokens=$maxTokens neutralPenalty=$neutralPenalty warmUp=$warmUp activation=${activation ?: "library-default"} prefillPreface=$prefillPreface promptChars=${prompt.length}")
            Log.i(tag, "[$label] COLD ready=${readyMs}ms first=${firstMs}ms")
            val scores = cases.map { case ->
                val request = TripInterpretationRequest(case.text, TripEvalSet.REFERENCE, case.previous, case.answeringField)
                if (prefillPreface) engine.awaitPrepared()
                val start = SystemClock.elapsedRealtime()
                val result = engine.interpret(request)
                val ms = SystemClock.elapsedRealtime() - start
                val score = TripEvalScore.of(case, (result as? EngineResult.Success)?.value, ms)
                Log.i(tag, "[$label] ${case.id} ${if (score.exact) "OK  " else "MISS"} ${ms}ms in=${TripJson.userMessage(request).length} ${score.detail} | ${case.text}")
                if (!score.exact) Log.i(tag, "[$label] ${case.id} raw=${engine.lastRawOutput?.replace("\n", " ")}")
                score
            }
            TripEvalScore.summary(scores).forEach { Log.i(tag, "[$label] $it") }
        }
    }
}

/** 필드별 채점. wrong은 틀린 확정값(정답과 다른 값, 또는 미언급인데 채운 값), missed는 정답이 있는데 null. */
data class TripEvalScore(
    val case: EvalCase,
    val failed: Boolean,
    val wrong: List<String>,
    val missed: List<String>,
    val unresolvedOk: Boolean,
    val ms: Long,
) {
    val exact get() = !failed && wrong.isEmpty() && missed.isEmpty() && unresolvedOk
    val detail get() = when {
        failed -> "FAILURE"
        exact -> ""
        else -> listOfNotNull(
            wrong.takeIf { it.isNotEmpty() }?.joinToString(",", "wrong=[", "]"),
            missed.takeIf { it.isNotEmpty() }?.joinToString(",", "missed=[", "]"),
            "unresolved".takeIf { !unresolvedOk },
        ).joinToString(" ")
    }

    companion object {
        fun of(case: EvalCase, actual: com.barohelp.app.engine.TripInterpretation?, ms: Long): TripEvalScore {
            if (actual == null) return TripEvalScore(case, true, emptyList(), emptyList(), false, ms)
            val wrong = mutableListOf<String>()
            val missed = mutableListOf<String>()
            fields(case.expected).zip(fields(actual.conditions)).forEach { (e, a) ->
                when {
                    e.second == a.second -> Unit
                    a.second == null -> missed += e.first
                    else -> wrong += "${e.first}=${a.second}"
                }
            }
            val unresolvedOk = case.unresolved == null || case.unresolved == actual.unresolved.isNotEmpty()
            return TripEvalScore(case, false, wrong, missed, unresolvedOk, ms)
        }

        private fun station(s: String?) = s?.replace(" ", "")?.removeSuffix("역")

        private fun fields(c: TripConditions): List<Pair<String, Any?>> = listOf(
            "departureStation" to station(c.departureStation),
            "arrivalStation" to station(c.arrivalStation),
            "travelDate" to c.travelDate,
            "departureAfter" to c.departureAfter,
            "passengers" to c.passengers,
            "trainType" to c.trainType,
            "trainNumber" to c.trainNumber,
            "cabinClass" to c.cabinClass,
            "seatPosition" to c.seatPosition,
            "seatDirection" to c.seatDirection,
        )

        fun summary(scores: List<TripEvalScore>): List<String> {
            val ok = scores.count { it.exact }
            val wrongByField = scores.flatMap { s -> s.wrong.map { it.substringBefore('=') } }.groupingBy { it }.eachCount()
            val missedByField = scores.flatMap { it.missed }.groupingBy { it }.eachCount()
            val times = scores.map { it.ms }.sorted()
            return listOf(
                "SUMMARY exact=$ok/${scores.size} failures=${scores.count { it.failed }} " +
                    "wrongValues=${scores.sumOf { it.wrong.size }} missed=${scores.sumOf { it.missed.size }} " +
                    "unresolvedErrors=${scores.count { !it.failed && !it.unresolvedOk }} " +
                    "wrongCases=${scores.count { it.wrong.isNotEmpty() }}",
                "SUMMARY wrongByField=$wrongByField missedByField=$missedByField",
                "SUMMARY latency p50=${times[times.size / 2]}ms max=${times.last()}ms pss=${android.os.Debug.getPss() / 1024}MB",
                "SUMMARY byCategory=" + scores.groupBy { it.case.category }
                    .map { (k, v) -> "$k ${v.count { it.exact }}/${v.size}" }.joinToString(", "),
            )
        }
    }
}
