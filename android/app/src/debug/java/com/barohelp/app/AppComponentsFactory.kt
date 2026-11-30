package com.barohelp.app

import android.content.Intent
import android.content.Context
import com.barohelp.app.dev.TestTargetRules
import com.barohelp.app.dev.TestTripReplies
import com.barohelp.app.dev.FakeSpeechRecognitionEngine
import com.barohelp.app.dev.FakeTripInterpretationEngine
import com.barohelp.app.ai.GemmaTripInterpreter
import com.barohelp.app.ocr.MlKitOcrEngine
import com.barohelp.app.dev.TestTargetActivity
import com.barohelp.app.dev.DiagnosticFileWriter
import com.barohelp.app.dev.DiagnosticHud
import com.barohelp.app.dev.DebugCommandReceiver
import com.barohelp.app.dev.TracingTripInterpreter
import com.barohelp.app.korail.KorailFlowRules
import com.barohelp.app.session.HelpFlowRules
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripInterpretationEngine
import com.barohelp.app.engine.TripInterpretationRequest
import com.barohelp.app.engine.TripTask
import com.barohelp.app.session.SessionTiming
import com.barohelp.app.speech.WhisperNative
import com.barohelp.app.speech.WhisperSpeechRecognitionEngine
import com.barohelp.app.speech.AndroidSpeechOutputEngine
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/** 개발 빌드는 대체 엔진과 팀 소유 테스트 화면만 도움 대상으로 사용한다. */
fun createAppComponents(context: Context): AppComponents {
    // 모델 파일이 있어도 네이티브 라이브러리 없이 빌드했으면(whisperCppDir 미지정) 대체 엔진을 쓴다.
    val whisperModel = File(context.filesDir, "ggml-base.bin")
    val whisperReady = whisperModel.isFile && WhisperNative.available
    val scenario = MutableStateFlow(DevScenario.SUCCESS)
    val korail = KorailFlowRules(diagnostic = { android.util.Log.d("BaroKorail", it) })
    // 앱 내부 저장소에만 쓴다. 확인: adb exec-out run-as com.barohelp.app ls files/diagnostics
    val diagnostics = DiagnosticFileWriter(
        File(context.filesDir, "diagnostics"),
        processTag = "p${android.os.Process.myPid()}",
        onIoFailure = { code -> android.util.Log.w("BaroDiag", code) },
    )
    // 기기에 모델 파일이 있으면 실제 해석(Gemma), 없으면 대체 엔진. 모델 배치: adb push → 앱 전용 외부 저장소.
    // connectedDebugAndroidTest는 앱을 지우며 모델도 지우므로 대체 구성 전용 테스트(HelpFlowTest)는 그대로 돈다.
    val gemmaModel = context.getExternalFilesDir(null)?.let { File(it, MODEL_FILE) }?.takeIf { it.isFile }
    val engineKind = (if (gemmaModel != null) "OCR_AI_TTS_REAL" else "OCR_TTS_REAL") +
        if (whisperReady) "_STT_REAL" else ""
    // 원문 기록 스위치: 기본 꺼짐, adb 명령(DebugCommandReceiver)으로 켜고 끈다. 재설치(install -r)·재시작 뒤에도 유지된다.
    val rawText = MutableStateFlow(
        context.getSharedPreferences(DebugCommandReceiver.PREFS, Context.MODE_PRIVATE)
            .getBoolean(DebugCommandReceiver.KEY_RAW_TEXT, false),
    )
    // 실제 모델은 엔진 내부를 바꾸지 않고 감싸서 백엔드·출력 길이(원문 기록을 켜면 모델 원문)를 진단에 남긴다.
    val traced = gemmaModel?.let { file ->
        val gemma = GemmaTripInterpreter(file.path, context.cacheDir.path)
        TracingTripInterpreter(gemma, rawOutput = { gemma.lastRawOutput }, backend = { gemma.backendName })
    }
    val fixedReplies = FakeTripInterpretationEngine(scenario, replyForRequest = TestTripReplies::next)
    // 고정 응답 스위치(DebugCommandReceiver `fixed-replies`): 모델 파일이 있어도 요청 해석만 응답표로 바꾼다. 기본 꺼짐.
    DebugCommandReceiver.fixedReplies.value = context.getSharedPreferences(DebugCommandReceiver.PREFS, Context.MODE_PRIVATE)
        .getBoolean(DebugCommandReceiver.KEY_FIXED_REPLIES, false)
    val interpreter = traced?.let { real ->
        object : TripInterpretationEngine {
            override suspend fun interpret(request: TripInterpretationRequest) =
                if (DebugCommandReceiver.fixedReplies.value) fixedReplies.interpret(request) else real.interpret(request)
        }
    } ?: fixedReplies
    return AppComponents(
        speech = if (whisperReady) WhisperSpeechRecognitionEngine(whisperModel)
        else FakeSpeechRecognitionEngine(scenario),
        rules = object : HelpFlowRules {
            override fun nextStep(conditions: TripConditions, observation: ScreenObservation) =
                if (observation.packageName == TEST_TARGET_PACKAGE) TestTargetRules.nextStep(conditions, observation)
                else korail.nextStep(conditions, observation)
            override fun nextStep(task: TripTask, ticket: TripConditions, observation: ScreenObservation) = korail.nextStep(task, ticket, observation)
            override fun needsOcr(observation: ScreenObservation) = korail.needsOcr(observation)
            override fun reset() = korail.reset()
            override fun commit() = korail.commit()
            override fun screenKind(observation: ScreenObservation) =
                if (observation.packageName == TEST_TARGET_PACKAGE) "testtarget" else korail.screenKind(observation)
        },
        tripInterpreter = interpreter,
        // OCR(ML Kit)·TTS(기기 기본 TTS)와 요청 해석(Gemma, 모델 있을 때)은 실제, STT는 Whisper 모델이 있으면 실제 음성을 사용한다.
        ocr = MlKitOcrEngine(),
        speechOutput = AndroidSpeechOutputEngine(context),
        speechRequiresMicrophone = whisperReady,
        targets = setOf(TEST_TARGET_PACKAGE, KorailFlowRules.PACKAGE),
        diagnosticSink = diagnostics,
        engineKind = engineKind,
        // 갤탭에서 모델 로딩이 끝난 뒤에도 8초 해석 제한에 걸렸다. 실제 모델만 여유를 주고 실측으로 재조정한다.
        sessionTiming = if (gemmaModel != null) SessionTiming(assistantTimeoutMillis = 40_000) else SessionTiming(),
        devTools = DevTools(
            scenario = scenario,
            openTestTarget = { context ->
                context.startActivity(Intent(context, TestTargetActivity::class.java))
            },
            hud = { snapshot, now -> DiagnosticHud.format(snapshot, now, diagnostics.failed.value, engineKind, rawText.value) },
            rawTextLogging = rawText,
            onDiagnosticsReady = { traced?.diagnostics = it },
        ),
    )
}

private const val TEST_TARGET_PACKAGE = "com.barohelp.app"
private const val MODEL_FILE = "gemma-4-E2B-it.litertlm"
