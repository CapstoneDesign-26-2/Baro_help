package com.barohelp.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Build
import android.widget.Toast
import com.barohelp.app.diagnostics.DiagnosticSink
import com.barohelp.app.diagnostics.DiagnosticSnapshot
import com.barohelp.app.diagnostics.SessionDiagnostics
import com.barohelp.app.accessibility.OcrTiming
import com.barohelp.app.engine.EngineError
import com.barohelp.app.accessibility.AccessibilityScreenGateway
import com.barohelp.app.engine.SpeechRecognitionEngine
import com.barohelp.app.engine.TripInterpretationEngine
import com.barohelp.app.engine.OcrEngine
import com.barohelp.app.engine.SpeechOutputEngine
import com.barohelp.app.session.HelpFlowRules
import com.barohelp.app.session.HelpSessionController
import com.barohelp.app.session.SessionTiming
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class BaroHelpApplication : Application() {
    val container: AppContainer by lazy {
        AppContainer(createAppComponents(this), getSharedPreferences("app_settings", Context.MODE_PRIVATE), processInfo()) {
            Toast.makeText(this, R.string.speech_output_failed, Toast.LENGTH_LONG).show()
        }
    }

    /** 빌드·OS 구분용 값만 남긴다. 기기 식별번호·계정은 읽지 않는다. */
    private fun processInfo(): List<Pair<String, Any?>> {
        val info = runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
        @Suppress("DEPRECATION")
        val versionCode = if (Build.VERSION.SDK_INT >= 28) info?.longVersionCode else info?.versionCode?.toLong()
        return listOf(
            "versionName" to info?.versionName,
            "versionCode" to versionCode,
            "installedAt" to info?.lastUpdateTime,
            "sdk" to Build.VERSION.SDK_INT,
            "osRelease" to Build.VERSION.RELEASE,
            "model" to Build.MODEL?.replace(' ', '_'),
            "debuggable" to ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0),
        )
    }
}

/** 빌드 변형별로 다른 부분. `createAppComponents`는 debug/release source set에 있다. */
class AppComponents(
    val speech: SpeechRecognitionEngine,
    val rules: HelpFlowRules,
    val tripInterpreter: TripInterpretationEngine,
    val ocr: OcrEngine,
    val speechOutput: SpeechOutputEngine,
    /** 도움을 허용한 앱 패키지. */
    val targets: Set<String>,
    val devTools: DevTools?,
    /** 실제 마이크를 사용하는 STT 구현은 true. 대체 음성만 false로 구성한다. */
    val speechRequiresMicrophone: Boolean = true,
    val sessionTiming: SessionTiming = SessionTiming(),
    val ocrTiming: OcrTiming = OcrTiming(),
    /** debug만 파일 writer를 연결한다. release는 null이며 진단을 기록하지 않는다. */
    val diagnosticSink: DiagnosticSink? = null,
    /** 진단 기록용 엔진 구분: REAL, FAKE, NOT_AVAILABLE. */
    val engineKind: String = "REAL",
)

/** 개발 빌드의 테스트 화면 진입과 대체 응답 선택에 사용한다. */
class DevTools(
    val scenario: MutableStateFlow<DevScenario>,
    val openTestTarget: (Context) -> Unit,
    /** debug 현재 상태 표시 문구. 스냅샷과 같은 단조 시각을 받아 표시만 만든다. */
    val hud: ((DiagnosticSnapshot, Long) -> String?)? = null,
    /** adb로 켠 동안만 진단에 요청·모델 원문과 해석값을 남긴다(2026-11-10 사용자 결정). 기본 꺼짐. */
    val rawTextLogging: MutableStateFlow<Boolean>? = null,
    /** 진단 허브가 만들어진 뒤 debug 구성 요소(해석 기록 등)에 넘긴다. */
    val onDiagnosticsReady: (SessionDiagnostics) -> Unit = {},
)

enum class DevScenario { SUCCESS, DELAY, TIMEOUT, FAILURE, UNSUPPORTED }

/** 앱 전체에서 하나만 있는 객체들. Activity와 접근성 서비스가 함께 쓴다. */
class AppContainer(
    components: AppComponents,
    private val preferences: SharedPreferences? = null,
    processInfo: List<Pair<String, Any?>> = emptyList(),
    onSpeechOutputFailure: (EngineError) -> Unit = {},
) {
    private val floatingButtonPreference = MutableStateFlow(preferences?.getBoolean("floating_button_enabled", true) ?: true)
    val floatingButtonEnabled = floatingButtonPreference.asStateFlow()

    fun setFloatingButtonEnabled(enabled: Boolean) {
        preferences?.edit()?.putBoolean("floating_button_enabled", enabled)?.apply()
        floatingButtonPreference.value = enabled
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 세션·게이트웨이가 공유한다. 화면 원문은 받지 않는다. 요청·모델 원문은 debug 스위치를 켠 동안만 남는다. */
    val diagnostics = SessionDiagnostics(components.diagnosticSink,
        rawTextEnabled = { components.devTools?.rawTextLogging?.value == true })

    init {
        val session = components.sessionTiming
        val ocr = components.ocrTiming
        diagnostics.event("process.start", *processInfo.toTypedArray(),
            "engineKind" to components.engineKind, "targetCount" to components.targets.size,
            "rawText" to (components.devTools?.rawTextLogging?.value == true),
            "targetWaitMs" to session.targetWaitMillis, "progressTimeoutMs" to session.progressTimeoutMillis,
            "maxSteps" to session.maxSteps, "screenReadRetryCount" to session.screenReadRetryCount,
            "screenReadRetryDelayMs" to session.screenReadRetryDelayMillis, "actionDelayMs" to session.actionDelayMillis,
            "captureTimeoutMs" to ocr.captureTimeoutMillis, "recognitionTimeoutMs" to ocr.recognitionTimeoutMillis,
            "ocrMaxAgeMs" to ocr.resultMaxAgeMillis)
        components.devTools?.onDiagnosticsReady?.invoke(diagnostics)
    }

    val devTools: DevTools? = components.devTools
    val speechRequiresMicrophone = components.speechRequiresMicrophone
    val tripInterpreter = components.tripInterpreter
    val ocr = components.ocr
    val speechOutput = components.speechOutput
    val appForeground = MutableStateFlow(false)
    val screenGateway = AccessibilityScreenGateway(components.targets, appForeground, components.ocr, components.ocrTiming, diagnostics)
    val session = HelpSessionController(
        scope = scope,
        speech = components.speech,
        interpreter = components.tripInterpreter,
        rules = components.rules,
        screen = screenGateway,
        timing = components.sessionTiming,
        speechOutput = components.speechOutput,
        onSpeechOutputFailure = onSpeechOutputFailure,
        diagnostics = diagnostics,
    )
}
