package com.barohelp.app.ai

import com.barohelp.app.engine.TripInterpretationRequest
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * PC(Python)에서 돌린 모델 출력을 기기 평가와 같은 입력·후처리·채점으로 다루는 도구. 환경 변수가 없으면 건너뛴다.
 * - 프롬프트 내보내기: BARO_EVAL_EXPORT=<출력 jsonl> [BARO_EVAL_SETS=eval,holdout,fresh]
 * - 채점: BARO_EVAL_OUTPUTS=<{set,id,output,ms} jsonl> [BARO_EVAL_REPORT=<요약 파일>]
 * - 학습 데이터 렌더링: BARO_TRAIN_REQUESTS=<{text,reference,previous,answeringField,target} jsonl> BARO_TRAIN_OUT=<출력 jsonl>
 * 실행: gradlew.bat :app:testDebugUnitTest --tests com.barohelp.app.ai.TripEvalPcTest
 */
class TripEvalPcTest {

    private fun sets(names: String): Map<String, List<EvalCase>> = names.split(',').associateWith {
        when (it) {
            "eval" -> TripEvalSet.cases
            "holdout" -> TripHoldoutSet.cases
            "fresh" -> TripFreshSet.cases
            "sealed" -> TripSealedSet.cases
            else -> error("알 수 없는 세트: $it")
        }
    }

    private fun request(case: EvalCase) =
        TripInterpretationRequest(case.text, TripEvalSet.REFERENCE, case.previous, case.answeringField)

    @Test
    fun exportPrompts() {
        val out = System.getenv("BARO_EVAL_EXPORT")
        assumeTrue(out != null)
        File(out!!).bufferedWriter().use { w ->
            for ((set, cases) in sets(System.getenv("BARO_EVAL_SETS") ?: "eval,holdout,fresh")) {
                for (case in cases) {
                    val request = request(case)
                    val line = JSONObject()
                        .put("set", set).put("id", case.id)
                        .put("system", TripJson.systemInstruction)
                        .put("user", TripJson.userMessage(request))
                        .put("fixed", TripJson.fixedTimeAnswer(request) != null)
                    w.write(line.toString())
                    w.newLine()
                }
            }
        }
    }

    @Test
    fun scoreOutputs() {
        val input = System.getenv("BARO_EVAL_OUTPUTS")
        assumeTrue(input != null)
        val rows = File(input!!).readLines().filter { it.isNotBlank() }.map(::JSONObject)
        val bySet = rows.groupBy { it.getString("set") }
        val report = mutableListOf<String>()
        for ((set, setRows) in bySet) {
            val cases = sets(set).getValue(set).associateBy { it.id }
            val scores = setRows.map { row ->
                val case = cases.getValue(row.getString("id"))
                val request = request(case)
                val output = row.optString("output", "")
                val actual = TripJson.fixedTimeAnswer(request) ?: finishInterpretation(request, output)
                val score = TripEvalScore.of(case, actual, row.optLong("ms", 0))
                report += "[$set] ${case.id} ${if (score.exact) "OK  " else "MISS"} ${score.detail} | ${case.text}"
                if (!score.exact) report += "[$set] ${case.id} raw=${output.replace("\n", " ")}"
                score
            }
            TripEvalScore.summary(scores).forEach { report += "[$set] $it" }
        }
        System.getenv("BARO_EVAL_REPORT")?.let { File(it).writeText(report.joinToString("\n") + "\n") }
        report.filter { "SUMMARY" in it }.forEach(::println)
    }

    @Test
    fun renderTraining() {
        val input = System.getenv("BARO_TRAIN_REQUESTS")
        val out = System.getenv("BARO_TRAIN_OUT")
        assumeTrue(input != null && out != null)
        val evalTexts = sets("eval,holdout,fresh,sealed").flatMap { (_, cases) -> cases.map { it.text.replace(" ", "") } }.toSet()
        var written = 0
        val rejected = mutableListOf<String>()
        File(out!!).bufferedWriter().use { w ->
            File(input!!).readLines().filter { it.isNotBlank() }.forEach { raw ->
                val row = JSONObject(raw)
                val text = row.getString("text")
                val previous = row.optString("previous", "").takeIf { it.isNotEmpty() }?.let { TripJson.parse(it) }
                val target = row.getString("target")
                val problem = when {
                    text.replace(" ", "") in evalTexts -> "평가 세트와 같은 문장"
                    TripJson.parse(target) == null -> "정답 JSON 파싱 실패"
                    row.optString("previous", "").isNotEmpty() && previous == null -> "이전 해석 파싱 실패"
                    else -> null
                }
                if (problem != null) {
                    rejected += "$problem: $text"
                    return@forEach
                }
                val request = TripInterpretationRequest(
                    text, row.getString("reference"), previous,
                    row.optString("answeringField", "").takeIf { it.isNotEmpty() },
                )
                val line = JSONObject()
                    .put("system", TripJson.systemInstruction)
                    .put("user", TripJson.userMessage(request))
                    .put("target", target)
                    .put("kind", row.optString("kind", ""))
                w.write(line.toString())
                w.newLine()
                written++
            }
        }
        println("TRAIN written=$written rejected=${rejected.size}")
        rejected.take(20).forEach(::println)
        assertTrue("거른 문장이 너무 많다: ${rejected.size}", rejected.size <= written / 20)
    }
}
