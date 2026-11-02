@file:OptIn(ExperimentalCoroutinesApi::class)

package com.barohelp.app.dev

import com.barohelp.app.DevScenario
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.model.AssistantReply
import com.barohelp.app.model.AssistantRequest
import com.barohelp.app.model.HelpMode
import com.barohelp.app.model.QuestionAnswer
import com.barohelp.app.perception.ObservedNode
import com.barohelp.app.perception.OcrImage
import com.barohelp.app.perception.ScreenBounds
import com.barohelp.app.perception.ScreenObservation
import com.barohelp.app.perception.TargetRef
import com.barohelp.app.speech.SpeechEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeEnginesTest {
    private val scenario = MutableStateFlow(DevScenario.SUCCESS)
    private val assistant = FakeAssistantEngine(scenario)

    @Test
    fun `대체 AI는 이해 확인 뒤 두 조건을 묻고 진행 내용을 확인한다`() = runTest {
        assertTrue(reply(emptyList(), goalConfirmed = false) is AssistantReply.ConfirmGoal)

        val first = reply(emptyList()) as AssistantReply.Clarify
        assertEquals(1 to 2, first.position to first.total)

        val second = reply(listOf(QuestionAnswer(first.question, "오전"))) as AssistantReply.Clarify
        assertEquals(2 to 2, second.position to second.total)

        assertTrue(reply(ANSWERS) is AssistantReply.ConfirmPlan)
    }

    @Test
    fun `대체 AI는 테스트 화면 관찰값으로 다음 단계를 고른다`() = runTest {
        fun screen(destination: String?, departure: String?, passengers: Int) = listOf(
            TestTargetLabels.destination(destination),
            TestTargetLabels.departure(departure),
            TestTargetLabels.passengers(passengers),
        )

        val start = step(screen(null, null, 1)) as AssistantReply.ActionStep
        assertEquals(TargetRef("부산"), start.target)
        assertEquals(0, start.plan?.currentIndex)

        assertEquals(TargetRef("오전"), (step(screen("부산", null, 1)) as AssistantReply.ActionStep).target)
        assertEquals(
            TargetRef(TestTargetLabels.ADD_PASSENGER),
            (step(screen("부산", "오전", 1)) as AssistantReply.ActionStep).target,
        )
        assertEquals(TargetRef(TestTargetLabels.SEARCH), (step(screen("부산", "오전", 2)) as AssistantReply.ActionStep).target)

        assertTrue(step(listOf(TestTargetLabels.RESULT)) is AssistantReply.Finished)
        assertTrue(step(listOf("다른 화면")) is AssistantReply.Unsupported)
    }

    @Test
    fun `잘 모르겠어요는 첫 시간대로 진행한다`() = runTest {
        val answers = listOf(
            QuestionAnswer("몇 시쯤 출발하실 건가요?", "잘 모르겠어요 (아침 일찍으로)"),
            QuestionAnswer("몇 분이 가세요?", "혼자 가요"),
        )
        val result = reply(
            answers,
            HelpMode.AUTOMATE,
            observation(TestTargetLabels.destination("부산"), TestTargetLabels.passengers(1)),
        ) as AssistantReply.ActionStep
        assertEquals(TargetRef("아침 일찍"), result.target)
    }

    @Test
    fun `안내 모드에서는 안내 제안을 돌려준다`() = runTest {
        val result = reply(
            answers = ANSWERS,
            mode = HelpMode.GUIDE,
            observation = observation(TestTargetLabels.destination(null), TestTargetLabels.passengers(1)),
        )
        assertTrue(result is AssistantReply.GuideStep)
    }

    @Test
    fun `시나리오로 실패 지연 시간 초과 지원 불가를 재현한다`() = runTest {
        scenario.value = DevScenario.FAILURE
        assertEquals(
            EngineResult.Failure(EngineError.FAILED),
            assistant.respond(request(emptyList())),
        )

        scenario.value = DevScenario.UNSUPPORTED
        assertTrue(reply(emptyList()) is AssistantReply.Unsupported)

        scenario.value = DevScenario.DELAY
        val started = currentTime
        reply(emptyList())
        assertEquals(3_000L, currentTime - started)

        scenario.value = DevScenario.TIMEOUT
        assertNull(withTimeoutOrNull(60_000) { assistant.respond(request(emptyList())) })
    }

    @Test
    fun `대체 STT는 부분 결과 뒤 확정문을 보낸다`() = runTest {
        val events = FakeSpeechRecognitionEngine(scenario).start().events.toList()
        assertTrue(events.first() is SpeechEvent.Partial)
        assertEquals(SpeechEvent.Final(FakeSpeechRecognitionEngine.FIXED_SENTENCE), events.last())
    }

    @Test
    fun `대체 STT는 사용자가 말을 마치면 바로 확정한다`() = runTest {
        val recognition = FakeSpeechRecognitionEngine(scenario).start()
        val collected = mutableListOf<SpeechEvent>()
        val job = launch { recognition.events.collect { collected += it } }
        advanceTimeBy(500)
        recognition.finishSpeaking()
        job.join()

        assertEquals(SpeechEvent.Final(FakeSpeechRecognitionEngine.FIXED_SENTENCE), collected.last())
        assertTrue(collected.size < FakeSpeechRecognitionEngine.FIXED_SENTENCE.split(' ').size + 1)
    }

    @Test
    fun `대체 STT 실패를 재현한다`() = runTest {
        scenario.value = DevScenario.FAILURE
        val events = FakeSpeechRecognitionEngine(scenario).start().events.toList()
        assertEquals(listOf(SpeechEvent.Failed(EngineError.FAILED)), events)
    }

    @Test
    fun `대체 OCR은 화면 버전과 좌표를 유지하고 실패를 재현한다`() = runTest {
        val engine = FakeOcrEngine(scenario)
        val image = OcrImage(10, 20, IntArray(200), 0, 5, 6, screenVersion = 7)

        val success = engine.recognize(image) as EngineResult.Success
        assertEquals(7L, success.value.screenVersion)
        assertEquals(ScreenBounds(5, 6, 15, 26), success.value.blocks.single().bounds)

        scenario.value = DevScenario.FAILURE
        assertEquals(EngineResult.Failure(EngineError.FAILED), engine.recognize(image))
    }

    private suspend fun step(labels: List<String>): AssistantReply =
        reply(ANSWERS, HelpMode.AUTOMATE, observation(*labels.toTypedArray()))

    private suspend fun reply(
        answers: List<QuestionAnswer>,
        mode: HelpMode? = null,
        observation: ScreenObservation? = null,
        goalConfirmed: Boolean = true,
    ): AssistantReply =
        (assistant.respond(request(answers, mode, observation, goalConfirmed)) as EngineResult.Success).value

    private fun request(
        answers: List<QuestionAnswer>,
        mode: HelpMode? = null,
        observation: ScreenObservation? = null,
        goalConfirmed: Boolean = true,
    ) = AssistantRequest(1, 1, "요청", answers, goalConfirmed, mode, emptySet(), observation)

    private fun observation(vararg labels: String) = ScreenObservation(
        version = 1,
        packageName = "test",
        nodes = labels.map { ObservedNode(it, null, false, true, ScreenBounds(0, 0, 1, 1)) },
    )

    private companion object {
        val ANSWERS = listOf(
            QuestionAnswer("몇 시쯤 출발하실 건가요?", "오전"),
            QuestionAnswer("몇 분이 가세요?", "둘이 가요"),
        )
    }
}
