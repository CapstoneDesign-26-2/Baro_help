package com.barohelp.app.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.SpeechEvent
import com.barohelp.app.engine.SpeechRecognition
import com.barohelp.app.engine.SpeechRecognitionEngine
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 호출자가 마이크 권한과 로컬 모델 파일을 준비한다. */
class WhisperSpeechRecognitionEngine(private val model: File) : SpeechRecognitionEngine {
    private val active = Mutex()

    override fun start(): SpeechRecognition = object : SpeechRecognition {
        private val finished = AtomicBoolean()
        private val collected = AtomicBoolean()
        private val recording = AtomicBoolean()

        override val events = flow {
            if (!collected.compareAndSet(false, true)) {
                emit(SpeechEvent.Failed(EngineError.NOT_AVAILABLE))
                return@flow
            }
            emit(SpeechEvent.Preparing)
            val result = active.withLock { recognize(finished, recording) { emit(it) } }
            emit(result)
        }.flowOn(Dispatchers.IO)

        override fun finishSpeaking() {
            if (recording.get()) finished.set(true)
        }
    }

    private suspend fun recognize(
        finished: AtomicBoolean,
        recording: AtomicBoolean,
        event: suspend (SpeechEvent) -> Unit,
    ): SpeechEvent = try {
        if (!model.isFile || !model.canRead() || !WhisperNative.available) {
            SpeechEvent.Failed(EngineError.NOT_AVAILABLE)
        } else {
            val samples = record(finished, recording) { event(SpeechEvent.Ready) }
            event(SpeechEvent.Processing)
            currentCoroutineContext().ensureActive()
            val text = if (samples.isEmpty() || samples.all { it == 0f }) null
            else WhisperNative.transcribe(model.absolutePath, samples)?.decodeToString()?.trim()
            currentCoroutineContext().ensureActive()
            if (text.isNullOrEmpty()) SpeechEvent.Failed(EngineError.FAILED)
            else SpeechEvent.Final(text)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: SecurityException) {
        SpeechEvent.Failed(EngineError.NOT_AVAILABLE)
    } catch (_: Exception) {
        SpeechEvent.Failed(EngineError.FAILED)
    }

    @SuppressLint("MissingPermission")
    private suspend fun record(
        finished: AtomicBoolean,
        recording: AtomicBoolean,
        onReady: suspend () -> Unit,
    ): FloatArray {
        val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0)
        val samples = FloatArray(RATE * 30)
        val chunk = ShortArray(1024)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minimum, chunk.size * 2),
        )
        var size = 0
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED)
            currentCoroutineContext().ensureActive()
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            recording.set(true)
            onReady()
            while (!finished.get() && size < samples.size) {
                currentCoroutineContext().ensureActive()
                val read = recorder.read(chunk, 0, minOf(chunk.size, samples.size - size), AudioRecord.READ_NON_BLOCKING)
                check(read >= 0)
                if (read == 0) delay(10)
                for (index in 0 until read) samples[size++] = chunk[index] / 32768f
            }
        } finally {
            recording.set(false)
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            } finally {
                recorder.release()
            }
        }
        return samples.copyOf(size)
    }

    private companion object {
        const val RATE = 16_000
    }
}

internal object WhisperNative {
    val available = try {
        System.loadLibrary("baro_whisper")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    external fun transcribe(modelPath: String, samples: FloatArray): ByteArray?
}
