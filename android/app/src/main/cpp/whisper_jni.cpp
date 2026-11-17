#include <jni.h>
#include <memory>
#include <string>
#include <vector>
#include "whisper.h"

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_barohelp_app_speech_WhisperNative_transcribe(
        JNIEnv * env, jobject, jstring path, jfloatArray input) {
    const auto size = env->GetArrayLength(input);
    std::vector<float> samples(size);
    env->GetFloatArrayRegion(input, 0, size, samples.data());
    if (env->ExceptionCheck()) return nullptr;

    const char * filename = env->GetStringUTFChars(path, nullptr);
    if (!filename) return nullptr;
    auto context_params = whisper_context_default_params();
    context_params.use_gpu = false;
    std::unique_ptr<whisper_context, decltype(&whisper_free)> context(
        whisper_init_from_file_with_params(filename, context_params), whisper_free);
    env->ReleaseStringUTFChars(path, filename);
    if (!context) return nullptr;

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
    for (int i = 0; i < segments; ++i) text += whisper_full_get_segment_text(context.get(), i);
    auto output = env->NewByteArray(static_cast<jsize>(text.size()));
    if (output) env->SetByteArrayRegion(output, 0, static_cast<jsize>(text.size()),
                                       reinterpret_cast<const jbyte *>(text.data()));
    return output;
}
