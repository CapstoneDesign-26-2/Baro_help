@file:OptIn(ExperimentalCoroutinesApi::class)
package com.barohelp.app.dev

import com.barohelp.app.DevScenario
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.SpeechEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class FakeEnginesTest {
    private val scenario = MutableStateFlow(DevScenario.SUCCESS)
    @Test
    fun `대체 STT는 부분 결과 뒤 확정문을 보낸다`() = runTest {
        val events = FakeSpeechRecognitionEngine(scenario).start().events.toList()
        assertEquals(SpeechEvent.Ready, events.first())
        assertTrue(events.any { it is SpeechEvent.Partial })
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

}
