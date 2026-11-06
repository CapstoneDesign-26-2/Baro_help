package com.barohelp.app

import android.content.Intent
import android.content.Context
import com.barohelp.app.dev.TestTargetRules
import com.barohelp.app.dev.TestTripReplies
import com.barohelp.app.dev.FakeSpeechRecognitionEngine
import com.barohelp.app.dev.FakeTripInterpretationEngine
import com.barohelp.app.dev.FakeOcrEngine
import com.barohelp.app.dev.FakeSpeechOutputEngine
import com.barohelp.app.dev.TestTargetActivity
import com.barohelp.app.korail.KorailFlowRules
import com.barohelp.app.session.HelpFlowRules
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.engine.TripConditions
import kotlinx.coroutines.flow.MutableStateFlow

/** 개발 빌드는 대체 엔진과 팀 소유 테스트 화면만 도움 대상으로 사용한다. */
fun createAppComponents(context: Context): AppComponents {
    val scenario = MutableStateFlow(DevScenario.SUCCESS)
    val korail = KorailFlowRules(diagnostic = { android.util.Log.d("BaroKorail", it) })
    return AppComponents(
        speech = FakeSpeechRecognitionEngine(scenario),
        rules = object : HelpFlowRules {
            override fun nextStep(conditions: TripConditions, observation: ScreenObservation) =
                if (observation.packageName == TEST_TARGET_PACKAGE) TestTargetRules.nextStep(conditions, observation)
                else korail.nextStep(conditions, observation)
            override fun needsOcr(observation: ScreenObservation) = korail.needsOcr(observation)
            override fun reset() = korail.reset()
        },
        tripInterpreter = FakeTripInterpretationEngine(scenario, replyForRequest = TestTripReplies::next),
        ocr = FakeOcrEngine(scenario),
        speechOutput = FakeSpeechOutputEngine(scenario),
        speechRequiresMicrophone = false,
        targets = setOf(TEST_TARGET_PACKAGE, KorailFlowRules.PACKAGE),
        devTools = DevTools(
            scenario = scenario,
            openTestTarget = { context ->
                context.startActivity(Intent(context, TestTargetActivity::class.java))
            },
        ),
    )
}

private const val TEST_TARGET_PACKAGE = "com.barohelp.app"
