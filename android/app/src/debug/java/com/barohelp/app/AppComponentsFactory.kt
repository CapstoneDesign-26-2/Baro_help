package com.barohelp.app

import android.content.Intent
import com.barohelp.app.dev.TestTargetRules
import com.barohelp.app.dev.TestTripReplies
import com.barohelp.app.dev.FakeSpeechRecognitionEngine
import com.barohelp.app.dev.FakeTripInterpretationEngine
import com.barohelp.app.dev.FakeOcrEngine
import com.barohelp.app.dev.FakeSpeechOutputEngine
import com.barohelp.app.dev.TestTargetActivity
import kotlinx.coroutines.flow.MutableStateFlow

/** 개발 빌드는 대체 엔진과 팀 소유 테스트 화면만 도움 대상으로 사용한다. */
fun createAppComponents(): AppComponents {
    val scenario = MutableStateFlow(DevScenario.SUCCESS)
    return AppComponents(
        speech = FakeSpeechRecognitionEngine(scenario),
        rules = TestTargetRules,
        tripInterpreter = FakeTripInterpretationEngine(scenario, replyForRequest = TestTripReplies::next),
        ocr = FakeOcrEngine(scenario),
        speechOutput = FakeSpeechOutputEngine(scenario),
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
