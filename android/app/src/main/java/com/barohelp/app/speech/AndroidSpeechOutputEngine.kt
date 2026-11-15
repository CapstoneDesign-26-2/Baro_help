package com.barohelp.app.speech

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.barohelp.app.engine.EngineError
import com.barohelp.app.engine.EngineResult
import com.barohelp.app.engine.SpeechOutputEngine
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 기본 TTS 서비스의 설치된 오프라인 한국어 음성만 사용한다. 앱이 전체 발화 제한시간을 적용한다. */
class AndroidSpeechOutputEngine(context: Context) : SpeechOutputEngine {
    private val applicationContext = context.applicationContext
    private val active = Mutex()

    override suspend fun speak(text: String): EngineResult<Unit> {
        currentCoroutineContext().ensureActive()
        if (text.isBlank() || text.length > TextToSpeech.getMaxSpeechInputLength()) {
            return EngineResult.Failure(EngineError.FAILED)
        }
        // 대기 중 취소된 요청은 TTS를 생성하지 않는다. 이전 호출의 정리 후 다음 호출을 시작한다.
        return active.withLock { withContext(Dispatchers.Main.immediate) { speakOnce(text) } }
    }

    private suspend fun speakOnce(text: String): EngineResult<Unit> {
        var tts: TextToSpeech? = null
        try {
            currentCoroutineContext().ensureActive()
            val initialized = CompletableDeferred<Int>()
            val engine = TextToSpeech(applicationContext) { initialized.complete(it) }
            tts = engine
            val status = withTimeoutOrNull(INIT_TIMEOUT_MILLIS) { initialized.await() }
                ?: return EngineResult.Failure(EngineError.TIMEOUT)
            if (status != TextToSpeech.SUCCESS) return EngineResult.Failure(EngineError.NOT_AVAILABLE)

            // setLanguage는 기본 음성/다운로드 경로를 선택할 수 있어, 설치된 voice를 먼저 고른다.
            val voices = engine.voices.orEmpty().filter { voice ->
                isKoreanTtsLocale(voice.locale) && !voice.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty()
            }
            val voice = voices.firstOrNull { it == engine.defaultVoice }
                ?: voices.sortedWith(compareByDescending<android.speech.tts.Voice> { it.locale.country in setOf("KR", "KOR") }
                    .thenByDescending { it.quality }.thenBy { it.name }).firstOrNull()
                ?: return EngineResult.Failure(EngineError.NOT_AVAILABLE)
            if (engine.setVoice(voice) != TextToSpeech.SUCCESS) {
                return EngineResult.Failure(EngineError.NOT_AVAILABLE)
            }
            if (engine.setSpeechRate(1.0f) != TextToSpeech.SUCCESS || engine.setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                ) != TextToSpeech.SUCCESS) return EngineResult.Failure(EngineError.FAILED)

            val utteranceId = UUID.randomUUID().toString()
            val completed = CompletableDeferred<EngineResult<Unit>>()
            val listener = object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) {
                    if (id == utteranceId) completed.complete(EngineResult.Success(Unit))
                }
                @Deprecated("플랫폼의 구형 오류 콜백도 처리한다")
                override fun onError(id: String?) = finishError(id, EngineError.FAILED)
                override fun onError(id: String?, errorCode: Int) = finishError(id, when (errorCode) {
                    TextToSpeech.ERROR_NOT_INSTALLED_YET -> EngineError.NOT_AVAILABLE
                    TextToSpeech.ERROR_NETWORK_TIMEOUT -> EngineError.TIMEOUT
                    else -> EngineError.FAILED
                })
                override fun onStop(id: String?, interrupted: Boolean) = finishError(id, EngineError.FAILED)
                private fun finishError(id: String?, error: EngineError) {
                    if (id == utteranceId) completed.complete(EngineResult.Failure(error))
                }
            }
            if (engine.setOnUtteranceProgressListener(listener) != TextToSpeech.SUCCESS) {
                return EngineResult.Failure(EngineError.FAILED)
            }
            currentCoroutineContext().ensureActive()
            if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId) != TextToSpeech.SUCCESS) {
                return EngineResult.Failure(EngineError.FAILED)
            }
            // speak의 요청 수락이나 isSpeaking=false를 재생 완료로 취급하지 않는다.
            return completed.await()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            return EngineResult.Failure(EngineError.NOT_AVAILABLE)
        } catch (_: Exception) {
            return EngineResult.Failure(EngineError.FAILED)
        } finally {
            // 취소 후에도 stop/shutdown 호출이 끝나기 전에는 mutex를 풀지 않는다.
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                runCatching { tts?.stop() }
                runCatching { tts?.shutdown() }
            }
        }
    }

    private companion object {
        const val INIT_TIMEOUT_MILLIS = 10_000L
    }
}

/** Samsung TTS 실기기는 ISO 639-2 kor를 반환하므로 ISO 639-1 ko와 함께 인정한다. */
internal fun isKoreanTtsLocale(locale: Locale): Boolean = locale.language in setOf("ko", "kor")
