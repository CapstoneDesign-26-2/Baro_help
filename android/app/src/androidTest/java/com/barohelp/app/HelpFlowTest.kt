package com.barohelp.app

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.barohelp.app.session.FailureReason
import com.barohelp.app.session.HelpSessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 대체 엔진을 쓰는 화면-세션 연결 검증. 실제 음성·AI 품질의 증거가 아니다. */
@RunWith(AndroidJUnit4::class)
class HelpFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val app
        get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as BaroHelpApplication

    @Before
    fun resetSession() {
        rule.runOnUiThread {
            app.container.session.stop()
            app.container.session.reset()
            app.container.devTools?.scenario?.value = DevScenario.SUCCESS
        }
    }

    @Test
    fun 글_요청은_질문과_확인을_거쳐_모드_선택에_도달한다() {
        click(string(R.string.start_help))
        rule.onNode(hasText(string(R.string.write_request))).performTextInput("부산 표 찾아 줘")
        click(string(R.string.send_request))

        waitFor("둘이")
        click("둘이")
        waitFor(string(R.string.confirm_yes))
        click(string(R.string.confirm_yes))

        waitFor(string(R.string.choose_mode_title))
        click(string(R.string.mode_guide))

        rule.runOnIdle {
            val state = app.container.session.state.value
            val expected = if (app.container.screenGateway.connected.value) {
                state is HelpSessionState.Assisting
            } else {
                state == HelpSessionState.Failed(FailureReason.ACCESSIBILITY_OFF, null, duringAssistance = false)
            }
            assertTrue("unexpected state: $state", expected)
        }
    }

    @Test
    fun 대체_음성은_부분_결과_뒤_요청으로_이어진다() {
        click(string(R.string.start_help))
        click(string(R.string.speak_request))
        waitFor(string(R.string.finish_speaking))
        click(string(R.string.finish_speaking))
        waitFor("둘이")
    }

    @Test
    fun 실패_시나리오는_이유와_확인_버튼을_보여준다() {
        rule.runOnUiThread { app.container.devTools?.scenario?.value = DevScenario.FAILURE }
        click(string(R.string.start_help))
        rule.onNode(hasText(string(R.string.write_request))).performTextInput("요청")
        click(string(R.string.send_request))

        waitFor(string(R.string.result_failed_title))
        rule.onNodeWithText(string(R.string.failure_engine_failed)).assertIsDisplayed()
        click(string(R.string.confirm))
        rule.onNodeWithText(string(R.string.start_help)).assertIsDisplayed()
    }

    @Test
    fun 그만하기는_세션을_중단한다() {
        rule.runOnUiThread { app.container.devTools?.scenario?.value = DevScenario.DELAY }
        click(string(R.string.start_help))
        rule.onNode(hasText(string(R.string.write_request))).performTextInput("요청")
        click(string(R.string.send_request))
        waitFor(string(R.string.understanding_title))
        click(string(R.string.stop_help))

        waitFor(string(R.string.result_stopped_title))
        assertEquals(
            HelpSessionState.Stopped(duringAssistance = false),
            app.container.session.state.value,
        )

        // 지난 요청 글이 다음 세션의 입력에 남지 않는다.
        click(string(R.string.confirm))
        click(string(R.string.start_help))
        rule.onAllNodes(hasText("요청")).assertCountEquals(0)
    }

    private fun string(id: Int): String = app.getString(id)

    private fun click(text: String) {
        rule.onNodeWithText(text).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun waitFor(text: String) {
        rule.waitUntil(WAIT_MILLIS) {
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private companion object {
        const val WAIT_MILLIS = 10_000L
    }
}
