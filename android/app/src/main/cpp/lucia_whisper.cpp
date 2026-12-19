// Lucía's ears: one whisper.cpp model kept in memory and used two ways.
//  · live: a short voice order from the microphone (greedy, one segment, no context, few tokens: fast).
//  · file: a whole recording or video in blocks (beam search, context kept between blocks, a callback per segment and
//    for the progress), on its own whisper_state so it never disturbs the live one. The weights are shared: changing
//    mode never loads the model again.
// A shared_mutex guards the model: transcriptions hold it shared, loading or freeing it holds it alone, so a model
// change while Lucía listens waits for the current pass and never frees memory under it.
#include <jni.h>
#include <algorithm>
#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <unistd.h>
#include <memory>
#include <mutex>
#include <shared_mutex>
#include <string>
#include <vector>
#include "whisper.h"

namespace {
std::shared_mutex modelLock;   // the model itself
std::mutex liveLock;           // the context's own state: one live pass at a time
whisper_context * model = nullptr;
std::string modelKey;
std::atomic<long> generation{0};

struct Env {
    JavaVM * vm = nullptr;
    JNIEnv * env = nullptr;
    bool attached = false;
    explicit Env(JavaVM * machine) : vm(machine) {
        if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
            if (vm->AttachCurrentThread(&env, nullptr) == JNI_OK) attached = true; else env = nullptr;
        }
    }
    ~Env() { if (attached) vm->DetachCurrentThread(); }
};

struct Signal {
    JavaVM * vm = nullptr;
    jobject flag = nullptr;      // AtomicBoolean: true = stop
    jmethodID get = nullptr;
    jobject listener = nullptr;  // SegmentListener (file mode only)
    jmethodID segment = nullptr;
    jmethodID progress = nullptr;
    long offset = 0;             // where this block starts in the whole file, in centiseconds
};

bool setUp(JNIEnv * env, Signal & s, jobject stop, jobject listener) {
    env->GetJavaVM(&s.vm);
    s.flag = env->NewGlobalRef(stop);
    jclass flagType = env->GetObjectClass(stop);
    s.get = env->GetMethodID(flagType, "get", "()Z");
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(flagType);
    if (listener) {
        s.listener = env->NewGlobalRef(listener);
        jclass type = env->GetObjectClass(listener);
        // A missing method leaves NoSuchMethodError pending; no JNI call may follow it, so clear it at once.
        s.segment = env->GetMethodID(type, "segment", "([BJJ)V");
        if (env->ExceptionCheck()) env->ExceptionClear();
        s.progress = env->GetMethodID(type, "progress", "(I)V");
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(type);
    }
    return s.flag && s.get && (!listener || (s.listener && s.segment && s.progress));
}

void tearDown(JNIEnv * env, Signal & s) {
    if (s.flag) env->DeleteGlobalRef(s.flag);
    if (s.listener) env->DeleteGlobalRef(s.listener);
}

// A backend may call back on a worker thread: JNI environments belong to their threads.
bool aborted(void * data) {
    auto & s = *static_cast<Signal *>(data);
    Env e(s.vm);
    return !e.env || e.env->CallBooleanMethod(s.flag, s.get);
}

void segments(whisper_context *, whisper_state * state, int fresh, void * data) {
    auto & s = *static_cast<Signal *>(data);
    Env e(s.vm);
    if (!e.env) return;
    const int total = whisper_full_n_segments_from_state(state);
    for (int i = std::max(0, total - fresh); i < total; ++i) {
        const char * text = whisper_full_get_segment_text_from_state(state, i);
        const auto size = static_cast<jsize>(text ? strlen(text) : 0);
        jbyteArray bytes = e.env->NewByteArray(size);
        if (!bytes) return;
        if (size) e.env->SetByteArrayRegion(bytes, 0, size, reinterpret_cast<const jbyte *>(text));
        const jlong t0 = (whisper_full_get_segment_t0_from_state(state, i) + s.offset) * 10;
        const jlong t1 = (whisper_full_get_segment_t1_from_state(state, i) + s.offset) * 10;
        e.env->CallVoidMethod(s.listener, s.segment, bytes, t0, t1);
        e.env->DeleteLocalRef(bytes);
        if (e.env->ExceptionCheck()) { e.env->ExceptionClear(); return; }
    }
}

void progressed(whisper_context *, whisper_state *, int percent, void * data) {
    auto & s = *static_cast<Signal *>(data);
    Env e(s.vm);
    if (!e.env) return;
    e.env->CallVoidMethod(s.listener, s.progress, percent);
    if (e.env->ExceptionCheck()) e.env->ExceptionClear();
}

std::string string(JNIEnv * env, jstring value) {
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

// large-v3-turbo: 32 encoder layers but only 4 decoder layers. It was never trained to translate.
bool canTranslate(whisper_context * ctx) {
    return whisper_is_multilingual(ctx) && whisper_model_n_text_layer(ctx) > 4;
}

// A model in the shared folder comes as "/proc/self/fd/N": a descriptor Android's document provider opened for Arka.
// Opening that path again goes through the storage check under Arka's own identity, which refuses files another
// install (or the browser) created there, so the model looked missing while it was on the phone. It is read through a
// copy of the descriptor instead; a plain file (Arka's private folder) is opened by its path as before.
whisper_context * openModel(const std::string & path, whisper_context_params params, bool withState) {
    static const std::string fdPrefix = "/proc/self/fd/";
    if (path.rfind(fdPrefix, 0) == 0) {
        const int fd = std::atoi(path.c_str() + fdPrefix.size());
        const int copy = fd > 2 ? dup(fd) : -1;
        FILE * file = copy >= 0 ? fdopen(copy, "rb") : nullptr;
        if (copy >= 0 && !file) close(copy);
        if (file && fseek(file, 0, SEEK_SET) == 0) {
            whisper_model_loader loader{};
            loader.context = file;
            loader.read = [](void * ctx, void * out, size_t size) { return fread(out, 1, size, static_cast<FILE *>(ctx)); };
            loader.eof = [](void * ctx) { return feof(static_cast<FILE *>(ctx)) != 0; };
            loader.close = [](void * ctx) { fclose(static_cast<FILE *>(ctx)); };
            return withState ? whisper_init_with_params(&loader, params) : whisper_init_with_params_no_state(&loader, params);
        }
        if (file) fclose(file);
    }
    return withState ? whisper_init_from_file_with_params(path.c_str(), params)
                     : whisper_init_from_file_with_params_no_state(path.c_str(), params);
}

// Loads [path] as [key] unless it is already the model in memory. Caller holds modelLock alone.
bool loadLocked(const std::string & key, const std::string & path) {
    if (model && modelKey == key) return true;
    if (model) { whisper_free(model); model = nullptr; modelKey.clear(); }
    auto params = whisper_context_default_params();
    params.use_gpu = false;
    try {
        model = openModel(path, params, true);
    } catch (...) {
        model = nullptr;
    }
    if (!model) return false;
    modelKey = key;
    ++generation;
    return true;
}

// Holds the model shared, loading it first (alone) when another one, or none, is in memory.
std::shared_lock<std::shared_mutex> ready(const std::string & key, const std::string & path) {
    {
        std::shared_lock<std::shared_mutex> shared(modelLock);
        if (model && modelKey == key) return shared;
    }
    {
        std::unique_lock<std::shared_mutex> alone(modelLock);
        loadLocked(key, path);
    }
    std::shared_lock<std::shared_mutex> shared(modelLock);
    if (!model || modelKey != key) shared.unlock();
    return shared;
}

jbyteArray bytes(JNIEnv * env, const std::string & text) {
    const auto size = static_cast<jsize>(text.size());
    jbyteArray out = env->NewByteArray(size);
    if (out && size) env->SetByteArrayRegion(out, 0, size, reinterpret_cast<const jbyte *>(text.data()));
    return out;
}

struct FileJob {
    whisper_state * state = nullptr;
    long generation = 0;
    std::string key;
    int threads = 4;
    int beam = 3;
    bool translate = false;
    std::string language;
};
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_zirakusa_gatewayhub_assistant_NativeWhisper_canLoad(JNIEnv * env, jobject, jstring path) {
    const std::string filename = string(env, path);
    if (filename.empty()) return JNI_FALSE;
    auto params = whisper_context_default_params();
    params.use_gpu = false;
    bool valid = false;
    try {
        std::unique_ptr<whisper_context, decltype(&whisper_free)> context(
            openModel(filename, params, false), whisper_free);
        valid = context && whisper_is_multilingual(context.get());
    } catch (...) {
        valid = false;
    }
    return valid ? JNI_TRUE : JNI_FALSE;
}

/** Loads the model now (for example while the person is still talking), freeing the previous one first. */
extern "C" JNIEXPORT jboolean JNICALL
Java_com_zirakusa_gatewayhub_assistant_NativeWhisper_load(JNIEnv * env, jobject, jstring key, jstring path) {
    const std::string k = string(env, key), p = string(env, path);
    if (k.empty() || p.empty()) return JNI_FALSE;
    std::unique_lock<std::shared_mutex> alone(modelLock);
    return loadLocked(k, p) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_zirakusa_gatewayhub_assistant_NativeWhisper_release(JNIEnv *, jobject) {
    std::unique_lock<std::shared_mutex> alone(modelLock);
    if (model) { whisper_free(model); model = nullptr; modelKey.clear(); ++generation; }
}

/** Live order: [pcm] is 16 kHz mono, already in [-1, 1]. Returns the UTF-8 text, or null. */
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_zirakusa_gatewayhub_assistant_NativeWhisper_live(
        JNIEnv * env, jobject, jstring key, jstring path, jfloatArray pcm, jint length, jint threads, jboolean precise, jobject stop) {
    if (length <= 0 || length > env->GetArrayLength(pcm) || length > WHISPER_SAMPLE_RATE * 30) return nullptr;
    std::vector<float> samples(length);
    env->GetFloatArrayRegion(pcm, 0, length, samples.data());
    if (env->ExceptionCheck()) return nullptr;
    auto held = ready(string(env, key), string(env, path));
    if (!held.owns_lock()) return nullptr;
    std::lock_guard<std::mutex> one(liveLock);

    Signal signal{};
    if (!setUp(env, signal, stop, nullptr)) { tearDown(env, signal); return nullptr; }
    // [precise]: the last pass of an order, once the person stopped talking. Beam search over the whole audio context, with
    // Spanish words of orders as the prompt, so names and verbs come out right; the partial passes stay greedy and quick.
    auto params = whisper_full_default_params(precise ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY);
    params.greedy.best_of = 1;
    params.beam_search.beam_size = 5;
    params.language = "es";
    params.translate = false;
    params.n_threads = threads;
    params.no_context = true;        // a pause must not make it repeat the last order
    params.single_segment = true;
    params.no_timestamps = true;
    params.suppress_blank = true;
    params.suppress_nst = true;
    params.max_tokens = precise ? 96 : 64;
    params.temperature_inc = precise ? 0.2f : 0.0f;   // partials: no slow retries, the next window comes soon anyway
    // Each encoder position is 20 ms; one second of padding keeps short partials quick. The precise pass uses all of it
    // (0): the model was trained on 30 s windows and a cut one loses words, above all in Spanish.
    params.audio_ctx = precise ? 0 : std::min(whisper_n_audio_ctx(model), std::max(160, (length + 319) / 320 + 50));
    if (precise) params.initial_prompt = "Órdenes en español para el teléfono: abre, cierra, pon música, reproduce en Spotify, "
        "YouTube, llama a, manda un mensaje, pon una alarma, temporizador, linterna, volumen, Stone.";
    params.print_realtime = params.print_progress = params.print_timestamps = params.print_special = false;
    params.abort_callback = aborted;
    params.abort_callback_user_data = &signal;

    const int result = aborted(&signal) ? -1 : whisper_full(model, params, samples.data(), length);
    tearDown(env, signal);
    if (result != 0) return nullptr;
    std::string text;
    for (int i = 0; i < whisper_full_n_segments(model); ++i) text += whisper_full_get_segment_text(model, i);
    return bytes(env, text);
}

/** Starts a whole-file transcription on its own state. 0 when the model cannot load. */
extern "C" JNIEXPORT jlong JNICALL
Java_com_zirakusa_gatewayhub_assistant_NativeWhisper_fileOpen(
        JNIEnv * env, jobject, jstring key, jstring path, jint threads, jint beam, jboolean translate, jstring language) {
    const std::string k = string(env, key);
    auto held = ready(k, string(env, path));
    if (!held.owns_lock()) return 0;
    auto * job = new FileJob();
    job->state = whisper_init_state(model);
    if (!job->state) { delete job; return 0; }
    job->generation = generation.load();
    job->key = k;
    job->threads = std::clamp(static_cast<int>(threads), 1, 8);
    job->beam = std::clamp(static_cast<int>(beam), 1, 8);
    job->translate = translate == JNI_TRUE && canTranslate(model);
    job->language = string(env, language);
    if (job->language.empty()) job->language = "auto";
    return reinterpret_cast<jlong>(job);
}

/**
 * One block of the file ([offsetMs] from its start). Segments go to the listener with times in the whole file.
 * 0: done; 1: the model changed meanwhile (open the file job again and repeat the block); -1: failed or cancelled.
 */
extern "C" JNIEXPORT jint JNICALL
Java_com_zirakusa_gatewayhub_assistant_NativeWhisper_fileChunk(
        JNIEnv * env, jobject, jlong handle, jfloatArray pcm, jint length, jlong offsetMs, jobject listener, jobject stop) {
    auto * job = reinterpret_cast<FileJob *>(handle);
    if (!job || length <= 0 || length > env->GetArrayLength(pcm)) return -1;
    std::vector<float> samples(length);
    env->GetFloatArrayRegion(pcm, 0, length, samples.data());
    if (env->ExceptionCheck()) return -1;
    std::shared_lock<std::shared_mutex> held(modelLock);
    if (!model || modelKey != job->key || generation.load() != job->generation) return 1;

    Signal signal{};
    if (!setUp(env, signal, stop, listener)) { tearDown(env, signal); return -1; }
    signal.offset = static_cast<long>(offsetMs / 10);
    auto params = whisper_full_default_params(WHISPER_SAMPLING_BEAM_SEARCH);
    params.beam_search.beam_size = job->beam;
    params.language = job->language.c_str();
    params.translate = job->translate;
    params.n_threads = job->threads;
    params.no_context = false;       // the previous block's words help with the next one
    params.suppress_blank = true;
    params.suppress_nst = true;
    params.print_realtime = params.print_progress = params.print_timestamps = params.print_special = false;
    params.new_segment_callback = segments;
    params.new_segment_callback_user_data = &signal;
    params.progress_callback = progressed;
    params.progress_callback_user_data = &signal;
    params.abort_callback = aborted;
    params.abort_callback_user_data = &signal;

    const int result = aborted(&signal) ? -1 : whisper_full_with_state(model, job->state, params, samples.data(), length);
    tearDown(env, signal);
    if (result != 0) return -1;
    // «auto» makes Whisper run the encoder twice on every block (once only to guess the language). The first block that
    // says something fixes the language for the rest of the file, so each later block costs one encoder pass.
    if (job->language == "auto" && whisper_full_n_segments_from_state(job->state) > 0) {
        const int id = whisper_full_lang_id_from_state(job->state);
        const char * found = id >= 0 ? whisper_lang_str(id) : nullptr;
        if (found) job->language = found;
    }
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_zirakusa_gatewayhub_assistant_NativeWhisper_fileClose(JNIEnv *, jobject, jlong handle) {
    auto * job = reinterpret_cast<FileJob *>(handle);
    if (!job) return;
    if (job->state) whisper_free_state(job->state);
    delete job;
}

/** [encoder layers, decoder layers, multilingual 0/1, can translate 0/1] of the model in memory, or null. */
extern "C" JNIEXPORT jintArray JNICALL
Java_com_zirakusa_gatewayhub_assistant_NativeWhisper_describe(JNIEnv * env, jobject) {
    std::shared_lock<std::shared_mutex> held(modelLock);
    if (!model) return nullptr;
    const jint values[] = { whisper_model_n_audio_layer(model), whisper_model_n_text_layer(model),
                            whisper_is_multilingual(model) ? 1 : 0, canTranslate(model) ? 1 : 0 };
    jintArray out = env->NewIntArray(4);
    if (out) env->SetIntArrayRegion(out, 0, 4, values);
    return out;
}
