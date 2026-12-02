package com.barohelp.app.speech

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.barohelp.app.BaroHelpApplication
import com.barohelp.app.MainActivity
import com.barohelp.app.engine.SpeechEvent
import com.barohelp.app.session.HelpSessionState
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 지정 문장 전사는 시험 창에서만 확인한다. 출력은 회차별 판정 값이다. */
@RunWith(AndroidJUnit4::class)
class TicketSpeechEngineDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun checkTicketPhrasesThroughAppEngine() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("ticketSpeechProbe") == "true")
        val target = instrumentation.targetContext
        assertEquals(PackageManager.PERMISSION_GRANTED, target.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        val container = (target.applicationContext as BaroHelpApplication).container
        assertTrue(container.session.state.value is HelpSessionState.Idle)
        val model = File(target.filesDir, "ggml-base.bin")
        assertTrue(model.isFile && WhisperNative.available)
        val engine = WhisperSpeechRecognitionEngine(model)
        val activity = instrumentation.startActivitySync(
            Intent(target, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        withContext(Dispatchers.Main.immediate) {
            checkCase(activity, engine, "07", "결제한 표 환불해 줘", listOf("결제한", "표", "환불"))
            checkCase(activity, engine, "08", "결제한 승차권 반환해 줘", listOf("결제한", "승차권", "반환"))
            checkCase(activity, engine, "11", "표 취소", listOf("표", "취소"))
        }
    }

    private suspend fun checkCase(activity: Activity, engine: WhisperSpeechRecognitionEngine,
        id: String, expected: String, terms: List<String>) = coroutineScope {
        val ready = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        var showingResult = false
        val cue = AlertDialog.Builder(activity).setTitle("STT 엔진 확인 · $id")
            .setMessage("준비되면 버튼을 누르세요.\n\n$expected")
            .setPositiveButton("준비됐어요", null)
            .setNegativeButton("취소") { _, _ -> cancelled.complete(Unit) }
            .setOnCancelListener { cancelled.complete(Unit) }
            .create()
        cue.setCanceledOnTouchOutside(false)
        cue.show()
        val button = cue.getButton(DialogInterface.BUTTON_POSITIVE)
        button.setOnClickListener { ready.complete(Unit) }
        cue.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        cue.window?.decorView?.viewTreeObserver?.addOnWindowFocusChangeListener { focused ->
            if (!focused && cue.isShowing && !showingResult) cancelled.complete(Unit)
        }
        try {
            withTimeout(120_000) {
                select<Unit> {
                    ready.onAwait { }
                    cancelled.onAwait { error("회차 $id 준비 취소") }
                }
            }
            cue.setMessage("녹음을 준비하고 있어요.")
            button.isEnabled = false
            button.text = "다 말했어요"
            val recognition = engine.start()
            button.setOnClickListener {
                recognition.finishSpeaking()
                button.isEnabled = false
            }
            val result = withTimeout(55_000) {
                val pending = async {
                    recognition.events.first { event ->
                        when (event) {
                            SpeechEvent.Ready -> {
                                cue.setMessage("지금 말하세요.\n\n$expected\n\n말한 뒤 ‘다 말했어요’를 눌러 주세요.")
                                button.isEnabled = true
                            }
                            SpeechEvent.Processing -> {
                                cue.setMessage("음성을 확인하고 있어요.")
                                button.isEnabled = false
                            }
                            else -> Unit
                        }
                        event is SpeechEvent.Final || event is SpeechEvent.Failed
                    }
                }
                select<SpeechEvent> {
                    pending.onAwait { it }
                    cancelled.onAwait { error("회차 $id 발화 취소") }
                }
            }
            val text = (result as? SpeechEvent.Final)?.text
            showingResult = true
            val normalized = text?.let(SttContentProbe::normalized)
            val termPresence = JSONObject()
            terms.forEach { term -> termPresence.put(term, normalized?.contains(term) ?: JSONObject.NULL) }
            val metadata = JSONObject().put("id", id)
                .put("status", if (result is SpeechEvent.Failed) result.error.name else "FINAL")
                .put("accepted", text?.let { SttContentProbe.matches(it, listOf(expected)) } ?: JSONObject.NULL)
                .put("termPresence", termPresence)
            instrumentation.sendStatus(0, Bundle().apply { putString("ticketSpeechResult", metadata.toString()) })
            val continued = CompletableDeferred<Unit>()
            cue.setMessage("전사 결과\n\n${text ?: "인식된 문장이 없어요."}")
            button.text = if (id == "11") "마치기" else "다음"
            button.isEnabled = true
            button.setOnClickListener { continued.complete(Unit) }
            withTimeout(120_000) {
                select<Unit> {
                    continued.onAwait { }
                    cancelled.onAwait { error("회차 $id 결과 확인 취소") }
                }
            }
        } finally {
            cue.dismiss()
        }
    }
}
