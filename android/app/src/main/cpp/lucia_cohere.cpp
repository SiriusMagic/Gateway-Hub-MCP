// Cohere Transcribe 2.0 nano for Lucía's dictation (optional engine, beta). The model is two GGUF files the person
// puts in the shared folder (Descargas/model/): the decoder and its audio encoder (mmproj). llama.cpp's mtmd encodes
// 16 kHz mono audio for the cross attention; the decoder writes the text greedily, in Spanish, verbatim.
// One model in memory at a time, behind a lock; nothing leaves the phone.

#include <jni.h>

#include <mutex>
#include <string>
#include <vector>

#include "llama.h"
#include "mtmd.h"
#include "mtmd-helper.h"

#pragma clang diagnostic ignored "-Wdeprecated-declarations"

namespace {

std::mutex lock;
llama_model * model = nullptr;
llama_context * context = nullptr;
mtmd_context * audio = nullptr;
std::string loaded;

// Audio up to ~40 s fits one encoder pass (the encoder needs the whole clip in one batch).
constexpr int BATCH = 2048;
constexpr int MAX_TOKENS = 160;

void release_locked() {
    if (audio) { mtmd_free(audio); audio = nullptr; }
    if (context) { llama_free(context); context = nullptr; }
    if (model) { llama_model_free(model); model = nullptr; }
    loaded.clear();
}

void quiet(ggml_log_level, const char *, void *) {}

bool load_locked(const std::string & decoder, const std::string & encoder, int threads) {
    const std::string key = decoder + "\n" + encoder;
    if (model && context && audio && key == loaded) return true;
    release_locked();
    llama_log_set(quiet, nullptr);
    mtmd_helper_log_set(quiet, nullptr);
    llama_backend_init();
    const auto mp = llama_model_default_params();
    model = llama_model_load_from_file(decoder.c_str(), mp);
    if (!model || !llama_model_has_encoder(model)) { release_locked(); return false; }
    auto cp = llama_context_default_params();
    cp.n_ctx = BATCH;
    cp.n_batch = BATCH;
    cp.n_ubatch = BATCH;
    cp.n_threads = threads;
    cp.n_threads_batch = threads;
    cp.no_perf = true;
    context = llama_init_from_model(model, cp);
    if (!context) { release_locked(); return false; }
    auto ap = mtmd_context_params_default();
    ap.use_gpu = false;
    ap.n_threads = threads;
    ap.print_timings = false;
    ap.warmup = false;
    audio = mtmd_init_from_file(encoder.c_str(), model, ap);
    if (!audio || !mtmd_support_audio(audio)) { release_locked(); return false; }
    loaded = key;
    return true;
}

std::string text(JNIEnv * env, jstring s) {
    const char * chars = env->GetStringUTFChars(s, nullptr);
    std::string out = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

bool stopped(JNIEnv * env, jobject flag, jmethodID get) {
    if (!flag || !get) return false;
    const bool stop = env->CallBooleanMethod(flag, get);
    if (env->ExceptionCheck()) { env->ExceptionClear(); return true; }
    return stop;
}

/** Only letters the model may use for a language token: «es», «en»… (anything else means auto-detect). */
std::string language_token(const std::string & code) {
    if (code.size() < 2 || code.size() > 3) return "<|unklang|>";
    for (char c : code) if (c < 'a' || c > 'z') return "<|unklang|>";
    return "<|" + code + "|>";
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_zirakusa_gatewayhub_assistant_NativeCohere_load(JNIEnv * env, jobject, jstring decoder, jstring encoder, jint threads) {
    std::lock_guard<std::mutex> guard(lock);
    return load_locked(text(env, decoder), text(env, encoder), threads > 0 ? threads : 4) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_zirakusa_gatewayhub_assistant_NativeCohere_release(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> guard(lock);
    release_locked();
}

/** The words in [pcm] (16 kHz mono, [-1, 1]) as UTF-8, or null when it failed or was cancelled. */
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_zirakusa_gatewayhub_assistant_NativeCohere_transcribe(JNIEnv * env, jobject, jstring decoder, jstring encoder,
        jfloatArray pcm, jint length, jint threads, jstring language, jobject cancelled) {
    std::lock_guard<std::mutex> guard(lock);
    if (!load_locked(text(env, decoder), text(env, encoder), threads > 0 ? threads : 4)) return nullptr;
    const jsize available = env->GetArrayLength(pcm);
    if (length <= 0 || length > available) return nullptr;
    std::vector<float> samples(static_cast<size_t>(length));
    env->GetFloatArrayRegion(pcm, 0, length, samples.data());

    jmethodID get = nullptr;
    if (cancelled) {
        jclass type = env->GetObjectClass(cancelled);
        get = env->GetMethodID(type, "get", "()Z");
        if (env->ExceptionCheck()) { env->ExceptionClear(); get = nullptr; }
        env->DeleteLocalRef(type);
    }

    llama_memory_clear(llama_get_memory(context), true);
    // The model's own template: the audio, then the task (punctuation, verbatim, language).
    const std::string prompt = std::string(mtmd_default_marker()) +
        "<|startofcontext|><|startoftranscript|><|pnc|><|verbatim|>" + language_token(text(env, language));
    mtmd_bitmap * clip = mtmd_bitmap_init_from_audio(samples.size(), samples.data());
    if (!clip) return nullptr;
    mtmd_input_chunks * chunks = mtmd_input_chunks_init();
    mtmd_input_text input{prompt.c_str(), prompt.size(), false, true};
    const mtmd_bitmap * clips[] = {clip};
    llama_pos past = 0;
    const bool ready = mtmd_tokenize(audio, chunks, &input, clips, 1) == 0 && !stopped(env, cancelled, get) &&
        mtmd_helper_eval_chunks(audio, context, chunks, 0, 0, BATCH, true, &past) == 0;
    mtmd_input_chunks_free(chunks);
    mtmd_bitmap_free(clip);
    if (!ready) return nullptr;

    const llama_vocab * vocab = llama_model_get_vocab(model);
    llama_sampler * greedy = llama_sampler_init_greedy();
    std::string out;
    bool ok = true;
    for (int i = 0; i < MAX_TOKENS; i++) {
        if (stopped(env, cancelled, get)) { ok = false; break; }
        llama_token token = llama_sampler_sample(greedy, context, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        char piece[256];
        const int n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (n > 0) out.append(piece, static_cast<size_t>(n));
        llama_batch next = llama_batch_get_one(&token, 1);
        if (llama_decode(context, next) != 0) break;
    }
    llama_sampler_free(greedy);
    if (!ok) return nullptr;
    jbyteArray result = env->NewByteArray(static_cast<jsize>(out.size()));
    if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte *>(out.data()));
    return result;
}
