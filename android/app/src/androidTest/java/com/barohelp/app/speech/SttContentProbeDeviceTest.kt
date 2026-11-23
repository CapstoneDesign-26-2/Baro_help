package com.barohelp.app.speech

import android.Manifest
import android.app.AlertDialog
import android.view.WindowManager
import android.annotation.SuppressLint
import android.content.Intent
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.barohelp.app.BaroHelpApplication
import com.barohelp.app.MainActivity
import com.barohelp.app.session.HelpSessionState
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** -e sttContentProbe true 명시 실행 전용. 실제 녹음하며 원문·음성을 저장하지 않는다. */
@RunWith(AndroidJUnit4::class)
class SttContentProbeDeviceTest {
    @Test fun compareSameRecording() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("sttContentProbe") == "true")
        val target = instrumentation.targetContext
        val spec = try {
            JSONObject(Base64.decode(requireNotNull(args.getString("probeSpecBase64")), Base64.DEFAULT).decodeToString())
        } catch (_: Exception) { throw AssertionError("평가 spec 형식 오류") }
        val caseId = spec.getString("caseId")
        val buildRef = spec.getString("buildRef")
        require(caseId.matches(Regex("[a-zA-Z0-9_.-]{1,64}")))
        require(buildRef.matches(Regex("[a-f0-9]{7,40}(\\+dirty)?")))
        val acceptedJson = spec.getJSONArray("accepted")
        val accepted = List(acceptedJson.length()) { acceptedJson.getString(it) }
        val inputKind = spec.optString("inputKind", "speech")
        SttContentProbe.validateInput(inputKind, accepted)
        val referenceSet = if (spec.has("referenceSet")) spec.getString("referenceSet") else null
        val fieldReferences = SttFieldEvaluation.referencesFor(referenceSet, caseId, inputKind, accepted)
        val silence = inputKind == "silence"
        val comparison = spec.optString("comparison", "beam5")
        val candidateFirst = spec.optBoolean("candidateFirst", spec.optBoolean("beamFirst", false))
        val recordMs = spec.optInt("recordMs", 6500)
        require(recordMs in 1000..15000)
        if (fieldReferences != null) {
            SttFieldEvaluation.validateProtocol(caseId, comparison, recordMs, candidateFirst)
        }
        val order = SttContentProbe.comparisonModes(comparison, candidateFirst)
        val prompt = SttContentProbe.promptFor(comparison)
        val promptHash = prompt?.let {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> "%02x".format(byte) }
        }
        val checkSpec = spec.optJSONObject("checks") ?: JSONObject()
        val checks = checkSpec.keys().asSequence().toList().associateWith { name ->
            require(name.matches(Regex("[a-zA-Z0-9_.-]{1,64}")))
            val values = checkSpec.getJSONArray(name)
            List(values.length()) { values.getString(it) }.also {
                require(it.isNotEmpty() && it.none { value -> value.isBlank() })
            }
        }
        assertEquals("마이크 권한을 직접 허용해야 합니다", PackageManager.PERMISSION_GRANTED,
            target.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        val session = (target.applicationContext as BaroHelpApplication).container.session
        assertTrue("도움 세션을 닫고 시작하세요", session.state.value is HelpSessionState.Idle)
        assertTrue("Whisper 포함 Debug 빌드가 필요합니다", WhisperNative.available)
        val model = File(target.filesDir, "ggml-base.bin")
        assertTrue("로컬 모델 준비 필요", model.isFile && model.canRead())
        val digest = MessageDigest.getInstance("SHA-256")
        model.inputStream().use { stream ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        val modelHash = digest.digest().joinToString("") { "%02x".format(it) }
        val activity = instrumentation.startActivitySync(
            Intent(target, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val ready = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        var recordingStarted = false // 메인 스레드의 창 조작과 녹음 시작에만 사용한다.
        fun cancelBeforeRecording() {
            if (recordingStarted) return
            cancelled.countDown()
            ready.countDown()
        }
        fun sendPhase(phase: String) {
            instrumentation.sendStatus(0, Bundle().apply { putString("probePhase", phase) })
        }
        val instruction = if (silence) "녹음 중에는 말하지 말고 주변 말소리·음악도 멈춰 주세요."
            else accepted.first()
        lateinit var cue: AlertDialog
        instrumentation.runOnMainSync {
            cue = AlertDialog.Builder(activity).setTitle("STT 비교 평가")
                .setMessage("아직 녹음하지 않습니다. 아래 내용을 확인하고 준비되면 버튼을 눌러 주세요.\n\n$instruction")
                .setPositiveButton("준비됐어요", null)
                .setNegativeButton("취소") { _, _ -> cancelBeforeRecording() }
                .setOnCancelListener { cancelBeforeRecording() }
                .create()
            cue.setCanceledOnTouchOutside(false)
            cue.show()
            cue.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                it.isEnabled = false
                it.visibility = View.GONE
                ready.countDown()
            }
            cue.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            cue.window?.decorView?.viewTreeObserver?.addOnWindowFocusChangeListener { hasFocus ->
                if (!hasFocus) cancelBeforeRecording()
            }
        }
        try {
            val waitBegan = SystemClock.elapsedRealtime()
            sendPhase("WAITING_FOR_USER")
            assertTrue("준비 버튼 대기시간 초과 — 녹음을 시작하지 않았습니다",
                ready.await(120, TimeUnit.SECONDS))
            if (cancelled.count == 0L) {
                sendPhase("CANCELLED")
                return
            }
            val startWaitMs = SystemClock.elapsedRealtime() - waitBegan
            sendPhase("COUNTDOWN")
            for (seconds in 3 downTo 1) {
                instrumentation.runOnMainSync {
                    cue.setMessage("$seconds 초 후 녹음을 시작합니다. 아직 말하지 마세요.\n\n$instruction")
                }
                if (cancelled.await(1, TimeUnit.SECONDS)) {
                    sendPhase("CANCELLED")
                    return
                }
            }
            val samples = record(recordMs) { recorder ->
                var started = false
                instrumentation.runOnMainSync {
                    if (cancelled.count == 0L || !cue.isShowing ||
                        cue.window?.decorView?.hasWindowFocus() != true ||
                        activity.isFinishing || activity.isDestroyed ||
                        session.state.value !is HelpSessionState.Idle) return@runOnMainSync
                    recorder.startRecording()
                    check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                    recordingStarted = true
                    cue.setCancelable(false)
                    cue.getButton(DialogInterface.BUTTON_NEGATIVE).visibility = View.GONE
                    cue.setMessage(if (silence) "지금은 말하지 마세요\n\n녹음이 끝날 때까지 조용히 기다려 주세요."
                        else "지금 말하세요\n\n$instruction\n\n한 번 말하고 기다려 주세요.")
                    started = true
                }
                if (started) sendPhase("RECORDING")
                started
            }
            if (samples == null) {
                sendPhase("CANCELLED")
                return
            }
            instrumentation.runOnMainSync { cue.setMessage("녹음이 끝났습니다. 두 방식으로 비교 중입니다.") }
            val original = samples.copyOf()
            val results = JSONObject()
            for (mode in order) {
                sendPhase("DECODING_$mode")
                val began = SystemClock.elapsedRealtime()
                val bytes = SttContentProbe.decode(model.absolutePath, samples,
                    mode == "beam5", SttContentProbe.promptFor(mode),
                    noFallback = mode == SttContentProbe.NO_FALLBACK_ID)
                val elapsed = SystemClock.elapsedRealtime() - began
                assertTrue("입력 PCM이 변경됐습니다", original.contentEquals(samples))
                val text = bytes?.decodeToString()?.trim()
                val termPresence = JSONObject()
                for ((name, alternatives) in checks) {
                    termPresence.put(name, if (text == null) JSONObject.NULL else alternatives.any {
                        SttContentProbe.normalized(text).contains(SttContentProbe.normalized(it))
                    })
                }
                val modeResult = JSONObject().put("status", when {
                    text == null -> "ERROR"
                    text.isEmpty() -> "EMPTY"
                    else -> "TEXT"
                }).put("accepted", if (silence || text.isNullOrEmpty()) JSONObject.NULL
                    else SttContentProbe.matches(text, accepted))
                    .put("unexpectedText", if (!silence || text == null) JSONObject.NULL else text.isNotEmpty())
                    .put("termPresence", termPresence).put("elapsedWithModelLoadMs", elapsed)
                if (fieldReferences != null) {
                    modeResult.put("fieldErrors", JSONObject(SttFieldEvaluation.summarize(text, fieldReferences)))
                }
                results.put(mode, modeResult)
            }
            val result = JSONObject().put("caseId", caseId).put("buildRef", buildRef)
                .put("modelSha256", modelHash).put("samples", samples.size).put("sampleRate", 16000)
                .put("order", order.joinToString("-"))
                .put("comparison", comparison).put("inputKind", inputKind)
                .put("promptId", if (prompt == null) JSONObject.NULL else comparison)
                .put("promptSha256", promptHash ?: JSONObject.NULL)
                .put("startTrigger", "user-button").put("startWaitMs", startWaitMs)
                .put("vad", "not-applied-to-either-mode").put("samePcmUnchanged", true).put("results", results)
            if (referenceSet != null) result.put("referenceSet", referenceSet)
            instrumentation.sendStatus(0, Bundle().apply { putString("probeResult", result.toString()) })
            // 테스트 완료는 인식 정확도 성공이 아니다. accepted=false/ERROR도 결과로 남긴다.
        } finally {
            instrumentation.runOnMainSync { cue.dismiss() }
        }
    }

    /** 명시 실행하는 합성 문자열 직렬화 검증. 마이크·모델·도움 세션을 사용하지 않는다. */
    @Test fun fieldDiagnosticsFromSyntheticText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("sttFieldProbeSmoke") == "true")
        val accepted = listOf("내일 오전 아홉 시 반 이후 서울에서 부산 가는 기차표 찾아줘",
            "내일 오전 9시 반 이후 서울에서 부산 가는 기차표 찾아줘")
        val references = requireNotNull(SttFieldEvaluation.referencesFor(
            SttFieldEvaluation.REFERENCE_SET, "nf-am-1", "speech", accepted))
        val text = accepted.first().replace("오전", "5전").replace("이후", "2요")
        val diagnostic = JSONObject(SttFieldEvaluation.summarize(text, references))
        assertEquals("MISMATCH", diagnostic.getString("status"))
        assertEquals(3, diagnostic.getInt("distance"))
        val fields = diagnostic.getJSONObject("byField")
        assertEquals(2, fields.length())
        assertEquals(1, fields.getJSONObject("AM_PM").getInt("substitutions"))
        assertEquals(2, fields.getJSONObject("RELATION").getInt("substitutions"))
        assertFalse(diagnostic.toString().contains(text))
        val failed = JSONObject(SttFieldEvaluation.summarize(null, references))
        assertEquals("ERROR", failed.getString("status"))
        assertTrue(failed.isNull("distance"))
        val silence = JSONObject(SttFieldEvaluation.summarize("합성 무발화 출력", emptyList()))
        assertEquals("SILENCE_SEPARATE", silence.getString("status"))
        assertTrue(silence.isNull("distance"))
        assertEquals(0, silence.getJSONObject("byField").length())
        instrumentation.sendStatus(0, Bundle().apply {
            putString("probeFieldCompatibility", JSONObject().put("schemaVerified", true)
                .put("rawTextAbsent", true).put("microphoneUsed", false).toString())
        })
    }

    /** 마이크 없이 기존 JNI 호출 형태만 확인한다. 인식 정확도 평가가 아니다. */
    @Test fun legacyModesDecodeSyntheticPcm() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("sttLegacyProbe") == "true")
        val target = instrumentation.targetContext
        assertTrue("Whisper 포함 Debug 빌드가 필요합니다", WhisperNative.available)
        val session = (target.applicationContext as BaroHelpApplication).container.session
        assertTrue("도움 세션을 닫고 시작하세요", session.state.value is HelpSessionState.Idle)
        val model = File(target.filesDir, "ggml-base.bin")
        assertTrue("로컬 모델 준비 필요", model.isFile && model.canRead())
        val samples = FloatArray(16000)
        val original = samples.copyOf()
        val results = JSONObject()
        for (mode in listOf("greedy", "beam5", SttContentProbe.RAIL_PROMPT_ID)) {
            val bytes = SttContentProbe.decode(model.absolutePath, samples,
                mode == "beam5", SttContentProbe.promptFor(mode))
            assertNotNull("기존 JNI 호출 실패: $mode", bytes)
            assertTrue("합성 PCM이 변경됐습니다", original.contentEquals(samples))
            results.put(mode, if (bytes!!.isEmpty()) "EMPTY" else "TEXT")
        }
        assertNull("Beam과 힌트 동시 적용을 거부해야 합니다",
            SttContentProbe.decode(model.absolutePath, samples, true, SttContentProbe.RAIL_PROMPT))
        assertNull("재시도 후보와 Beam 동시 적용을 거부해야 합니다",
            SttContentProbe.decode(model.absolutePath, samples, true, noFallback = true))
        assertNull("재시도 후보와 힌트 동시 적용을 거부해야 합니다",
            SttContentProbe.decode(model.absolutePath, samples, false, SttContentProbe.RAIL_PROMPT, true))
        instrumentation.sendStatus(0, Bundle().apply {
            putString("probeCompatibility", JSONObject().put("inputKind", "synthetic-zero")
                .put("samples", samples.size).put("samePcmUnchanged", true)
                .put("invalidCombinationsRejected", true).put("results", results).toString())
        })
    }

    @SuppressLint("MissingPermission")
    private fun record(durationMs: Int, startRecording: (AudioRecord) -> Boolean): FloatArray? {
        val rate = 16000
        val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0)
        val recorder = AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, 2048))
        val samples = FloatArray(rate * durationMs / 1000)
        val chunk = ShortArray(1024)
        var size = 0
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED)
            if (!startRecording(recorder)) return null
            val deadline = SystemClock.elapsedRealtime() + durationMs + 3000
            while (size < samples.size && SystemClock.elapsedRealtime() < deadline) {
                val read = recorder.read(chunk, 0, minOf(chunk.size, samples.size - size), AudioRecord.READ_NON_BLOCKING)
                check(read >= 0)
                if (read == 0) Thread.sleep(10)
                for (i in 0 until read) samples[size++] = chunk[i] / 32768f
            }
            check(size == samples.size) { "녹음 입력 대기시간 초과" }
            return samples
        } finally {
            try { if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop() }
            finally { recorder.release() }
        }
    }
}
