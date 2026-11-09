package com.barohelp.app

import android.app.Application
import android.content.Context
import com.barohelp.app.accessibility.AccessibilityScreenGateway
import com.barohelp.app.engine.AssistantEngine
import com.barohelp.app.engine.SpeechRecognitionEngine
import com.barohelp.app.session.HelpSessionController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

class BaroHelpApplication : Application() {
    val container: AppContainer by lazy { AppContainer(createAppComponents(this)) }
}

/** 빌드 변형별로 다른 부분. `createAppComponents`는 debug/release source set에 있다. */
class AppComponents(
    val speech: SpeechRecognitionEngine,
    val assistant: AssistantEngine,
    /** 도움을 허용한 앱 패키지. */
    val targets: Set<String>,
    val devTools: DevTools?,
)

/** 개발 빌드에서만 있다. 값이 있으면 화면에 실제 기능 미연결을 표시한다. */
class DevTools(
    val scenario: MutableStateFlow<DevScenario>,
    val openTestTarget: (Context) -> Unit,
)

enum class DevScenario { SUCCESS, DELAY, TIMEOUT, FAILURE, UNSUPPORTED }

/** 앱 전체에서 하나만 있는 객체들. Activity와 접근성 서비스가 함께 쓴다. */
class AppContainer(components: AppComponents) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val devTools: DevTools? = components.devTools
    val appForeground = MutableStateFlow(false)
    val screenGateway = AccessibilityScreenGateway(components.targets, appForeground)
    val session = HelpSessionController(
        scope = scope,
        speech = components.speech,
        assistant = components.assistant,
        screen = screenGateway,
    )
}
