// El motor visto desde Kotlin (motor/Motor.kt). Un modelo, una conversación en memoria y una generación a la vez.
// Lo que entra ya pasó por la lista cerrada de Peticion.kt. Nada de lo que pasa por aquí se escribe en el registro.
#include <jni.h>

#include <atomic>
#include <chrono>
#include <mutex>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

#include "chat.h"
#include "common.h"
#include "ggml-backend.h"
#include "llama-cpp.h"
#include "log.h"
#include "reparto.h"
#include "sampling.h"

namespace {

using reloj = std::chrono::steady_clock;
using json = common_json;

double ms(reloj::time_point desde) { return std::chrono::duration<double, std::milli>(reloj::now() - desde).count(); }

// Los fallos que se cuentan: un nombre, nunca un texto de dentro (podría citar la conversación).
struct Fallo : std::runtime_error { using std::runtime_error::runtime_error; };

struct Punto { int en; std::vector<uint8_t> estado; };

struct Motor {
    std::unique_ptr<reparto::Lado> lado;   // el otro teléfono, si el modelo está repartido; se va el último
    llama_model_ptr modelo;
    llama_context_ptr ctx;
    common_chat_templates_ptr plantilla;
    std::vector<llama_token> memoria;      // lo que hay leído en el contexto
    std::vector<Punto> puntos;             // de los modelos que no saben volver atrás (Qwen3.5)
    std::atomic<bool> parar{false};
    std::atomic<int> pausa{0};             // ms entre palabras: «baja el ritmo»
    std::atomic<int> hilos{4};
    std::mutex uno;

    bool roto() const { return lado && lado->roto(); }
    void olvidar() { llama_memory_clear(llama_get_memory(ctx.get()), true); memoria.clear(); puntos.clear(); }
};

struct Oyente {
    JNIEnv * env; jobject o; jmethodID trozo, leido;
    jbyteArray bytes(const std::string & s) const {
        jbyteArray a = env->NewByteArray((jsize) s.size());
        if (a) env->SetByteArrayRegion(a, 0, (jsize) s.size(), (const jbyte *) s.data());
        return a;
    }
    // Si el oyente lanza algo es que hay que dejarlo: la excepción de Kotlin es la que sale.
    void di(const std::string & nuevo) const {
        jbyteArray a = bytes(nuevo);
        env->CallVoidMethod(o, trozo, a);
        if (env->ExceptionCheck()) throw Fallo("PARADO");
        env->DeleteLocalRef(a);
    }
    void lee(int van, int total) const {
        env->CallVoidMethod(o, leido, van, total);
        if (env->ExceptionCheck()) throw Fallo("PARADO");
    }
};

std::string texto(JNIEnv * env, jbyteArray a) {
    std::string s((size_t) env->GetArrayLength(a), '\0');
    env->GetByteArrayRegion(a, 0, (jsize) s.size(), (jbyte *) s.data());
    return s;
}

void lanza(JNIEnv * env, const char * motivo) {
    if (env->ExceptionCheck()) return;
    env->ThrowNew(env->FindClass("com/zirakusa/arkaservidor/motor/FalloDelMotor"), motivo);
}

template <typename T> T dame(const json & j, const char * k, T otro) {
    return j.contains(k) && !j.at(k).is_null() ? j.at(k).get<T>() : otro;
}

// Hasta dónde hay letras enteras: una letra puede venir en dos palabras del modelo.
size_t enteras(const std::string & s) {
    const size_t n = s.size();
    for (size_t i = 1; i <= std::min<size_t>(3, n); i++) {
        const unsigned char c = s[n - i];
        if ((c & 0xC0) == 0x80) continue;
        const size_t largo = (c & 0xE0) == 0xC0 ? 2 : (c & 0xF0) == 0xE0 ? 3 : (c & 0xF8) == 0xF0 ? 4 : 1;
        return largo > i ? n - i : n;
    }
    return n;
}

void decodifica(Motor & m, const llama_token * t, int n) {
    const int r = llama_process(m.ctx.get(), LLAMA_PROCESS_TYPE_DECODE, common_batch_get_one(m.ctx.get(), t, n).get());
    if (m.lado) llama_synchronize(m.ctx.get());
    if (m.roto()) throw Fallo("AYUDANTE");   // aunque diga que fue bien: lo que se calculó sin el otro teléfono no vale
    if (r == 0) { m.memoria.insert(m.memoria.end(), t, t + n); return; }
    // A medias no se sabe qué quedó leído: la próxima vez se empieza de cero.
    m.olvidar();
    throw Fallo(r == 2 || m.parar ? "PARADO" : r == 1 ? "CONTEXTO" : "MOTOR");
}

void guardaPunto(Motor & m) {
    if (!llama_model_is_hybrid(m.modelo.get()) && !llama_model_is_recurrent(m.modelo.get())) return;
    const int en = (int) m.memoria.size();
    for (const auto & p : m.puntos) if (p.en == en) return;
    Punto p{en, std::vector<uint8_t>(llama_state_seq_get_size_ext(m.ctx.get(), 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY))};
    if (llama_state_seq_get_data_ext(m.ctx.get(), p.estado.data(), p.estado.size(), 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY) != p.estado.size()) return;
    if (m.puntos.size() >= 3) m.puntos.erase(m.puntos.begin());
    m.puntos.push_back(std::move(p));
}

// Deja en el contexto solo el principio común con [t] y dice cuánto es.
int aprovecha(Motor & m, const std::vector<llama_token> & t) {
    size_t igual = 0;
    // La última se vuelve a leer siempre: de ella salen las probabilidades de la primera palabra.
    while (igual < m.memoria.size() && igual + 1 < t.size() && m.memoria[igual] == t[igual]) igual++;
    auto * mem = llama_get_memory(m.ctx.get());
    if (igual == m.memoria.size()) return (int) igual;
    if (igual > 0 && llama_memory_seq_rm(mem, 0, (llama_pos) igual, -1)) { m.memoria.resize(igual); return (int) igual; }
    for (auto p = m.puntos.rbegin(); p != m.puntos.rend(); ++p) {
        if (p->en > (int) igual || p->en == 0) continue;
        const int en = p->en;
        if (llama_state_seq_set_data_ext(m.ctx.get(), p->estado.data(), p->estado.size(), 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY) == p->estado.size() &&
            llama_memory_seq_rm(mem, 0, en, -1)) {
            m.memoria.resize((size_t) en);
            while (!m.puntos.empty() && m.puntos.back().en > en) m.puntos.pop_back();
            return en;
        }
        break;
    }
    m.olvidar();
    return 0;
}

std::string genera(Motor & m, const json & p, const Oyente & oye) {
    m.parar = false;
    if (m.lado) m.lado->limpia();
    if (m.roto()) throw Fallo("AYUDANTE");
    const auto * vocab = llama_model_get_vocab(m.modelo.get());
    const int n_ctx = (int) llama_n_ctx(m.ctx.get());
    llama_set_n_threads(m.ctx.get(), m.hilos, m.hilos);

    common_chat_templates_inputs in;
    in.messages = common_chat_msgs_parse_oaicompat(p.at("messages"));
    if (p.contains("tools")) {
        in.tools = common_chat_tools_parse_oaicompat(p.at("tools"));
        if (p.contains("tool_choice")) in.tool_choice = common_chat_tool_choice_parse_oaicompat(p.at("tool_choice"), in.tools);
        in.parallel_tool_calls = dame(p, "parallel_tool_calls", false);
    }
    in.reasoning_format = COMMON_REASONING_FORMAT_AUTO;
    in.enable_thinking = dame(p, "enable_thinking", true) && common_chat_templates_support_enable_thinking(m.plantilla.get());
    common_chat_session charla(m.plantilla.get(), vocab, in);

    // Lo que escribió la persona se lee como letras: no puede hacerse pasar por las marcas de la plantilla.
    std::vector<llama_token> t;
    if (llama_vocab_get_add_bos(vocab)) t.push_back(llama_vocab_bos(vocab));
    for (const auto & parte : charla.prompt().parts) {
        const auto trozo = common_tokenize(vocab, parte.text, false, !parte.is_input());
        t.insert(t.end(), trozo.begin(), trozo.end());
    }
    if (t.empty()) throw Fallo("PETICION");
    if ((int) t.size() >= n_ctx - 8) throw Fallo("CONTEXTO");

    common_params_sampling s;
    s.seed = (uint32_t) dame(p, "seed", (int64_t) -1);
    s.temp = dame(p, "temperature", s.temp);
    s.top_k = dame(p, "top_k", s.top_k);
    s.top_p = dame(p, "top_p", s.top_p);
    s.min_p = dame(p, "min_p", s.min_p);
    s.typ_p = dame(p, "typical_p", s.typ_p);
    s.xtc_threshold = dame(p, "xtc_threshold", s.xtc_threshold);
    s.xtc_probability = dame(p, "xtc_probability", s.xtc_probability);
    s.penalty_last_n = dame(p, "penalty_last_n", s.penalty_last_n);
    s.penalty_repeat = dame(p, "penalty_repeat", s.penalty_repeat);
    s.penalty_freq = dame(p, "penalty_freq", s.penalty_freq);
    s.penalty_present = dame(p, "penalty_present", s.penalty_present);
    charla.apply_sampling(s);
    const int piensa_max = dame(p, "reasoning_budget_tokens", -1);
    if (piensa_max >= 0 && !charla.thinking_end_tags().empty()) {
        s.reasoning_budget_tokens = piensa_max;
        s.reasoning_budget_start = common_tokenize(vocab, charla.thinking_start_tag(), false, true);
        for (const auto & fin : charla.thinking_end_tags()) s.reasoning_budget_end.push_back(common_tokenize(vocab, fin, false, true));
        s.reasoning_budget_forced = common_tokenize(vocab, dame(p, "reasoning_budget_message", std::string()), false, false);
        s.reasoning_budget_forced.insert(s.reasoning_budget_forced.end(), s.reasoning_budget_end.front().begin(), s.reasoning_budget_end.front().end());
    }
    common_sampler_ptr muestra(common_sampler_init(m.modelo.get(), s));
    if (!muestra) throw Fallo("PETICION");

    std::vector<std::string> paradas = charla.additional_stops();
    if (p.contains("stop")) for (const auto & x : p.at("stop")) paradas.push_back(x.get<std::string>());

    // Leer. Se deja un punto justo antes de «ahora contesta»: hasta ahí será igual la próxima vez.
    auto t0 = reloj::now();
    const int usado = aprovecha(m, t);
    const int total = (int) t.size();
    const int abre = (int) common_tokenize(vocab, charla.generation_prompt(), false, true).size();
    const int punto = std::max(0, total - abre);
    const int lote = (int) llama_n_batch(m.ctx.get());
    for (int i = usado; i < total;) {
        const int hasta = i < punto ? std::min(punto, i + lote) : std::min(total, i + lote);
        decodifica(m, t.data() + i, hasta - i);
        i = hasta;
        if (i == punto) guardaPunto(m);
        oye.lee(i, total);
    }
    const double leer_ms = ms(t0);

    // Escribir.
    t0 = reloj::now();
    const int pedido = dame(p, "n_predict", -1);
    const int maximo = std::min(pedido < 0 ? n_ctx : pedido, n_ctx - total - 1);
    common_chat_input espera;        // lo escrito que todavía no se ha entregado
    common_chat_msg antes = charla.msg();
    auto entregado = reloj::now();
    std::string motivo = "limite";
    int escritos = 0;
    auto entrega = [&](const common_chat_input & trozo, bool fin) {
        std::string c, r;
        json h = json::array();
        try {
            const common_chat_msg ahora = fin ? charla.finish(trozo) : charla.feed(trozo);
            for (const auto & d : common_chat_msg_diff::compute_diffs(antes, ahora)) {
                c += d.content_delta;
                r += d.reasoning_content_delta;
                if (d.tool_call_index == std::string::npos) continue;
                json x = json::object();
                x["i"] = (int) d.tool_call_index;
                if (!d.tool_call_delta.name.empty()) x["n"] = d.tool_call_delta.name;
                x["a"] = d.tool_call_delta.arguments;
                h.push_back(x);
            }
            antes = ahora;
        } catch (const std::exception &) {}   // a medio escribir no se entiende: vale lo entendido hasta aquí
        entregado = reloj::now();
        if (c.empty() && r.empty() && h.empty()) return;
        json nuevo = json::object();
        if (!c.empty()) nuevo["c"] = c;
        if (!r.empty()) nuevo["r"] = r;
        if (!h.empty()) nuevo["h"] = h;
        oye.di(nuevo.dump_safe());
    };
    while (escritos < maximo) {
        if (m.parar) { motivo = "parado"; break; }
        const llama_token id = common_sampler_sample(muestra.get(), m.ctx.get(), -1);
        common_sampler_accept(muestra.get(), id, true);
        escritos++;
        if (llama_vocab_is_eog(vocab, id)) { motivo = "fin"; break; }
        espera.append(common_token_to_piece(vocab, id, s.preserved_tokens.count(id) > 0), id);

        size_t corta = std::string::npos, guarda = enteras(espera.text);
        for (const auto & x : paradas) {
            if (x.empty()) continue;
            corta = std::min(corta, espera.text.find(x));
            guarda = std::min(guarda, string_find_partial_stop(espera.text, x));
        }
        if (corta != std::string::npos) { espera.truncate(corta); motivo = "palabra"; break; }
        // Releer lo escrito cuesta: se entrega como mucho unas 15 veces por segundo.
        if (guarda > 0 && ms(entregado) > 66) {
            entrega(espera.substr(0, guarda), false);
            espera = espera.substr(guarda);
        }
        try { decodifica(m, &id, 1); } catch (const Fallo & f) {
            if (std::string(f.what()) != "PARADO") throw;
            motivo = "parado"; break;
        }
        if (const int d = m.pausa) std::this_thread::sleep_for(std::chrono::milliseconds(d));
    }
    if (motivo == "limite" && total + escritos >= n_ctx - 1) motivo = "contexto";
    espera.truncate(enteras(espera.text));
    entrega(espera, true);
    const double escribir_ms = ms(t0);

    json herramientas = json::array();
    if (motivo != "parado") {
        int n = 0;
        for (const auto & x : antes.tool_calls) {
            json f = json::object(), h = json::object();
            f["name"] = x.name;
            f["arguments"] = x.arguments;
            h["type"] = "function";
            h["id"] = x.id.empty() ? "llamada_" + std::to_string(n) : x.id;
            h["function"] = f;
            herramientas.push_back(h);
            n++;
        }
    }
    json fin = json::object();
    fin["content"] = antes.render_content();
    fin["reasoning_content"] = antes.reasoning_content;
    fin["tool_calls"] = herramientas;
    fin["motivo"] = motivo;
    fin["leidos"] = total - usado;
    fin["guardados"] = usado;
    fin["leer_ms"] = leer_ms;
    fin["escritos"] = escritos;
    fin["escribir_ms"] = escribir_ms;
    return fin.dump_safe();
}

Motor & de(jlong h) { return *reinterpret_cast<Motor *>(h); }

}  // namespace

#define JNI(tipo, nombre) extern "C" JNIEXPORT tipo JNICALL Java_com_zirakusa_arkaservidor_motor_Nativo_##nombre

// Prueba las variantes de la mejor a la peor: ggml no carga la que el teléfono no entiende.
JNI(jstring, preparar)(JNIEnv * env, jobject, jobjectArray variantes) {
    llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
    common_log_pause(common_log_main());
    for (jsize i = 0; i < env->GetArrayLength(variantes); i++) {
        auto j = (jstring) env->GetObjectArrayElement(variantes, i);
        const char * c = env->GetStringUTFChars(j, nullptr);
        const bool bien = ggml_backend_load(c) != nullptr;
        env->ReleaseStringUTFChars(j, c);
        if (bien) { llama_backend_init(); return j; }
    }
    return nullptr;
}

JNI(jlong, cargar)(JNIEnv * env, jobject, jbyteArray ruta, jint contexto, jint hilos, jint enlace, jlong prestado, jlong aqui) {
    try {
        auto m = std::make_unique<Motor>();
        const std::string archivo = texto(env, ruta);
        auto mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        // Repartido: las últimas capas, allí. Las palabras de entrada y de salida, aquí: si no, vuelve 1 MB por palabra.
        ggml_backend_dev_t aparatos[2] = {nullptr, nullptr};
        const float todo = 1;
        auto * cpu = ggml_backend_dev_buffer_type(ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU));
        const llama_model_tensor_buft_override en_casa[] = {{"token_embd", cpu}, {"^output", cpu}, {nullptr, nullptr}};
        if (enlace != 0) {
            const auto plan = reparto::plan(archivo, prestado, aqui);
            if (plan.capas == 0) throw Fallo("MEMORIA");
            m->lado = reparto::une(enlace);
            if (!m->lado) throw Fallo("AYUDANTE");
            m->lado->espera(plan.bytes);
            aparatos[0] = m->lado->aparato();
            mp.devices = aparatos;
            mp.tensor_split = &todo;
            mp.tensor_buft_overrides = en_casa;
            mp.n_gpu_layers = plan.capas + 1;
            mp.progress_callback = [](float, void * d) { return !static_cast<reparto::Lado *>(d)->roto(); };
            mp.progress_callback_user_data = m->lado.get();
        }
        m->modelo.reset(llama_model_load_from_file(archivo.c_str(), mp));
        if (m->roto()) throw Fallo("AYUDANTE");
        if (m->lado && !m->modelo) throw Fallo("MEMORIA");
        if (!m->modelo || !llama_model_has_decoder(m->modelo.get())) throw Fallo("MODELO");
        auto cp = llama_context_default_params();
        const int entrenado = llama_model_n_ctx_train(m->modelo.get());
        cp.n_ctx = (uint32_t) std::min<int>(contexto, entrenado > 0 ? entrenado : contexto);
        cp.n_batch = cp.n_ubatch = 256;    // lotes pequeños: menos memoria y se para antes
        cp.n_seq_max = 1;
        cp.n_threads = cp.n_threads_batch = hilos;
        cp.no_perf = true;
        m->hilos = hilos;
        cp.abort_callback = [](void * d) { return static_cast<Motor *>(d)->parar.load(); };
        cp.abort_callback_data = m.get();
        m->ctx.reset(llama_init_from_model(m->modelo.get(), cp));
        if (m->roto()) throw Fallo("AYUDANTE");
        if (!m->ctx) throw Fallo("MEMORIA");
        m->plantilla = common_chat_templates_init(m->modelo.get(), "");
        if (!common_chat_templates_was_explicit(m->plantilla.get())) throw Fallo("PLANTILLA");
        return reinterpret_cast<jlong>(m.release());
    } catch (const Fallo & f) { lanza(env, f.what()); }
    catch (const std::bad_alloc &) { lanza(env, "MEMORIA"); }
    catch (...) { lanza(env, "MODELO"); }
    return 0;
}

JNI(jint, contexto)(JNIEnv *, jobject, jlong h) { return (jint) llama_n_ctx(de(h).ctx.get()); }
JNI(void, parar)(JNIEnv *, jobject, jlong h) { de(h).parar = true; }
JNI(void, ritmo)(JNIEnv *, jobject, jlong h, jint hilos, jint pausa) { de(h).hilos = hilos; de(h).pausa = pausa; }
JNI(void, olvidar)(JNIEnv *, jobject, jlong h) { std::lock_guard<std::mutex> l(de(h).uno); de(h).olvidar(); }
JNI(void, soltar)(JNIEnv *, jobject, jlong h) {
    de(h).parar = true;
    { std::lock_guard<std::mutex> l(de(h).uno); }
    delete &de(h);
}

JNI(jbyteArray, generar)(JNIEnv * env, jobject, jlong h, jbyteArray peticion, jobject oyente) {
    Motor & m = de(h);
    std::lock_guard<std::mutex> l(m.uno);
    try {
        const jclass c = env->GetObjectClass(oyente);
        const Oyente oye{env, oyente, env->GetMethodID(c, "trozo", "([B)V"), env->GetMethodID(c, "leido", "(II)V")};
        return oye.bytes(genera(m, json::parse(texto(env, peticion)), oye));
    } catch (const Fallo & f) { lanza(env, f.what()); }
    catch (const std::bad_alloc &) { m.olvidar(); lanza(env, "MEMORIA"); }
    catch (...) { lanza(env, "PETICION"); }
    return nullptr;
}

// ——— El reparto (reparto.h) ———

JNI(jint, enlaceAbre)(JNIEnv *, jobject) { return reparto::abre(); }
JNI(void, enlaceCorta)(JNIEnv *, jobject, jint n) { reparto::corta(n); }
JNI(void, enlaceSuelta)(JNIEnv *, jobject, jint n) { reparto::suelta(n); }
JNI(void, enlaceRitmo)(JNIEnv *, jobject, jint n, jint hilos, jint pausa) { reparto::ritmo(n, hilos, pausa); }
JNI(jint, enlaceSaca)(JNIEnv * env, jobject, jint n, jbyteArray a, jint ms) {
    uint8_t b[16384];
    const int k = reparto::saca(n, b, std::min<int>(sizeof b, env->GetArrayLength(a)), ms);
    if (k > 0) env->SetByteArrayRegion(a, 0, k, (const jbyte *) b);
    return k;
}
JNI(jboolean, enlaceMete)(JNIEnv * env, jobject, jint n, jbyteArray de, jint cuanto) {
    uint8_t b[16384];
    for (jint van = 0; van < cuanto;) {
        const jint k = std::min<jint>(sizeof b, cuanto - van);
        env->GetByteArrayRegion(de, van, k, (jbyte *) b);
        if (env->ExceptionCheck() || !reparto::mete(n, b, k)) return JNI_FALSE;
        van += k;
    }
    return JNI_TRUE;
}
JNI(jlongArray, enlaceAvance)(JNIEnv * env, jobject, jint n) {
    const auto a = reparto::avance(n);
    const jlong x[] = {a.hechos, a.total};
    jlongArray r = env->NewLongArray(2);
    if (r) env->SetLongArrayRegion(r, 0, 2, x);
    return r;
}
JNI(void, servir)(JNIEnv * env, jobject, jint n, jint hilos, jlong tope, jbyteArray carpeta, jlong disco) {
    try { reparto::sirve(n, ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU), hilos, tope, texto(env, carpeta), disco); }
    catch (...) { reparto::corta(n); }
}
