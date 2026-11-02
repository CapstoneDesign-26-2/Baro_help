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
    fun `대체 AI는 조건이 없으면 묻고 있으면 확인을 요청한다`() = runTest {
        assertTrue(reply(answers = emptyList()) is AssistantReply.Clarify)
        assertTrue(reply(answers = listOf(QuestionAnswer("q", "둘이"))) is AssistantReply.ConfirmGoal)
    }

    @Test
    fun `대체 AI는 테스트 화면 관찰값으로 다음 단계를 고른다`() = runTest {
        val answers = listOf(QuestionAnswer("q", "둘이"))
        val base = listOf(TestTargetLabels.destination(null), TestTargetLabels.passengers(1))
        assertEquals(TargetRef("부산"), (step(base, answers) as AssistantReply.ActionStep).target)

        val destination = listOf(TestTargetLabels.destination("부산"), TestTargetLabels.passengers(1))
        assertEquals(
            TargetRef(TestTargetLabels.ADD_PASSENGER),
            (step(destination, answers) as AssistantReply.ActionStep).target,
        )

        val ready = listOf(TestTargetLabels.destination("부산"), TestTargetLabels.passengers(2))
        assertEquals(TargetRef(TestTargetLabels.SEARCH), (step(ready, answers) as AssistantReply.ActionStep).target)

        assertTrue(step(listOf(TestTargetLabels.RESULT), answers) is AssistantReply.Finished)
        assertTrue(step(listOf("다른 화면"), answers) is AssistantReply.Unsupported)
    }

    @Test
    fun `안내 모드에서는 안내 제안을 돌려준다`() = runTest {
        val result = reply(
            answers = listOf(QuestionAnswer("q", "혼자")),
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

    private suspend fun step(labels: List<String>, answers: List<QuestionAnswer>): AssistantReply =
        reply(answers, HelpMode.AUTOMATE, observation(*labels.toTypedArray()))

    private suspend fun reply(
        answers: List<QuestionAnswer>,
        mode: HelpMode? = null,
        observation: ScreenObservation? = null,
    ): AssistantReply =
        (assistant.respond(request(answers, mode, observation)) as EngineResult.Success).value

    private fun request(
        answers: List<QuestionAnswer>,
        mode: HelpMode? = null,
        observation: ScreenObservation? = null,
    ) = AssistantRequest(1, 1, "요청", answers, mode, emptySet(), observation)

    private fun observation(vararg labels: String) = ScreenObservation(
        version = 1,
        packageName = "test",
        nodes = labels.map { ObservedNode(it, null, false, true, ScreenBounds(0, 0, 1, 1)) },
    )
}
