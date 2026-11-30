package com.barohelp.app

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
    fun 글_요청은_이해_확인과_질문을_거쳐_모드_선택에_도달한다() {
        click(string(R.string.start_help))
        typeRequest("부산 표 찾아 줘")
        click(string(R.string.send_request))

        waitFor(string(R.string.confirm_yes))
        click(string(R.string.confirm_yes))
        // 말하지 않은 시간은 묻지 않고 대상 앱 화면에서 고른다.
        selectPassengers()
        waitFor(string(R.string.plan_title))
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
    fun 모호한_취소는_결제_전인지_확인한_뒤_예매_조건_없이_모드를_고른다() {
        click(string(R.string.start_help))
        typeRequest("표 취소해 줘")
        click(string(R.string.send_request))
        waitFor("기차표 예매, 내 티켓 확인, 결제 전 예약 취소 중 어떤 도움이 필요하세요?")

        typeRequest("아직 결제 안 한 기차 예약 취소해 줘")
        click(string(R.string.condition_answer_send))
        waitFor("결제 전 예약 취소를 도와드릴까요?")
        click(string(R.string.confirm_yes))

        waitFor(string(R.string.choose_mode_title))
        rule.onNodeWithText(string(R.string.mode_guide)).assertIsDisplayed()
        assertEquals(HelpSessionState.ChooseMode, app.container.session.state.value)
    }

    @Test
    fun 모호한_요청의_작업_버튼은_다시_묻지_않고_취소_전용_모드_설명으로_이어진다() {
        click(string(R.string.start_help))
        typeRequest("표 취소해 줘")
        click(string(R.string.send_request))
        waitFor("결제 전 예약 취소")
        click("결제 전 예약 취소")

        waitFor(string(R.string.choose_mode_title))
        rule.onNodeWithText(string(R.string.mode_automate_detail_cancel)).assertIsDisplayed()
        assertEquals(HelpSessionState.ChooseMode, app.container.session.state.value)
    }

    @Test
    fun 예매_조건_수정에서_예약_취소로_바뀌면_새_목표를_확인한다() {
        click(string(R.string.start_help))
        typeRequest("부산 표")
        click(string(R.string.send_request))
        waitFor(string(R.string.confirm_yes))
        click(string(R.string.confirm_yes))
        selectPassengers()
        waitFor(string(R.string.plan_title))
        click(string(R.string.plan_fix))

        typeRequest("예매 말고 아직 결제 안 한 예약을 취소해 줘")
        click(string(R.string.send_request))
        waitFor("결제 전 예약 취소를 도와드릴까요?")
        click(string(R.string.confirm_yes))
        waitFor(string(R.string.choose_mode_title))
    }

    @Test
    fun 대체_음성은_부분_결과_뒤_요청으로_이어진다() {
        click(string(R.string.start_help))
        // 마이크 버튼은 설명으로 찾는다. 아래 글자는 버튼이 아닌 표시용이다.
        rule.onNodeWithContentDescription(string(R.string.speak_request)).performScrollTo().performClick()
        rule.waitForIdle()
        waitFor(string(R.string.finish_speaking))
        click(string(R.string.finish_speaking))
        waitFor(string(R.string.understood_label))
    }

    @Test
    fun 예시_문장으로_요청할_수_있다() {
        click(string(R.string.start_help))
        click(app.getString(R.string.request_example_label, string(R.string.request_example)))
        waitFor(string(R.string.understood_label))
    }

    @Test
    fun 실패_시나리오는_이유와_확인_버튼을_보여준다() {
        rule.runOnUiThread { app.container.devTools?.scenario?.value = DevScenario.FAILURE }
        click(string(R.string.start_help))
        typeRequest("요청")
        click(string(R.string.send_request))

        waitFor(string(R.string.result_failed_title))
        rule.onNodeWithText(string(R.string.failure_engine_failed)).assertIsDisplayed()
        click(string(R.string.confirm))
        rule.onNodeWithText(string(R.string.start_help)).assertIsDisplayed()
    }

    @Test
    fun 닫기는_진행을_버리고_입력_글도_남기지_않는다() {
        rule.runOnUiThread { app.container.devTools?.scenario?.value = DevScenario.DELAY }
        click(string(R.string.start_help))
        typeRequest("요청 글")
        click(string(R.string.send_request))
        waitFor(string(R.string.understanding_title))
        click(string(R.string.panel_close))

        rule.waitForIdle()
        assertEquals(HelpSessionState.Idle, app.container.session.state.value)

        click(string(R.string.start_help))
        rule.onAllNodes(hasText("요청 글")).assertCountEquals(0)
    }

    @Test
    fun 조건_수정은_다른_조건과_기본값을_유지하고_재확인한다() {
        click(string(R.string.start_help))
        typeRequest("부산 표")
        click(string(R.string.send_request))
        waitFor(string(R.string.confirm_yes)); click(string(R.string.confirm_yes))
        selectPassengers()
        waitFor(string(R.string.plan_title))
        rule.onAllNodes(hasText("일반실 (기본)")).assertCountEquals(0)
        click(string(R.string.plan_fix))
        waitFor(string(R.string.condition_edit_title))
        typeRequest("도착역은 대전")
        click(string(R.string.send_request))
        waitFor(string(R.string.plan_title))
        rule.onNodeWithText("서울 → 대전").performScrollTo().assertIsDisplayed()
        rule.onNode(hasText("시간은 코레일톡에서 고르기", substring = true)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun 승객_직접_입력은_합계_제한을_지키고_확인에는_추가_버튼이_없다() {
        click(string(R.string.start_help)); typeRequest("부산 표"); click(string(R.string.send_request))
        waitFor(string(R.string.confirm_yes)); click(string(R.string.confirm_yes))
        waitFor("승객 수를 선택해 주세요")
        rule.onNodeWithText(string(R.string.passenger_confirm)).assertIsNotEnabled()
        repeat(8) { changePassenger("어른", true) }
        changePassenger("경로", true)
        rule.onNodeWithContentDescription(app.getString(R.string.passenger_add, "어른")).assertIsNotEnabled()
        rule.onNodeWithContentDescription(app.getString(R.string.passenger_add, "경로")).assertIsNotEnabled()
        click(string(R.string.passenger_confirm))
        waitFor(string(R.string.plan_title))
        rule.onNodeWithText("어른 8명 · 경로 1명").performScrollTo().assertIsDisplayed()
        rule.onAllNodes(hasText("일반실 (기본)")).assertCountEquals(0)
        rule.onAllNodes(hasText("승객 수 변경")).assertCountEquals(0)
        rule.onAllNodes(hasText("세부 조건 보기")).assertCountEquals(0)
        rule.onNodeWithText(string(R.string.plan_fix)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(string(R.string.confirm_yes)).performScrollTo().assertIsDisplayed()
    }

    private fun changePassenger(label: String, add: Boolean) {
        val id = if (add) R.string.passenger_add else R.string.passenger_remove
        rule.onNodeWithContentDescription(app.getString(id, label)).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun selectPassengers() {
        waitFor("승객 수를 선택해 주세요")
        changePassenger("어른", true)
        click(string(R.string.passenger_confirm))
    }

    private fun typeRequest(text: String) {
        rule.onNode(hasSetTextAction()).performTextInput(text)
        rule.waitForIdle()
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
