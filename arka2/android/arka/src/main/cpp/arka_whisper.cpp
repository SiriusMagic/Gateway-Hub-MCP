// Whisper en el panel del asistente: una frase de unos segundos, 16 kHz mono en [-1, 1]. Un modelo en memoria, detrás de un
// cerrojo; nada que ver con el que cargue el chat. No abre red ni puertos.

#include <jni.h>

#include <algorithm>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "whisper.h"

namespace {

std::mutex lock;
whisper_context * model = nullptr;
std::string loaded;

void quiet(wsp_ggml_log_level, const char *, void *) {}

void release_locked() {
    if (model) { whisper_free(model); model = nullptr; }
    loaded.clear();
}

bool load_locked(const std::string & path) {
    if (model && loaded == path) return true;
    release_locked();
    whisper_log_set(quiet, nullptr);
    auto params = whisper_context_default_params();
    params.use_gpu = false;
    model = whisper_init_from_file_with_params(path.c_str(), params);
    if (!model) return false;
    loaded = path;
    return true;
}

std::string text(JNIEnv * env, jstring s) {
    const char * chars = env->GetStringUTFChars(s, nullptr);
    std::string out = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

// whisper.cpp pregunta desde sus propios hilos: cada uno tiene que presentarse a Java.
struct Stop {
    JavaVM * vm = nullptr;
    jobject flag = nullptr;
    jmethodID get = nullptr;
};

bool stopped(void * data) {
    auto & s = *static_cast<Stop *>(data);
    JNIEnv * env = nullptr;
    bool attached = false;
    if (s.vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
#ifdef __ANDROID__
        attached = s.vm->AttachCurrentThread(&env, nullptr) == JNI_OK;
#else
        attached = s.vm->AttachCurrentThread(reinterpret_cast<void **>(&env), nullptr) == JNI_OK;
#endif
        if (!attached) return true;
    }
    const bool stop = env->CallBooleanMethod(s.flag, s.get);
    if (attached) s.vm->DetachCurrentThread();
    return stop;
}

}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_zirakusa_gatewayhub_voz_NativeWhisper_load(JNIEnv * env, jobject, jstring path) {
    std::lock_guard<std::mutex> one(lock);
    return load_locked(text(env, path)) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_zirakusa_gatewayhub_voz_NativeWhisper_release(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> one(lock);
    release_locked();
}

// El texto en UTF-8, o null si se paró o falló. [last]: la pasada buena, con la frase entera ya dicha.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_zirakusa_gatewayhub_voz_NativeWhisper_transcribe(
        JNIEnv * env, jobject, jstring path, jfloatArray pcm, jint threads, jstring language, jboolean last, jobject cancelled) {
    const jsize length = env->GetArrayLength(pcm);
    if (length <= 0 || length > WHISPER_SAMPLE_RATE * 30) return nullptr;
    // Whisper no escribe nada con menos de un segundo: se completa con silencio.
    std::vector<float> samples(std::max<jsize>(length, WHISPER_SAMPLE_RATE * 11 / 10), 0.0f);
    env->GetFloatArrayRegion(pcm, 0, length, samples.data());
    if (env->ExceptionCheck()) return nullptr;
    const std::string file = text(env, path);
    const std::string lang = text(env, language);

    std::lock_guard<std::mutex> one(lock);
    if (!load_locked(file)) return nullptr;

    Stop stop;
    env->GetJavaVM(&stop.vm);
    jclass type = env->GetObjectClass(cancelled);
    stop.get = env->GetMethodID(type, "get", "()Z");
    env->DeleteLocalRef(type);
    if (!stop.get) return nullptr;
    stop.flag = env->NewGlobalRef(cancelled);
    if (!stop.flag) return nullptr;

    const int n = static_cast<int>(samples.size());
    auto params = whisper_full_default_params(last ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY);
    params.greedy.best_of = 1;
    params.beam_search.beam_size = 5;
    params.language = whisper_lang_id(lang.c_str()) >= 0 ? lang.c_str() : "auto";
    params.translate = false;
    params.n_threads = std::clamp(static_cast<int>(threads), 1, 8);
    params.no_context = true;
    params.single_segment = !last;
    params.no_timestamps = true;
    params.suppress_blank = true;
    params.suppress_nst = true;
    params.max_tokens = last ? 160 : 96;
    // Lo que se va enseñando no reintenta: la siguiente pasada llega enseguida.
    params.temperature_inc = last ? 0.2f : 0.0f;
    // Cada posición son 20 ms. Solo lo provisional recorta la ventana: con ella entera entiende mejor.
    params.audio_ctx = last ? 0 : std::min(whisper_n_audio_ctx(model), std::max(256, (n + 319) / 320 + 64));
    // Las palabras de las órdenes, en español: así «linterna» o «reproduce» no salen con otra ortografía.
    if (last && lang == "es") params.initial_prompt = "Órdenes en español para el teléfono: abre, cierra, pon música, reproduce en Spotify, "
        "YouTube, llama a, manda un mensaje, pon una alarma, temporizador, linterna, volumen, Stone.";
    params.print_realtime = params.print_progress = params.print_timestamps = params.print_special = false;
    params.abort_callback = stopped;
    params.abort_callback_user_data = &stop;

    const int result = stopped(&stop) ? -1 : whisper_full(model, params, samples.data(), n);
    std::string out;
    if (result == 0 && !stopped(&stop)) {
        for (int i = 0; i < whisper_full_n_segments(model); ++i) out += whisper_full_get_segment_text(model, i);
    }
    const bool good = result == 0 && !stopped(&stop);
    env->DeleteGlobalRef(stop.flag);
    if (!good) return nullptr;
    const auto size = static_cast<jsize>(out.size());
    jbyteArray bytes = env->NewByteArray(size);
    if (bytes && size) env->SetByteArrayRegion(bytes, 0, size, reinterpret_cast<const jbyte *>(out.data()));
    return bytes;
}
