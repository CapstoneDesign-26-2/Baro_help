package com.barohelp.app.speech

import android.Manifest
import android.app.AlertDialog
import android.view.WindowManager
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.barohelp.app.BaroHelpApplication
import com.barohelp.app.MainActivity
import com.barohelp.app.session.HelpSessionState
import java.io.File
import java.security.MessageDigest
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
        val silence = inputKind == "silence"
        val comparison = spec.optString("comparison", "beam5")
        val order = SttContentProbe.comparisonModes(comparison,
            spec.optBoolean("candidateFirst", spec.optBoolean("beamFirst", false)))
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
        val recordMs = spec.optInt("recordMs", 6500)
        require(recordMs in 1000..15000)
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
        lateinit var cue: AlertDialog
        instrumentation.runOnMainSync {
            cue = AlertDialog.Builder(activity).setTitle("STT 비교 평가")
                .setMessage("준비 중입니다. 잠시 후 ‘지금 말하세요’가 보이면 안내받은 문장을 한 번 말해 주세요.")
                .setCancelable(false).create()
            cue.show()
            cue.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        try {
            instrumentation.sendStatus(0, Bundle().apply { putString("probePhase", "COUNTDOWN") })
            Thread.sleep(3000)
            val samples = record(recordMs) {
                instrumentation.runOnMainSync {
                    cue.setMessage(if (silence) "지금은 말하지 마세요\n\n녹음이 끝날 때까지 조용히 기다려 주세요."
                        else "지금 말하세요\n\n안내받은 문장을 한 번 말하고 기다려 주세요.")
                }
                instrumentation.sendStatus(0, Bundle().apply { putString("probePhase", "RECORDING") })
            }
            instrumentation.runOnMainSync { cue.setMessage("녹음이 끝났습니다. 두 방식으로 비교 중입니다.") }
            val original = samples.copyOf()
            val results = JSONObject()
            for (mode in order) {
                instrumentation.sendStatus(0, Bundle().apply { putString("probePhase", "DECODING_$mode") })
                val began = SystemClock.elapsedRealtime()
                val bytes = SttContentProbe.decode(model.absolutePath, samples,
                    mode == "beam5", SttContentProbe.promptFor(mode))
                val elapsed = SystemClock.elapsedRealtime() - began
                assertTrue("입력 PCM이 변경됐습니다", original.contentEquals(samples))
                val text = bytes?.decodeToString()?.trim()
                val termPresence = JSONObject()
                for ((name, alternatives) in checks) {
                    termPresence.put(name, if (text == null) JSONObject.NULL else alternatives.any {
                        SttContentProbe.normalized(text).contains(SttContentProbe.normalized(it))
                    })
                }
                results.put(mode, JSONObject().put("status", when {
                    text == null -> "ERROR"
                    text.isEmpty() -> "EMPTY"
                    else -> "TEXT"
                }).put("accepted", if (silence || text.isNullOrEmpty()) JSONObject.NULL
                    else SttContentProbe.matches(text, accepted))
                    .put("unexpectedText", if (!silence || text == null) JSONObject.NULL else text.isNotEmpty())
                    .put("termPresence", termPresence).put("elapsedWithModelLoadMs", elapsed))
            }
            val result = JSONObject().put("caseId", caseId).put("buildRef", buildRef)
                .put("modelSha256", modelHash).put("samples", samples.size).put("sampleRate", 16000)
                .put("order", order.joinToString("-"))
                .put("comparison", comparison).put("inputKind", inputKind)
                .put("promptId", if (prompt == null) JSONObject.NULL else comparison)
                .put("promptSha256", promptHash ?: JSONObject.NULL)
                .put("vad", "not-applied-to-either-mode").put("samePcmUnchanged", true).put("results", results)
            instrumentation.sendStatus(0, Bundle().apply { putString("probeResult", result.toString()) })
            // 테스트 완료는 인식 정확도 성공이 아니다. accepted=false/ERROR도 결과로 남긴다.
        } finally {
            instrumentation.runOnMainSync { cue.dismiss() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun record(durationMs: Int, ready: () -> Unit): FloatArray {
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
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            val deadline = SystemClock.elapsedRealtime() + durationMs + 3000
            ready()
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
