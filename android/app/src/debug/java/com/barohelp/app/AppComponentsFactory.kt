package com.barohelp.app

import android.content.Intent
import android.content.Context
import com.barohelp.app.dev.TestTargetRules
import com.barohelp.app.dev.TestTripReplies
import com.barohelp.app.dev.FakeSpeechRecognitionEngine
import com.barohelp.app.dev.FakeTripInterpretationEngine
import com.barohelp.app.ocr.MlKitOcrEngine
import com.barohelp.app.dev.FakeSpeechOutputEngine
import com.barohelp.app.dev.TestTargetActivity
import com.barohelp.app.dev.DiagnosticFileWriter
import com.barohelp.app.dev.DiagnosticHud
import com.barohelp.app.korail.KorailFlowRules
import com.barohelp.app.session.HelpFlowRules
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.engine.TripConditions
import kotlinx.coroutines.flow.MutableStateFlow
import com.barohelp.app.speech.WhisperSpeechRecognitionEngine
import java.io.File

/** 개발 빌드는 앱 내부 모델을 배치하면 Whisper 음성 인식을 사용한다. */
fun createAppComponents(context: Context): AppComponents {
    val model = File(context.filesDir, "ggml-base.bin")
    val scenario = MutableStateFlow(DevScenario.SUCCESS)
    val korail = KorailFlowRules(diagnostic = { android.util.Log.d("BaroKorail", it) })
    // 앱 내부 저장소에만 쓴다. 확인: adb exec-out run-as com.barohelp.app ls files/diagnostics
    val diagnostics = DiagnosticFileWriter(
        File(context.filesDir, "diagnostics"),
        processTag = "p${android.os.Process.myPid()}",
        onIoFailure = { code -> android.util.Log.w("BaroDiag", code) },
    )
    return AppComponents(
        speech = if (model.isFile) WhisperSpeechRecognitionEngine(model)
        else FakeSpeechRecognitionEngine(scenario),
        rules = object : HelpFlowRules {
            override fun nextStep(conditions: TripConditions, observation: ScreenObservation) =
                if (observation.packageName == TEST_TARGET_PACKAGE) TestTargetRules.nextStep(conditions, observation)
                else korail.nextStep(conditions, observation)
            override fun needsOcr(observation: ScreenObservation) = korail.needsOcr(observation)
            override fun reset() = korail.reset()
            override fun commit() = korail.commit()
            override fun screenKind(observation: ScreenObservation) =
                if (observation.packageName == TEST_TARGET_PACKAGE) "testtarget" else korail.screenKind(observation)
        },
        tripInterpreter = FakeTripInterpretationEngine(scenario, replyForRequest = TestTripReplies::next),
        // 실제 OCR(ML Kit)만 연결했다. 요청 해석·음성은 담당 엔진 전달 전까지 대체 구현이다.
        ocr = MlKitOcrEngine(),
        speechOutput = FakeSpeechOutputEngine(scenario),
        speechRequiresMicrophone = model.isFile,
        targets = setOf(TEST_TARGET_PACKAGE, KorailFlowRules.PACKAGE),
        diagnosticSink = diagnostics,
        engineKind = ENGINE_KIND,
        devTools = DevTools(
            scenario = scenario,
            openTestTarget = { context ->
                context.startActivity(Intent(context, TestTargetActivity::class.java))
            },
            hud = { snapshot, now -> DiagnosticHud.format(snapshot, now, diagnostics.failed.value, ENGINE_KIND) },
        ),
    )
}

private const val TEST_TARGET_PACKAGE = "com.barohelp.app"
/** 진단 기록용: OCR은 실제, 해석·음성은 대체. */
private const val ENGINE_KIND = "OCR_REAL"
