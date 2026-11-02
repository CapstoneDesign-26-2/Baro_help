@file:OptIn(ExperimentalCoroutinesApi::class)

package com.barohelp.app.session

import com.barohelp.app.accessibility.ScreenGateway
import com.barohelp.app.accessibility.TapResult
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.AssistantEngine
import com.barohelp.app.engine.AssistantReply
import com.barohelp.app.engine.AssistantRequest
import com.barohelp.app.engine.ClarifyOption
import com.barohelp.app.engine.ExpectedChange
import com.barohelp.app.engine.HelpMode
import com.barohelp.app.engine.PlanRow
import com.barohelp.app.accessibility.ObservedNode
import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.accessibility.TargetRef
import com.barohelp.app.engine.SpeechEvent
import com.barohelp.app.engine.SpeechRecognition
import com.barohelp.app.engine.SpeechRecognitionEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HelpSessionControllerTest {
    private val timing = SessionTiming(
        assistantTimeoutMillis = 1_000,
        speechTimeoutMillis = 1_000,
        targetWaitMillis = 1_000,
        actionDelayMillis = 100,
        progressTimeoutMillis = 500,
        maxSteps = 5,
    )

    @Test
    fun `글 요청은 이해 확인 질문 조건 확인을 거쳐 모드 선택까지 이동한다`() = runTest {
        val assistant = ScriptedAssistant { request ->
            when {
                !request.goalConfirmed -> AssistantReply.ConfirmGoal("요약", listOf("부산"))
                request.answers.isEmpty() -> AssistantReply.Clarify("몇 분?", listOf(ONE), "참고", 1, 2)
                else -> AssistantReply.ConfirmPlan(PLAN)
            }
        }
        val session = controller(assistant)

        session.begin()
        session.submitText("  부산 표  ")
        runCurrent()
        assertEquals(
            HelpSessionState.ConfirmGoal("부산 표", AssistantReply.ConfirmGoal("요약", listOf("부산"))),
            session.state.value,
        )

        session.confirmGoal(true)
        runCurrent()
        assertEquals(
            HelpSessionState.Question(AssistantReply.Clarify("몇 분?", listOf(ONE), "참고", 1, 2)),
            session.state.value,
        )

        session.answerQuestion(ONE.label)
        runCurrent()
        assertEquals(HelpSessionState.ConfirmPlan(AssistantReply.ConfirmPlan(PLAN)), session.state.value)

        session.confirmPlan(true)
        assertEquals(HelpSessionState.ChooseMode, session.state.value)
        assertEquals(listOf(ONE.label), assistant.requests.last().answers.map { it.answer })
    }

    @Test
    fun `조건 확인에서 고치면 답을 버리고 질문부터 다시 받는다`() = runTest {
        val assistant = ScriptedAssistant { request ->
            when {
                !request.goalConfirmed -> AssistantReply.ConfirmGoal("요약")
                request.answers.isEmpty() -> AssistantReply.Clarify("몇 분?", listOf(ONE))
                else -> AssistantReply.ConfirmPlan(PLAN)
            }
        }
        val session = controller(assistant)
        session.begin()
        session.submitText("요청")
        runCurrent()
        session.confirmGoal(true)
        runCurrent()
        session.answerQuestion(ONE.label)
        runCurrent()

        session.confirmPlan(false)
        runCurrent()

        assertTrue(session.state.value is HelpSessionState.Question)
        assertTrue(assistant.requests.last().answers.isEmpty())
    }

    @Test
    fun `확인 순서를 어긴 제안은 멈춘다`() = runTest {
        val early = controller(ScriptedAssistant { AssistantReply.ConfirmPlan(PLAN) })
        early.begin()
        early.submitText("요청")
        runCurrent()
        assertEquals(HelpSessionState.Failed(FailureReason.INVALID_PROPOSAL, null, false), early.state.value)

        val repeated = controller(ScriptedAssistant { AssistantReply.ConfirmGoal("요약") })
        repeated.begin()
        repeated.submitText("요청")
        runCurrent()
        repeated.confirmGoal(true)
        runCurrent()
        assertEquals(HelpSessionState.Failed(FailureReason.INVALID_PROPOSAL, null, false), repeated.state.value)
    }

    @Test
    fun `빈 글은 제출되지 않고 없는 선택지는 무시한다`() = runTest {
        val assistant = ScriptedAssistant { request ->
            if (request.goalConfirmed) AssistantReply.Clarify("몇 분?", listOf(ONE)) else AssistantReply.ConfirmGoal("요약")
        }
        val session = controller(assistant)

        session.begin()
        session.submitText("   ")
        assertEquals(HelpSessionState.Input(isRetry = false), session.state.value)

        session.submitText("요청")
        runCurrent()
        session.confirmGoal(true)
        runCurrent()
        session.answerQuestion("둘이")
        runCurrent()
        assertTrue(session.state.value is HelpSessionState.Question)
        assertEquals(2, assistant.requests.size)
    }

    @Test
    fun `이해 확인을 거절하면 재입력으로 돌아간다`() = runTest {
        val session = controller(ScriptedAssistant { AssistantReply.ConfirmGoal("요약") })
        session.begin()
        session.submitText("요청")
        runCurrent()

        session.confirmGoal(false)

        assertEquals(HelpSessionState.Input(isRetry = true), session.state.value)
    }

    @Test
    fun `진행 중 중복 제출은 한 번만 요청한다`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val assistant = ScriptedAssistant {
            gate.await()
            AssistantReply.ConfirmGoal("요약")
        }
        val session = controller(assistant)

        session.begin()
        session.submitText("요청")
        session.submitText("요청")
        runCurrent()
        assertEquals(1, assistant.requests.size)
        gate.complete(Unit)
        runCurrent()
        assertTrue(session.state.value is HelpSessionState.ConfirmGoal)
        assertEquals(1, assistant.requests.size)
    }

    @Test
    fun `중단 뒤 도착한 늦은 응답은 버린다`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val assistant = object : AssistantEngine {
            override suspend fun respond(request: AssistantRequest): EngineResult<AssistantReply> =
                withContext(NonCancellable) {
                    gate.await()
                    EngineResult.Success(AssistantReply.ConfirmGoal("늦은 요약"))
                }
        }
        val session = controller(assistant)

        session.begin()
        session.submitText("요청")
        runCurrent()
        session.stop()
        gate.complete(Unit)
        settle()

        assertEquals(HelpSessionState.Idle, session.state.value)
    }

    @Test
    fun `응답이 없으면 시간 초과로 실패한다`() = runTest {
        val session = controller(ScriptedAssistant { awaitCancellation() })

        session.begin()
        session.submitText("요청")
        advanceTimeBy(timing.assistantTimeoutMillis + 1)
        runCurrent()

        assertEquals(
            HelpSessionState.Failed(FailureReason.ENGINE_TIMEOUT, null, duringAssistance = false),
            session.state.value,
        )
    }

    @Test
    fun `엔진 실패와 지원 불가를 구분한다`() = runTest {
        val failing = controller(object : AssistantEngine {
            override suspend fun respond(request: AssistantRequest) =
                EngineResult.Failure(EngineError.NOT_AVAILABLE)
        })
        failing.begin()
        failing.submitText("요청")
        runCurrent()
        assertEquals(
            HelpSessionState.Failed(FailureReason.ENGINE_NOT_AVAILABLE, null, false),
            failing.state.value,
        )

        val unsupported = controller(ScriptedAssistant { AssistantReply.Unsupported("불가") })
        unsupported.begin()
        unsupported.submitText("요청")
        runCurrent()
        assertEquals(
            HelpSessionState.Failed(FailureReason.UNSUPPORTED_REQUEST, "불가", false),
            unsupported.state.value,
        )
    }

    @Test
    fun `음성은 부분 결과를 보여주고 확정문을 요청으로 사용한다`() = runTest {
        val speech = ControlledSpeech()
        val assistant = ScriptedAssistant { AssistantReply.ConfirmGoal("요약") }
        val session = controller(assistant, speech = speech)

        session.begin()
        session.startVoice()
        runCurrent()
        speech.events.emit(SpeechEvent.Partial("부산"))
        runCurrent()
        assertEquals(HelpSessionState.Listening("부산"), session.state.value)

        speech.events.emit(SpeechEvent.Final("부산 표"))
        runCurrent()
        assertEquals(
            HelpSessionState.ConfirmGoal("부산 표", AssistantReply.ConfirmGoal("요약")),
            session.state.value,
        )
    }

    @Test
    fun `다 말했어요는 엔진에 전달된다`() = runTest {
        val speech = ControlledSpeech()
        val session = controller(ScriptedAssistant { AssistantReply.ConfirmGoal("요약") }, speech = speech)

        session.begin()
        session.startVoice()
        runCurrent()
        session.finishVoice()

        assertEquals(1, speech.finishCount)
    }

    @Test
    fun `음성 취소는 입력으로 돌아가고 이후 결과를 무시한다`() = runTest {
        val speech = ControlledSpeech()
        val assistant = ScriptedAssistant { AssistantReply.ConfirmGoal("요약") }
        val session = controller(assistant, speech = speech)

        session.begin()
        session.startVoice()
        runCurrent()
        session.cancelVoice()
        speech.events.emit(SpeechEvent.Final("늦은 결과"))
        runCurrent()

        assertEquals(HelpSessionState.Input(isRetry = false), session.state.value)
        assertTrue(assistant.requests.isEmpty())
    }

    @Test
    fun `음성 실패는 실패 상태로 끝난다`() = runTest {
        val speech = ControlledSpeech()
        val session = controller(ScriptedAssistant { AssistantReply.ConfirmGoal("요약") }, speech = speech)

        session.begin()
        session.startVoice()
        runCurrent()
        speech.events.emit(SpeechEvent.Failed(EngineError.FAILED))
        runCurrent()

        assertEquals(HelpSessionState.Failed(FailureReason.ENGINE_FAILED, null, false), session.state.value)
    }

    @Test
    fun `대신 하기는 한 동작씩 실행하고 새 관찰로 진척을 확인한다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        screen.onPerform = { screen.show(observation("부산", "도착역: 부산")) }
        val assistant = ScriptedAssistant { request ->
            if (request.observation?.hasText("도착역: 부산") == true) {
                AssistantReply.Finished("끝")
            } else {
                action("부산", "도착역: 부산")
            }
        }
        val session = readyToChoose(assistant, screen)

        session.chooseMode(HelpMode.AUTOMATE)
        runCurrent()
        assertTrue(session.state.value is HelpSessionState.Automating)
        assertTrue(screen.commands.isEmpty())

        settle()
        assertEquals(1, screen.commands.size)
        assertEquals(HelpSessionState.Completed("끝"), session.state.value)
    }

    @Test
    fun `중단하면 대기 중인 동작을 실행하지 않는다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val session = readyToChoose(ScriptedAssistant { action("부산", "도착역: 부산") }, screen)

        session.chooseMode(HelpMode.AUTOMATE)
        runCurrent()
        session.stop()
        settle()

        assertTrue(screen.commands.isEmpty())
        assertEquals(HelpSessionState.Stopped, session.state.value)
    }

    @Test
    fun `제안을 기다리는 동안 화면이 바뀌면 옛 제안을 실행하지 않고 다시 묻는다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val gate = CompletableDeferred<Unit>()
        val assistant = ScriptedAssistant { request ->
            if (request.observation?.hasText("새 화면") == true) {
                AssistantReply.Finished("끝")
            } else {
                gate.await()
                action("부산", "도착역: 부산")
            }
        }
        val session = readyToChoose(assistant, screen)

        session.chooseMode(HelpMode.AUTOMATE)
        runCurrent()
        screen.show(observation("부산", "새 화면"))
        gate.complete(Unit)
        settle()

        assertTrue(screen.commands.isEmpty())
        assertEquals(HelpSessionState.Completed("끝"), session.state.value)
    }

    @Test
    fun `실행 직전 화면이 바뀌었다는 응답이면 다시 묻는다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        screen.result = TapResult.SCREEN_CHANGED
        var asked = 0
        val session = readyToChoose(
            ScriptedAssistant {
                asked++
                if (asked == 1) action("부산", "도착역: 부산") else AssistantReply.Finished("끝")
            },
            screen,
        )

        session.chooseMode(HelpMode.AUTOMATE)
        settle()

        assertEquals(2, asked)
        assertEquals(HelpSessionState.Completed("끝"), session.state.value)
    }

    @Test
    fun `기대 조건이 이미 충족된 제안은 누르지 않는다`() = runTest {
        val screen = FakeScreen(observation("부산", "도착역: 부산"))
        val session = readyToChoose(ScriptedAssistant { action("부산", "도착역: 부산") }, screen)

        session.chooseMode(HelpMode.AUTOMATE)
        settle()

        assertTrue(screen.commands.isEmpty())
        assertEquals(HelpSessionState.Failed(FailureReason.INVALID_PROPOSAL, null, true), session.state.value)
    }

    @Test
    fun `진척이 없으면 재시도 없이 멈춘다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val session = readyToChoose(ScriptedAssistant { action("부산", "도착역: 부산") }, screen)

        session.chooseMode(HelpMode.AUTOMATE)
        settle()

        assertEquals(1, screen.commands.size)
        assertEquals(HelpSessionState.Failed(FailureReason.NO_PROGRESS, null, true), session.state.value)
    }

    @Test
    fun `동작 뒤 대상 화면을 벗어나면 멈춘다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        screen.onPerform = { screen.show(null) }
        val session = readyToChoose(ScriptedAssistant { action("부산", "도착역: 부산") }, screen)

        session.chooseMode(HelpMode.AUTOMATE)
        settle()

        assertEquals(HelpSessionState.Failed(FailureReason.TARGET_LEFT, null, true), session.state.value)
    }

    @Test
    fun `대상이 없거나 여러 개면 실행하지 않는다`() = runTest {
        val missing = FakeScreen(observation("대전"))
        val first = readyToChoose(ScriptedAssistant { action("부산", "x") }, missing)
        first.chooseMode(HelpMode.AUTOMATE)
        settle()
        assertTrue(missing.commands.isEmpty())
        assertEquals(HelpSessionState.Failed(FailureReason.INVALID_PROPOSAL, null, true), first.state.value)

        val ambiguous = FakeScreen(
            ScreenObservation(
                version = 1,
                packageName = "test",
                nodes = listOf(
                    ObservedNode("부산", null, clickable = true, enabled = true, BOUNDS),
                    ObservedNode("부산", null, clickable = true, enabled = true, ScreenBounds(5, 6, 7, 8)),
                ),
            ),
        )
        val second = readyToChoose(ScriptedAssistant { action("부산", "x") }, ambiguous)
        second.chooseMode(HelpMode.AUTOMATE)
        settle()
        assertTrue(ambiguous.commands.isEmpty())
        assertEquals(HelpSessionState.Failed(FailureReason.INVALID_PROPOSAL, null, true), second.state.value)
    }

    @Test
    fun `안내 모드에 동작 제안이 오면 실행하지 않는다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val session = readyToChoose(ScriptedAssistant { action("부산", "x") }, screen)

        session.chooseMode(HelpMode.GUIDE)
        settle()

        assertTrue(screen.commands.isEmpty())
        assertEquals(HelpSessionState.Failed(FailureReason.INVALID_PROPOSAL, null, true), session.state.value)
    }

    @Test
    fun `안내는 대상 좌표를 표시하고 사용자의 조작을 새 관찰로 확인한다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val assistant = ScriptedAssistant { request ->
            if (request.observation?.hasText("도착역: 부산") == true) {
                AssistantReply.Finished("끝")
            } else {
                GUIDE_STEP
            }
        }
        val session = readyToChoose(assistant, screen)

        session.chooseMode(HelpMode.GUIDE)
        runCurrent()
        assertEquals(HelpSessionState.Guiding(GUIDE_STEP, BOUNDS), session.state.value)

        // 관련 없는 변화에는 다음 단계로 넘어가지 않는다.
        screen.show(observation("부산", "광고"))
        runCurrent()
        assertTrue(session.state.value is HelpSessionState.Guiding)

        screen.show(observation("부산", "도착역: 부산").copy(version = 3))
        settle()
        assertTrue(screen.commands.isEmpty())
        assertEquals(HelpSessionState.Completed("끝"), session.state.value)
    }

    @Test
    fun `안내 중 화면을 벗어나면 기다렸다가 돌아오면 이어간다`() = runTest {
        val target = observation("부산")
        val screen = FakeScreen(target)
        val session = readyToChoose(
            ScriptedAssistant {
                GUIDE_STEP
            },
            screen,
        )

        session.chooseMode(HelpMode.GUIDE)
        runCurrent()
        screen.show(null)
        runCurrent()
        assertEquals(HelpSessionState.WaitingForTarget(HelpMode.GUIDE), session.state.value)

        screen.show(target.copy(version = target.version + 1))
        runCurrent()
        assertTrue(session.state.value is HelpSessionState.Guiding)
    }

    @Test
    fun `대상 화면이 끝내 열리지 않으면 멈춘다`() = runTest {
        val screen = FakeScreen(null)
        val session = readyToChoose(ScriptedAssistant { AssistantReply.Finished("끝") }, screen)

        session.chooseMode(HelpMode.GUIDE)
        runCurrent()
        assertEquals(HelpSessionState.WaitingForTarget(HelpMode.GUIDE), session.state.value)

        settle()
        assertEquals(
            HelpSessionState.Failed(FailureReason.TARGET_NOT_AVAILABLE, null, true),
            session.state.value,
        )
    }

    @Test
    fun `서비스가 끊기면 진행을 멈추고 동작하지 않는다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        val session = readyToChoose(ScriptedAssistant { action("부산", "도착역: 부산") }, screen)

        session.chooseMode(HelpMode.AUTOMATE)
        runCurrent()
        screen.connected.value = false
        settle()

        assertTrue(screen.commands.isEmpty())
        assertEquals(HelpSessionState.Failed(FailureReason.SERVICE_LOST, null, true), session.state.value)
    }

    @Test
    fun `서비스가 꺼져 있으면 모드 선택에서 안내한다`() = runTest {
        val screen = FakeScreen(observation("부산"))
        screen.connected.value = false
        val session = readyToChoose(ScriptedAssistant { AssistantReply.Finished("끝") }, screen)

        session.chooseMode(HelpMode.GUIDE)

        assertEquals(HelpSessionState.Failed(FailureReason.ACCESSIBILITY_OFF, null, false), session.state.value)
    }

    @Test
    fun `단계 상한을 넘으면 멈춘다`() = runTest {
        var version = 1L
        val screen = FakeScreen(observation("부산"))
        val session = readyToChoose(
            ScriptedAssistant { action("부산", "화면 ${version + 1}") },
            screen,
        )
        screen.onPerform = {
            version++
            screen.show(observation("부산", "화면 $version").copy(version = version))
        }

        session.chooseMode(HelpMode.AUTOMATE)
        settle()

        assertEquals(timing.maxSteps, screen.commands.size)
        assertEquals(HelpSessionState.Failed(FailureReason.STEP_LIMIT, null, true), session.state.value)
    }

    @Test
    fun `결과 확인 뒤 대기로 돌아가 새 세션을 시작한다`() = runTest {
        val assistant = ScriptedAssistant { AssistantReply.Unsupported("불가") }
        val session = controller(assistant)
        session.begin()
        session.submitText("요청")
        runCurrent()

        session.reset()
        assertEquals(HelpSessionState.Idle, session.state.value)

        session.begin()
        session.submitText("요청")
        runCurrent()
        assertEquals(2, assistant.requests.size)
    }

    private fun TestScope.controller(
        assistant: AssistantEngine,
        speech: SpeechRecognitionEngine = ControlledSpeech(),
        screen: ScreenGateway = FakeScreen(null),
    ): HelpSessionController {
        val session = HelpSessionController(backgroundScope, speech, assistant, screen, timing)
        runCurrent()
        return session
    }

    /** 요청 확인까지 마친 뒤 모드 선택 상태의 세션을 돌려준다. 해석 단계 응답은 고정한다. */
    private fun TestScope.readyToChoose(
        assistant: AssistantEngine,
        screen: FakeScreen,
    ): HelpSessionController {
        val routed = object : AssistantEngine {
            override suspend fun respond(request: AssistantRequest): EngineResult<AssistantReply> =
                when {
                    request.mode != null -> assistant.respond(request)
                    request.goalConfirmed -> EngineResult.Success(AssistantReply.ConfirmPlan(PLAN))
                    else -> EngineResult.Success(AssistantReply.ConfirmGoal("요약"))
                }
        }
        val session = controller(routed, screen = screen)
        session.begin()
        session.submitText("요청")
        runCurrent()
        session.confirmGoal(true)
        runCurrent()
        session.confirmPlan(true)
        return session
    }

    /** backgroundScope 작업은 advanceUntilIdle로 진행되지 않으므로 시간을 직접 넘긴다. */
    private fun TestScope.settle() {
        advanceTimeBy(SETTLE_MILLIS)
        runCurrent()
    }

    private fun action(label: String, expected: String) = AssistantReply.ActionStep(
        TargetRef(label),
        "설명",
        ExpectedChange(expected),
    )

    private fun observation(vararg labels: String): ScreenObservation = ScreenObservation(
        version = labels.size.toLong(),
        packageName = "test",
        nodes = labels.map { ObservedNode(it, null, clickable = it == "부산" || it == "대전", enabled = true, BOUNDS) },
    )

    private class ScriptedAssistant(
        private val reply: suspend (AssistantRequest) -> AssistantReply,
    ) : AssistantEngine {
        val requests = mutableListOf<AssistantRequest>()

        override suspend fun respond(request: AssistantRequest): EngineResult<AssistantReply> {
            requests += request
            return EngineResult.Success(reply(request))
        }
    }

    private class ControlledSpeech : SpeechRecognitionEngine {
        val events = MutableSharedFlow<SpeechEvent>()
        var finishCount = 0

        override fun start(): SpeechRecognition = object : SpeechRecognition {
            override val events: Flow<SpeechEvent> = this@ControlledSpeech.events
            override fun finishSpeaking() {
                finishCount++
            }
        }
    }

    private class FakeScreen(initial: ScreenObservation?) : ScreenGateway {
        override val connected = MutableStateFlow(true)
        private val _observation = MutableStateFlow(initial)
        override val observation: StateFlow<ScreenObservation?> = _observation
        val commands = mutableListOf<TargetRef>()
        var result = TapResult.SENT
        var onPerform: () -> Unit = {}

        fun show(next: ScreenObservation?) {
            _observation.value = next
        }

        override fun tap(target: TargetRef, observationVersion: Long): TapResult {
            commands += target
            onPerform()
            return result
        }
    }

    private companion object {
        val BOUNDS = ScreenBounds(1, 2, 3, 4)
        const val SETTLE_MILLIS = 60_000L
        val ONE = ClarifyOption("혼자", "1명")
        val PLAN = listOf(PlanRow("누가", "1명"))
        val GUIDE_STEP = AssistantReply.GuideStep(TargetRef("부산"), "제목", "본문", ExpectedChange("도착역: 부산"))
    }
}
