package com.barohelp.app

import android.app.Application
import com.barohelp.app.accessibility.AccessibilityScreenGateway
import com.barohelp.app.session.HelpSessionController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

class BaroHelpApplication : Application() {
    val container: AppContainer by lazy { AppContainer(createAppComponents()) }
}

/** 수동 의존성 구성. 세션은 프로세스 수명 동안 Activity와 접근성 서비스가 함께 사용한다. */
class AppContainer(components: AppComponents) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val devTools: DevTools? = components.devTools
    val ocr = components.ocr
    val appForeground = MutableStateFlow(false)
    val screenGateway = AccessibilityScreenGateway(components.targets, appForeground)
    val session = HelpSessionController(
        scope = scope,
        speech = components.speech,
        assistant = components.assistant,
        screen = screenGateway,
    )
}
