#ifndef NDEBUG
#include <jni.h>
#include <memory>
#include <string>
#include <vector>
#include "whisper.h"

// 명시 실행 평가 전용. 제품 transcribe·모델 설정과 앱 세션을 변경하지 않는다.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_barohelp_app_speech_SttContentProbe_decode(
        JNIEnv * env, jobject, jstring path, jfloatArray input, jboolean beam, jstring prompt,
        jboolean no_fallback) {
    try {
        if ((beam && prompt) || (no_fallback && (beam || prompt))) return nullptr;
        const int count = env->GetArrayLength(input);
        if (count <= 0 || count > WHISPER_SAMPLE_RATE * 15) return nullptr;
        std::vector<float> samples(count);
        env->GetFloatArrayRegion(input, 0, count, samples.data());
        if (env->ExceptionCheck()) return nullptr;
        const char * filename = env->GetStringUTFChars(path, nullptr);
        if (!filename) return nullptr;
        const std::string model(filename);
        env->ReleaseStringUTFChars(path, filename);
        std::string initial_prompt;
        if (prompt) {
            const char * hint = env->GetStringUTFChars(prompt, nullptr);
            if (!hint) return nullptr;
            initial_prompt = hint;
            env->ReleaseStringUTFChars(prompt, hint);
        }
        auto config = whisper_context_default_params();
        config.use_gpu = false;
        std::unique_ptr<whisper_context, decltype(&whisper_free)> context(
            whisper_init_from_file_with_params(model.c_str(), config), whisper_free);
        if (!context) return nullptr;

        // B0를 main 9b31a95의 설정과 맞춘다. E1은 strategy/beam size만 바꾼다.
        auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        params.language = "ko";
        params.n_threads = 4;
        params.print_progress = false;
        params.print_realtime = false;
        params.print_timestamps = false;
        params.print_special = false;
        // 후보는 온도 재시도만 끈다. 기준선의 기본 temperature_inc(0.2)는 유지한다.
        if (no_fallback) params.temperature_inc = 0.0f;
        if (beam) {
            params.strategy = WHISPER_SAMPLING_BEAM_SEARCH;
            params.beam_search.beam_size = 5;
        }
        // 이 문자열은 whisper_full이 끝날 때까지 유지한다. B0/beam은 nullptr 그대로다.
        if (prompt) params.initial_prompt = initial_prompt.c_str();
        if (whisper_full(context.get(), params, samples.data(), count) != 0) return nullptr;
        std::string text;
        for (int i = 0; i < whisper_full_n_segments(context.get()); ++i) {
            text += whisper_full_get_segment_text(context.get(), i);
        }
        auto output = env->NewByteArray(static_cast<jsize>(text.size()));
        if (output) env->SetByteArrayRegion(output, 0, static_cast<jsize>(text.size()),
                                           reinterpret_cast<const jbyte *>(text.data()));
        return output;
    } catch (...) {
        return nullptr;
    }
}
#endif
