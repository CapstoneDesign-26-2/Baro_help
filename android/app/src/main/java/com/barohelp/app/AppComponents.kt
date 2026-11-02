package com.barohelp.app

import android.content.Context
import com.barohelp.app.accessibility.ScreenTarget
import com.barohelp.app.model.AssistantEngine
import com.barohelp.app.perception.OcrEngine
import com.barohelp.app.speech.SpeechRecognitionEngine
import kotlinx.coroutines.flow.MutableStateFlow

/** 빌드 변형별로 선택되는 기능 구현. `createAppComponents`는 debug/release source set에 있다. */
class AppComponents(
    val speech: SpeechRecognitionEngine,
    val ocr: OcrEngine,
    val assistant: AssistantEngine,
    val targets: List<ScreenTarget>,
    val devTools: DevTools?,
)

/** 개발 빌드에서만 제공된다. 값이 있으면 화면에 실제 기능 미연결을 표시한다. */
class DevTools(
    val scenario: MutableStateFlow<DevScenario>,
    val openTestTarget: (Context) -> Unit,
)

enum class DevScenario { SUCCESS, DELAY, TIMEOUT, FAILURE, UNSUPPORTED }
