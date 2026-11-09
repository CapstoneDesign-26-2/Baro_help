package com.barohelp.app

import android.content.Context
import android.content.Intent
import com.barohelp.app.dev.FakeAssistantEngine
import com.barohelp.app.dev.FakeSpeechRecognitionEngine
import com.barohelp.app.dev.TestTargetActivity
import com.barohelp.app.speech.WhisperSpeechRecognitionEngine
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow

/** 디버그 모델 파일이 있으면 Whisper를 사용한다. 도움 대상은 팀 소유 테스트 화면이다. */
fun createAppComponents(context: Context): AppComponents {
    val model = File(context.filesDir, "ggml-base.bin")
    val scenario = MutableStateFlow(DevScenario.SUCCESS)
    return AppComponents(
        speech = if (model.isFile) WhisperSpeechRecognitionEngine(model)
        else FakeSpeechRecognitionEngine(scenario),
        assistant = FakeAssistantEngine(scenario),
        targets = setOf(TEST_TARGET_PACKAGE),
        devTools = DevTools(
            scenario = scenario,
            openTestTarget = { context ->
                context.startActivity(Intent(context, TestTargetActivity::class.java))
            },
        ),
    )
}

private const val TEST_TARGET_PACKAGE = "com.barohelp.app"
