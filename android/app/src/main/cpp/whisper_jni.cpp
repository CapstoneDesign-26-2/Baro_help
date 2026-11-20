#include <jni.h>
#include <memory>
#include <string>
#include <vector>
#include "whisper.h"
#ifndef NDEBUG
#include <android/log.h>
#include <atomic>
#include <cmath>
#include <algorithm>
#include <chrono>
#include <unistd.h>
#include <cerrno>
#endif

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_barohelp_app_speech_WhisperNative_transcribe(
        JNIEnv * env, jobject, jstring path, jfloatArray input) {
    const auto size = env->GetArrayLength(input);
    std::vector<float> samples(size);
    env->GetFloatArrayRegion(input, 0, size, samples.data());
    if (env->ExceptionCheck()) return nullptr;

#ifndef NDEBUG
    // 원본 음성·텍스트 없이 요청 단위 집계만 남긴다. Release에서는 컴파일 제외한다.
    static std::atomic<unsigned> next_probe{0};
    const auto probe = ++next_probe;
    double squares = 0.0;
    float peak = 0.0f;
    int nonzero = 0;
    for (float sample : samples) {
        squares += static_cast<double>(sample) * sample;
        peak = std::max(peak, std::abs(sample));
        if (sample != 0.0f) ++nonzero;
    }
    __android_log_print(ANDROID_LOG_DEBUG, "BaroSttProbe",
        "input id=%u samples=%d duration_ms=%.1f rms=%.8f peak=%.8f nonzero=%d",
        probe, size, size * 1000.0 / WHISPER_SAMPLE_RATE,
        size ? std::sqrt(squares / size) : 0.0, peak, nonzero);

    // 시간순 값 대신 정렬한 분포만 출력한다. 마지막 짧은 구간도 실제 길이로 정규화한다.
    constexpr int frame_samples = WHISPER_SAMPLE_RATE / 50;
    std::vector<double> frame_rms;
    for (int start = 0; start < size; start += frame_samples) {
        const int end = std::min(start + frame_samples, size);
        double sum = 0.0;
        for (int i = start; i < end; ++i) {
            sum += static_cast<double>(samples[i]) * samples[i];
        }
        frame_rms.push_back(std::sqrt(sum / (end - start)));
    }
    std::sort(frame_rms.begin(), frame_rms.end());
    const auto quantile = [&](double p) {
        if (frame_rms.empty()) return 0.0;
        const auto rank = std::max<size_t>(1, static_cast<size_t>(std::ceil(p * frame_rms.size())));
        return frame_rms[rank - 1];
    };
    __android_log_print(ANDROID_LOG_DEBUG, "BaroSttProbe",
        "frames id=%u frame_ms=20 count=%zu min=%.8f p10=%.8f p50=%.8f p90=%.8f p95=%.8f max=%.8f",
        probe, frame_rms.size(), frame_rms.empty() ? 0.0 : frame_rms.front(),
        quantile(0.1), quantile(0.5), quantile(0.9), quantile(0.95), quantile(1.0));
#endif

    const char * filename = env->GetStringUTFChars(path, nullptr);
    if (!filename) return nullptr;
#ifndef NDEBUG
    const std::string model_filename(filename);
#endif
    auto context_params = whisper_context_default_params();
    context_params.use_gpu = false;
    std::unique_ptr<whisper_context, decltype(&whisper_free)> context(
        whisper_init_from_file_with_params(filename, context_params), whisper_free);
    env->ReleaseStringUTFChars(path, filename);
    if (!context) return nullptr;

#ifndef NDEBUG
    // 모델이 배치된 Debug에서만 VAD 차단을 검증한다. Release에는 포함하지 않는다.
    {
        const auto begin = std::chrono::steady_clock::now();
        const auto parent = model_filename.find_last_of('/');
        const auto vad_path = model_filename.substr(0, parent + 1) + "ggml-silero-v6.2.0.bin";
        const bool model_missing = access(vad_path.c_str(), F_OK) != 0 && errno == ENOENT;
        const char * status = model_missing ? "MODEL_MISSING" : "LOAD_FAILED";
        int speech_segments = -1;
        if (!model_missing) {
            auto vad_context_params = whisper_vad_default_context_params();
            vad_context_params.use_gpu = false;
            vad_context_params.n_threads = 2;
            std::unique_ptr<whisper_vad_context, decltype(&whisper_vad_free)> vad(
                whisper_vad_init_from_file_with_params(vad_path.c_str(), vad_context_params), whisper_vad_free);
            status = "LOAD_FAILED";
            if (vad) {
                std::unique_ptr<whisper_vad_segments, decltype(&whisper_vad_free_segments)> detected(
                    whisper_vad_segments_from_samples(vad.get(), whisper_vad_default_params(), samples.data(), size),
                    whisper_vad_free_segments);
                status = "DETECT_FAILED";
                if (detected) {
                    speech_segments = whisper_vad_segments_n_segments(detected.get());
                    status = "OK";
                }
            }
        }
        const auto elapsed = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - begin).count();
        __android_log_print(ANDROID_LOG_DEBUG, "BaroSttProbe",
            "vad id=%u status=%s speech_segments=%d elapsed_ms=%lld",
            probe, status, speech_segments, static_cast<long long>(elapsed));
        if (!model_missing && speech_segments <= 0) {
            __android_log_print(ANDROID_LOG_DEBUG, "BaroSttProbe",
                "gate id=%u action=%s", probe, speech_segments == 0 ? "NO_SPEECH" : "VAD_FAILED");
            return nullptr; // 기존 엔진 Failed(FAILED)로 전달. 임의 문장을 확정하지 않는다.
        }
        __android_log_print(ANDROID_LOG_DEBUG, "BaroSttProbe",
            "gate id=%u action=%s", probe, model_missing ? "BYPASS_MISSING_MODEL" : "TRANSCRIBE");
    }
#endif

    auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.language = "ko";
    params.n_threads = 4;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    if (whisper_full(context.get(), params, samples.data(), size) != 0) return nullptr;

    std::string text;
    const int segments = whisper_full_n_segments(context.get());
#ifndef NDEBUG
    __android_log_print(ANDROID_LOG_DEBUG, "BaroSttProbe", "output id=%u segments=%d", probe, segments);
    for (int i = 0; i < segments; ++i) {
        __android_log_print(ANDROID_LOG_DEBUG, "BaroSttProbe",
            "segment id=%u index=%d no_speech_prob=%.6f", probe, i,
            whisper_full_get_segment_no_speech_prob(context.get(), i));
    }
#endif
    for (int i = 0; i < segments; ++i) text += whisper_full_get_segment_text(context.get(), i);
    auto output = env->NewByteArray(static_cast<jsize>(text.size()));
    if (output) env->SetByteArrayRegion(output, 0, static_cast<jsize>(text.size()),
                                       reinterpret_cast<const jbyte *>(text.data()));
    return output;
}
