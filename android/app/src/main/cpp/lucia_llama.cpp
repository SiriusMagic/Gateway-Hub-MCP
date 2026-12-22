#include <jni.h>
#include <algorithm>
#include <chrono>
#include <memory>
#include <mutex>
#include <random>
#include <string>
#include <vector>
#include "llama.h"
#include "mtmd.h"
#include "mtmd-helper.h"

#pragma clang diagnostic ignored "-Wdeprecated-declarations"

// The phone's chat model. Generation and load settings come from Kotlin (GenerationSettings, already checked there):
// floats = {temperature, top_p, min_p, repeat_penalty}, ints = {top_k, context, seed, repeat_last_n}. Null keeps the old
// fixed values. Vision (an image in the chat) uses llama.cpp's mtmd with the model's projector (mmproj GGUF).
namespace {
constexpr int default_context = 4096;
constexpr int batch_size = 128;
constexpr int vision_batch = 512;

struct Model {
    llama_model * weights;
    ~Model() { llama_model_free(weights); }
};

struct Session {
    const llama_vocab * vocab;
    llama_context * context = nullptr;
    llama_sampler * sampler = nullptr;
    mtmd_context * vision = nullptr;
    int remaining;
    int decoded = 0;
    int prompt_tokens = 0;
    std::vector<llama_token> prompt;

    ~Session() {
        if (sampler) llama_sampler_free(sampler);
        if (vision) mtmd_free(vision);
        if (context) llama_free(context);
    }
};

void quiet(ggml_log_level, const char *, void *) {}

struct Settings {
    float temperature = 0.7f, top_p = 0.8f, min_p = 0.0f, repeat = 1.0f;
    int top_k = 20, context = default_context, seed = -1, last_n = 64;
    // KV cache: 0 = f16 (llama.cpp's default), 1 = q8_0 for K and V (half the memory; needs Flash Attention, on CPU too).
    int kv = 0;
};

Settings read(JNIEnv * env, jfloatArray floats, jintArray ints) {
    Settings s;
    if (floats && env->GetArrayLength(floats) >= 4) {
        float f[4];
        env->GetFloatArrayRegion(floats, 0, 4, f);
        s.temperature = f[0]; s.top_p = f[1]; s.min_p = f[2]; s.repeat = f[3];
    }
    if (ints && env->GetArrayLength(ints) >= 4) {
        jint i[4];
        env->GetIntArrayRegion(ints, 0, 4, i);
        s.top_k = i[0]; s.context = std::clamp(static_cast<int>(i[1]), 512, 32768); s.seed = i[2]; s.last_n = i[3];
    }
    if (ints && env->GetArrayLength(ints) >= 5) {
        jint kv;
        env->GetIntArrayRegion(ints, 4, 1, &kv);
        s.kv = kv == 1 ? 1 : 0;
    }
    return s;
}

llama_context * open_context(llama_model * weights, int context, int batch, int threads, int kv = 0) {
    auto params = llama_context_default_params();
    if (kv == 1) {
        params.type_k = GGML_TYPE_Q8_0;
        params.type_v = GGML_TYPE_Q8_0;
        params.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;
    }
    params.n_ctx = context;
    params.n_batch = batch;
    params.n_ubatch = batch;
    params.n_threads = threads;
    params.n_threads_batch = threads;
    params.no_perf = true;
    return llama_init_from_model(weights, params);
}

void add_sampler(JNIEnv * env, Session & session, const Settings & s, bool deterministic, jstring grammar) {
    session.sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    // A GBNF grammar (Lucía's tool choice): the model can only write JSON with a real tool's name. Invalid → none.
    if (grammar != nullptr) {
        const char * text = env->GetStringUTFChars(grammar, nullptr);
        auto * constrained = llama_sampler_init_grammar(session.vocab, text, "root");
        env->ReleaseStringUTFChars(grammar, text);
        if (constrained) llama_sampler_chain_add(session.sampler, constrained);
    }
    if (deterministic) {
        llama_sampler_chain_add(session.sampler, llama_sampler_init_greedy());
        return;
    }
    if (s.repeat != 1.0f && s.last_n != 0) {
        llama_sampler_chain_add(session.sampler, llama_sampler_init_penalties(
            llama_vocab_n_tokens(session.vocab), s.last_n, s.repeat, 0.0f, 0.0f));
    }
    llama_sampler_chain_add(session.sampler, llama_sampler_init_top_k(s.top_k));
    llama_sampler_chain_add(session.sampler, llama_sampler_init_top_p(s.top_p, 1));
    if (s.min_p > 0.0f) llama_sampler_chain_add(session.sampler, llama_sampler_init_min_p(s.min_p, 1));
    if (s.temperature <= 0.0f) {
        llama_sampler_chain_add(session.sampler, llama_sampler_init_greedy());
        return;
    }
    llama_sampler_chain_add(session.sampler, llama_sampler_init_temp(s.temperature));
    llama_sampler_chain_add(session.sampler, llama_sampler_init_dist(s.seed < 0 ? LLAMA_DEFAULT_SEED : static_cast<uint32_t>(s.seed)));
}

std::string bytes(JNIEnv * env, jbyteArray input) {
    const auto size = env->GetArrayLength(input);
    std::string out(size, '\0');
    env->GetByteArrayRegion(input, 0, size, reinterpret_cast<jbyte *>(out.data()));
    return out;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_zirakusa_gatewayhub_assistant_local_NativeLlama_load(JNIEnv * env, jobject, jstring path) {
    static std::once_flag initialized;
    std::call_once(initialized, [] {
        llama_log_set(quiet, nullptr);
        mtmd_helper_log_set(quiet, nullptr);
        llama_backend_init();
    });
    const char * filename = env->GetStringUTFChars(path, nullptr);
    if (!filename) return 0;
    auto params = llama_model_default_params();
    params.n_gpu_layers = 0;  // CPU only: this build has no GPU backend.
    auto * model = llama_model_load_from_file(filename, params);
    env->ReleaseStringUTFChars(path, filename);
    return model ? reinterpret_cast<jlong>(new Model{model}) : 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_zirakusa_gatewayhub_assistant_local_NativeLlama_unload(JNIEnv *, jobject, jlong model) {
    delete reinterpret_cast<Model *>(model);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_zirakusa_gatewayhub_assistant_local_NativeLlama_begin(
        JNIEnv * env, jobject, jlong model, jbyteArray input, jint threads, jint limit, jboolean deterministic, jstring grammar,
        jfloatArray floats, jintArray ints) {
    auto * weights = reinterpret_cast<Model *>(model)->weights;
    const Settings s = read(env, floats, ints);
    if (limit >= s.context - 64) return 0;
    auto session = std::make_unique<Session>();
    session->vocab = llama_model_get_vocab(weights);
    session->remaining = limit;

    const std::string prompt = bytes(env, input);
    session->prompt.resize(s.context - limit);
    const int count = llama_tokenize(session->vocab, prompt.data(), prompt.size(), session->prompt.data(),
                                     session->prompt.size(), false, true);
    if (count <= 0) return 0;
    session->prompt.resize(count);
    session->prompt_tokens = count;

    session->context = open_context(weights, s.context, batch_size, threads, s.kv);
    if (!session->context) return 0;
    add_sampler(env, *session, s, deterministic, grammar);
    return reinterpret_cast<jlong>(session.release());
}

/** Like begin, with one image: [input] holds mtmd's marker where the image goes; [projector] is the mmproj GGUF. */
extern "C" JNIEXPORT jlong JNICALL
Java_com_zirakusa_gatewayhub_assistant_local_NativeLlama_beginImage(
        JNIEnv * env, jobject, jlong model, jstring projector, jbyteArray input, jbyteArray image, jint threads, jint limit,
        jfloatArray floats, jintArray ints) {
    auto * weights = reinterpret_cast<Model *>(model)->weights;
    const Settings s = read(env, floats, ints);
    if (limit >= s.context - 64) return 0;
    auto session = std::make_unique<Session>();
    session->vocab = llama_model_get_vocab(weights);
    session->remaining = limit;
    session->context = open_context(weights, s.context, vision_batch, threads, s.kv);
    if (!session->context) return 0;

    const char * path = env->GetStringUTFChars(projector, nullptr);
    if (!path) return 0;
    auto vp = mtmd_context_params_default();
    vp.use_gpu = false;
    vp.n_threads = threads;
    vp.print_timings = false;
    vp.warmup = false;
    session->vision = mtmd_init_from_file(path, weights, vp);
    env->ReleaseStringUTFChars(projector, path);
    if (!session->vision || !mtmd_support_vision(session->vision)) return 0;

    const std::string picture = bytes(env, image);
    auto wrapped = mtmd_helper_bitmap_init_from_buf(session->vision, reinterpret_cast<const unsigned char *>(picture.data()),
        picture.size(), false, mtmd_helper_init_opt_default());
    if (!wrapped.bitmap) return 0;
    const std::string prompt = bytes(env, input);
    mtmd_input_chunks * chunks = mtmd_input_chunks_init();
    mtmd_input_text request{prompt.c_str(), prompt.size(), false, true};
    const mtmd_bitmap * pictures[] = {wrapped.bitmap};
    llama_pos past = 0;
    bool ready = mtmd_tokenize(session->vision, chunks, &request, pictures, 1) == 0;
    if (ready) {
        session->prompt_tokens = static_cast<int>(mtmd_helper_get_n_tokens(chunks));
        ready = session->prompt_tokens + limit < s.context &&
            mtmd_helper_eval_chunks(session->vision, session->context, chunks, 0, 0, vision_batch, true, &past) == 0;
    }
    mtmd_input_chunks_free(chunks);
    mtmd_bitmap_free(wrapped.bitmap);
    if (!ready) return 0;
    add_sampler(env, *session, s, false, nullptr);
    return reinterpret_cast<jlong>(session.release());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_zirakusa_gatewayhub_assistant_local_NativeLlama_prefill(JNIEnv * env, jobject, jlong handle) {
    auto & session = *reinterpret_cast<Session *>(handle);
    const auto remaining = static_cast<int>(session.prompt.size()) - session.decoded;
    if (remaining == 0) return false;
    const int count = std::min(batch_size, remaining);
    if (llama_decode(session.context, llama_batch_get_one(session.prompt.data() + session.decoded, count)) != 0) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Could not decode model prompt");
        return false;
    }
    session.decoded += count;
    return session.decoded < static_cast<int>(session.prompt.size());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_zirakusa_gatewayhub_assistant_local_NativeLlama_promptTokens(JNIEnv *, jobject, jlong handle) {
    return reinterpret_cast<Session *>(handle)->prompt_tokens;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_zirakusa_gatewayhub_assistant_local_NativeLlama_next(JNIEnv * env, jobject, jlong handle) {
    auto & session = *reinterpret_cast<Session *>(handle);
    if (session.remaining-- <= 0) return nullptr;
    llama_token token = llama_sampler_sample(session.sampler, session.context, -1);
    if (llama_vocab_is_eog(session.vocab, token)) return nullptr;

    std::vector<char> piece(128);
    int length = llama_token_to_piece(session.vocab, token, piece.data(), piece.size(), 0, false);
    if (length < 0) {
        piece.resize(-length);
        length = llama_token_to_piece(session.vocab, token, piece.data(), piece.size(), 0, false);
    }
    if (length < 0 || llama_decode(session.context, llama_batch_get_one(&token, 1)) != 0) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "Could not decode model token");
        return nullptr;
    }
    auto out = env->NewByteArray(length);
    if (out && length) env->SetByteArrayRegion(out, 0, length, reinterpret_cast<jbyte *>(piece.data()));
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_com_zirakusa_gatewayhub_assistant_local_NativeLlama_end(JNIEnv *, jobject, jlong session) {
    delete reinterpret_cast<Session *>(session);
}

/**
 * One benchmark repetition, like llama-bench: [pp] random prompt tokens decoded in batches, then [tg] tokens one by one,
 * each on a clean memory. Returns {prompt ms, generation ms}, or null when the model could not run it.
 */
extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_zirakusa_gatewayhub_assistant_local_NativeLlama_bench(JNIEnv * env, jobject, jlong model, jint pp, jint tg, jint threads) {
    auto * weights = reinterpret_cast<Model *>(model)->weights;
    const auto * vocab = llama_model_get_vocab(weights);
    const int batch = std::min(512, std::max(1, static_cast<int>(pp)));
    llama_context * context = open_context(weights, std::max(512, static_cast<int>(pp + tg) + 16), batch, threads);
    if (!context) return nullptr;
    std::mt19937 random(1234);
    const int vocabulary = llama_vocab_n_tokens(vocab);
    std::vector<llama_token> tokens(pp);
    for (auto & t : tokens) t = static_cast<llama_token>(random() % vocabulary);
    using clock = std::chrono::steady_clock;
    bool ok = true;
    llama_memory_clear(llama_get_memory(context), true);
    const auto p0 = clock::now();
    for (int done = 0; ok && done < pp; done += batch) {
        ok = llama_decode(context, llama_batch_get_one(tokens.data() + done, std::min(batch, static_cast<int>(pp) - done))) == 0;
    }
    llama_synchronize(context);
    const double prompt_ms = std::chrono::duration<double, std::milli>(clock::now() - p0).count();
    llama_memory_clear(llama_get_memory(context), true);
    llama_token token = llama_vocab_bos(vocab) >= 0 ? llama_vocab_bos(vocab) : 0;
    const auto g0 = clock::now();
    for (int i = 0; ok && i < tg; i++) {
        ok = llama_decode(context, llama_batch_get_one(&token, 1)) == 0;
        token = static_cast<llama_token>(random() % vocabulary);
    }
    llama_synchronize(context);
    const double gen_ms = std::chrono::duration<double, std::milli>(clock::now() - g0).count();
    llama_free(context);
    if (!ok) return nullptr;
    jdoubleArray out = env->NewDoubleArray(2);
    const double values[] = {prompt_ms, gen_ms};
    if (out) env->SetDoubleArrayRegion(out, 0, 2, values);
    return out;
}
