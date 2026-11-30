package com.barohelp.app.ai

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.barohelp.app.engine.EngineResult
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
 * 인자: -e model <파일 이름>(앱 외부 파일 폴더의 모델, 없으면 gemma-4-E2B-it.litertlm), -e prompt <기기 경로>(시스템 프롬프트 파일로 교체), -e only S01,M03(일부만), -e label <이름>,
 * -e set holdout|fresh|sealed(일반화 확인용 [TripHoldoutSet]·[TripFreshSet]·봉인 세트 [TripSealedSet]), -e backend gpu|cpu(백엔드 고정), -e maxTokens <수>(엔진 토큰 한도), -e neutralPenalty true(반복 억제 명시 끔), -e warmUp true(로딩 직후 예열), -e activation fp32|fp16|default(GPU 활성값 형식, 없으면 엔진 기본값, default는 라이브러리 기본값)
 */
@RunWith(AndroidJUnit4::class)
class TripEvalDeviceTest {
    private val tag = "BaroEval"

    @Test
    fun evaluate(): Unit = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val model = File(context.getExternalFilesDir(null), args.getString("model") ?: "gemma-4-E2B-it.litertlm")
        assumeTrue("모델 파일 없음", model.isFile)
        val prompt = args.getString("prompt")?.let { File(it).readText() } ?: TripJson.systemInstruction
        val only = args.getString("only")?.split(',')?.toSet()
        val label = args.getString("label") ?: "current"
        val set = when (args.getString("set")) {
            "holdout" -> TripHoldoutSet.cases
            "fresh" -> TripFreshSet.cases
            "sealed" -> TripSealedSet.cases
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

        val createdAt = SystemClock.elapsedRealtime()
        val engine = GemmaTripInterpreter(
            model.path, context.cacheDir.path, systemInstruction = prompt,
            backends = backends, maxTokens = maxTokens, neutralPenalty = neutralPenalty, warmUp = warmUp, activation = activation,
        )
        engine.use {
            // 로딩과 첫 요청은 문항 측정에서 빼고 따로 기록한다.
            engine.awaitReady()
            val readyMs = SystemClock.elapsedRealtime() - createdAt
            val firstAt = SystemClock.elapsedRealtime()
            engine.interpret(TripInterpretationRequest("서울에서 부산", TripEvalSet.REFERENCE))
            val firstMs = SystemClock.elapsedRealtime() - firstAt
            Log.i(tag, "[$label] CONFIG backend=${engine.backendName} maxTokens=$maxTokens neutralPenalty=$neutralPenalty warmUp=$warmUp activation=${activation ?: "library-default"} promptChars=${prompt.length}")
            Log.i(tag, "[$label] COLD ready=${readyMs}ms first=${firstMs}ms")
            val scores = cases.map { case ->
                val request = TripInterpretationRequest(case.text, TripEvalSet.REFERENCE, case.previous, case.answeringField)
                val start = SystemClock.elapsedRealtime()
                val result = engine.interpret(request)
                val ms = SystemClock.elapsedRealtime() - start
                val score = TripEvalScore.of(case, (result as? EngineResult.Success)?.value, ms)
                Log.i(tag, "[$label] ${case.id} ${if (score.exact) "OK  " else "MISS"} ${ms}ms in=${TripJson.userMessage(request).length} ${score.detail} | ${case.text}")
                if (!score.exact) Log.i(tag, "[$label] ${case.id} raw=${engine.lastRawOutput?.replace("\n", " ")}")
                score
            }
            TripEvalScore.summary(scores, android.os.Debug.getPss() / 1024).forEach { Log.i(tag, "[$label] $it") }
        }
    }
}
