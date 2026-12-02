package com.barohelp.app.speech

import android.app.AlertDialog
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.os.Bundle
import android.view.WindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.barohelp.app.MainActivity
import com.barohelp.app.accessibility.ObservedNode
import com.barohelp.app.accessibility.ScreenBounds
import com.barohelp.app.accessibility.ScreenObservation
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.TripConditions
import com.barohelp.app.engine.TripTask
import com.barohelp.app.korail.KorailFlowRules
import com.barohelp.app.session.RuleDecision
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** -e ttsProbe true 명시 실행 전용. 실제 소리가 난다. 원문/음성을 저장하지 않는다. */
@RunWith(AndroidJUnit4::class)
class AndroidSpeechOutputEngineTest {
    @Before fun requireExplicitProbe() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("ttsProbe") == "true")
    }

    private fun engine() = AndroidSpeechOutputEngine(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test fun rejectsBlankAndOversizedInput() = runBlocking {
        val engine = engine()
        assertEquals(EngineResult.Failure(EngineError.FAILED), engine.speak("   "))
        assertEquals(EngineResult.Failure(EngineError.FAILED), engine.speak("가".repeat(TextToSpeech.getMaxSpeechInputLength() + 1)))
    }

    @Test fun cancellationBeforeOrDuringInitializationAllowsRetry() = runBlocking {
        withTimeout(40_000) {
            val engine = engine()
            var returned = false
            val pending = launch(start = CoroutineStart.UNDISPATCHED) {
                engine.speak("이 문장은 초기화 취소 확인용입니다.")
                returned = true
            }
            pending.cancelAndJoin()
            assertTrue(pending.isCancelled)
            assertFalse(returned)
            assertEquals(EngineResult.Success(Unit), engine.speak("초기화 취소 후 안내가 다시 시작되었습니다."))
        }
    }

    @Test fun koreanCompletionCancellationAndQueuedRequestIsolation() = runBlocking {
        withTimeout(60_000) {
            reportPlatformVoices()
            val engine = engine()
            assertEquals(EngineResult.Success(Unit), engine.speak("한국어 음성 안내를 시작합니다."))
            var returned = false
            val playing = launch {
                engine.speak("이 문장은 중단 동작을 확인하기 위한 긴 안내입니다. ".repeat(30))
                returned = true
            }
            // 시간 기반 관찰이다. 실제 발화 중 취소 여부/청감은 사용자가 별도 확인한다.
            delay(3_000)
            assertFalse("긴 발화가 예상보다 먼저 종료됨", playing.isCompleted)
            val waiting = launch { engine.speak("이 대기 문장은 재생되면 안 됩니다.") }
            delay(100)
            waiting.cancelAndJoin()
            assertFalse("대기 요청 취소가 기존 요청에 영향을 줌", playing.isCompleted)
            playing.cancelAndJoin()
            assertTrue(playing.isCancelled)
            delay(200)
            assertFalse("취소 뒤 결과가 적용됨", returned)
            assertEquals(EngineResult.Success(Unit), engine.speak("중단 후 새로운 안내가 재생됩니다."))
        }
    }

    /** 합성 관찰을 화면 규칙에 전달해 문장을 얻는다. 실제 예약을 읽거나 바꾸지 않는다. */
    @Test fun speaksSyntheticReservationCancellationPrompts() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("ticketTtsProbe") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val ready = CompletableDeferred<Boolean>()
        withContext(Dispatchers.Main.immediate) {
            val cue = AlertDialog.Builder(activity).setTitle("예약 취소 안내 청취")
                .setMessage("시험용 안내 3개가 차례로 나옵니다. 실제 예약을 취소하지 않습니다.")
                .setPositiveButton("안내 듣기") { _, _ -> ready.complete(true) }
                .setNegativeButton("닫기") { _, _ -> ready.complete(false) }
                .setOnCancelListener { ready.complete(false) }
                .create()
            cue.setCanceledOnTouchOutside(false)
            cue.show()
            cue.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            try {
                assertTrue("시험용 안내 듣기를 선택해야 합니다", withTimeout(120_000) { ready.await() })
            } finally {
                cue.dismiss()
            }
        }
        val engine = engine()
        for ((id, text) in reservationCancellationPrompts()) {
            assertEquals("$id 안내 재생", EngineResult.Success(Unit), withTimeout(30_000) { engine.speak(text) })
            instrumentation.sendStatus(0, Bundle().apply { putString("ticketTtsCompleted", id) })
            delay(1_800)
        }
    }

    private fun reservationCancellationPrompts(): List<Pair<String, String>> {
        val rules = KorailFlowRules()
        val ticket = TripConditions(arrivalStation = "부산", travelDate = "2026-11-06", departureAfter = "11:00")
        val title = "예약 승차권 조회 · 취소"
        fun node(text: String, bounds: ScreenBounds, clickable: Boolean = false) =
            ObservedNode(text, null, clickable, true, bounds)
        fun decide(version: Long, vararg nodes: ObservedNode): RuleDecision {
            val screen = ScreenObservation(version, KorailFlowRules.PACKAGE, nodes.toList())
            return rules.nextStep(TripTask.CANCEL_RESERVATION, ticket, screen).also { rules.commit() }
        }
        val heading = node(title, ScreenBounds(0, 300, 100, 310))
        val match = decide(1, heading,
            node("결제 기한이 지난 예약 건은 목록에서 자동 삭제됩니다.", ScreenBounds(0, 320, 100, 330)),
            node("서울 11:58 출발, 부산 16:54 도착", ScreenBounds(0, 0, 1000, 100)),
            node("2026.11.06 (금)", ScreenBounds(10, 10, 100, 20)),
            node("예약 취소", ScreenBounds(900, 10, 990, 40), clickable = true),
        ) as RuleDecision.UserAction
        assertTrue("지정한 예약 카드 강조", match.highlight)
        val confirmation = decide(2,
            node("예약된 승차권을 취소 하시겠습니까?", ScreenBounds(0, 0, 300, 40)),
            node("아니오", ScreenBounds(0, 40, 100, 80), clickable = true),
            node("네", ScreenBounds(100, 40, 200, 80), clickable = true),
        ) as RuleDecision.UserAction
        val completed = decide(3, heading,
            node("예약된 승차권이 없어요", ScreenBounds(0, 100, 300, 140)),
        ) as RuleDecision.Finished
        return listOf(
            "T03" to "${match.title} ${match.body}",
            "T04" to "${confirmation.title} ${confirmation.body}",
            "T05" to completed.message,
        )
    }

    /** 제품 로그를 바꾸지 않고 음성 선택 실패를 구분한다. 문장/음성 이름은 출력하지 않는다. */
    private suspend fun reportPlatformVoices() = withContext(Dispatchers.Main.immediate) {
        var tts: TextToSpeech? = null
        try {
            val initialized = CompletableDeferred<Int>()
            val platform = TextToSpeech(InstrumentationRegistry.getInstrumentation().targetContext) { initialized.complete(it) }
            tts = platform
            val status = withTimeout(10_000) { initialized.await() }
            val voices = platform.voices.orEmpty()
            val korean = JSONArray()
            voices.filter { it.locale.language in setOf("ko", "kor") }.forEach { voice ->
                korean.put(JSONObject().put("language", voice.locale.language).put("country", voice.locale.country)
                    .put("requiresNetwork", voice.isNetworkConnectionRequired)
                    .put("notInstalled", TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in voice.features.orEmpty()))
            }
            val report = JSONObject().put("initStatus", status).put("voiceCount", voices.size)
                .put("languageCodes", JSONArray(voices.map { it.locale.language }.distinct().sorted()))
                .put("koreanVoices", korean)
            InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                putString("stream", "TTS_PLATFORM_DIAGNOSTIC=$report\n")
            })
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                runCatching { tts?.stop() }
                runCatching { tts?.shutdown() }
            }
        }
    }
}
