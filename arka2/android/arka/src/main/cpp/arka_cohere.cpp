// Cohere Transcribe 2.0 nano (Apache-2.0) en el teléfono. Son dos GGUF: el que escribe y su codificador de audio (mmproj).
// llama.cpp (mtmd) codifica 16 kHz mono y el otro escribe el texto. Un modelo en memoria a la vez, detrás de un cerrojo.
// No abre red ni puertos.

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

// Hasta unos 40 s caben en una pasada (el codificador necesita el trozo entero en un lote).
constexpr int BATCH = 2048;
// Hablando deprisa salen 5 o 6 piezas por segundo. Con el idioma equivocado el modelo se repite sin parar: ahí se corta.
constexpr int TOKENS_BASE = 24;
constexpr int TOKENS_PER_SECOND = 10;
constexpr int RATE = 16000;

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

/** «es» → <|es|>, si el modelo conoce ese idioma; si no, que lo averigüe él. */
std::string language_token(const std::string & code) {
    const std::string unknown = "<|unklang|>";
    if (code.size() != 2) return unknown;
    for (char c : code) if (c < 'a' || c > 'z') return unknown;
    const std::string token = "<|" + code + "|>";
    llama_token ids[8];
    const int n = llama_tokenize(llama_model_get_vocab(model), token.c_str(), static_cast<int32_t>(token.size()), ids, 8, false, true);
    return n == 1 ? token : unknown;
}

/** Dónde empieza una repetición que ya ocupa el final (6 veces lo mismo, 12 piezas como poco); -1 si no la hay. */
int loop_start(const std::vector<llama_token> & t) {
    const int n = static_cast<int>(t.size());
    for (int period = 1; period <= 8; period++) {
        int i = n - 1;
        while (i - period >= 0 && t[i] == t[i - period]) i--;
        const int run = n - 1 - i + period;
        if (run >= 6 * period && run >= 12) return n - run;
    }
    return -1;
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_zirakusa_gatewayhub_voz_NativeCohere_load(JNIEnv * env, jobject, jstring decoder, jstring encoder, jint threads) {
    std::lock_guard<std::mutex> guard(lock);
    return load_locked(text(env, decoder), text(env, encoder), threads > 0 ? threads : 4) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_zirakusa_gatewayhub_voz_NativeCohere_release(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> guard(lock);
    release_locked();
}

/** El texto de [pcm] (16 kHz mono, de -1 a 1) en UTF-8; null si falló o se paró. En [loops], 1 si se repetía sin acabar: el
 * texto es lo de antes de repetirse. */
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_zirakusa_gatewayhub_voz_NativeCohere_transcribe(JNIEnv * env, jobject, jstring decoder, jstring encoder,
        jfloatArray pcm, jint length, jint threads, jstring language, jobject cancelled, jintArray loops) {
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
    // La plantilla del modelo: el audio y luego el encargo (con puntuación, palabra por palabra, idioma).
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
    std::vector<llama_token> tokens;
    std::vector<size_t> starts;
    bool ok = true;
    jint looping = 1;
    const int limit = TOKENS_BASE + TOKENS_PER_SECOND * length / RATE;
    for (int i = 0; i < limit; i++) {
        if (stopped(env, cancelled, get)) { ok = false; break; }
        llama_token token = llama_sampler_sample(greedy, context, -1);
        if (llama_vocab_is_eog(vocab, token)) { looping = 0; break; }
        tokens.push_back(token);
        starts.push_back(out.size());
        const int loop = loop_start(tokens);
        if (loop >= 0) { out.resize(starts[static_cast<size_t>(loop)]); break; }
        char piece[256];
        const int n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (n > 0) out.append(piece, static_cast<size_t>(n));
        llama_batch next = llama_batch_get_one(&token, 1);
        if (llama_decode(context, next) != 0) { ok = false; break; }
    }
    llama_sampler_free(greedy);
    if (!ok) return nullptr;
    env->SetIntArrayRegion(loops, 0, 1, &looping);
    jbyteArray result = env->NewByteArray(static_cast<jsize>(out.size()));
    if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte *>(out.data()));
    return result;
}
