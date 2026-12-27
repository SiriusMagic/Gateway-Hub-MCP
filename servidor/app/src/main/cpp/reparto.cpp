// Ver reparto.h. Esta unidad incluye ggml-rpc.cpp tal cual (hace falta su atención a un cliente, que es interna) y pone en
// lugar de su transport.cpp uno que no sabe abrir conexiones. llama.cpp no se modifica.
#include "reparto.h"

#include <dirent.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <unistd.h>

#include <stdexcept>

#include "ggml-backend-impl.h"
#include "ggml-impl.h"
#include "gguf.h"

// Con un enlace roto, ggml cierra el programa. Aquí no: si es el enlace, se marca y se sigue (lo que venga después falla
// enseguida y quien llama mira la marca); si es otra comprobación, se deja lo que se estaba haciendo.
namespace reparto { static void no_se_cierra(const char * motivo, ...); }
#undef GGML_ABORT
#define GGML_ABORT(...) reparto::no_se_cierra(__VA_ARGS__)
#include "ggml-rpc.cpp"

namespace reparto {

namespace {

constexpr size_t TUBO = 1 << 20;
constexpr uint64_t MB = 1024 * 1024;

class Tubo {
public:
    bool mete(const uint8_t * de, size_t n) {
        std::unique_lock<std::mutex> l(m);
        while (n > 0) {
            hay.wait(l, [&] { return cerrado || lleno < TUBO; });
            if (cerrado) return false;
            const size_t en = (inicio + lleno) % TUBO, k = std::min({n, TUBO - lleno, TUBO - en});
            memcpy(datos.data() + en, de, k);
            lleno += k; de += k; n -= k;
            hay.notify_all();
        }
        return true;
    }
    // Con [ms] < 0 espera lo que haga falta.
    int saca(uint8_t * a, size_t cabe, int ms) {
        std::unique_lock<std::mutex> l(m);
        auto algo = [&] { return cerrado || lleno > 0; };
        if (ms < 0) hay.wait(l, algo); else hay.wait_for(l, std::chrono::milliseconds(ms), algo);
        if (lleno == 0) return cerrado ? -1 : 0;
        const size_t k = std::min({cabe, lleno, TUBO - inicio});
        memcpy(a, datos.data() + inicio, k);
        inicio = (inicio + k) % TUBO; lleno -= k;
        hay.notify_all();
        return (int) k;
    }
    void cierra() { std::lock_guard<std::mutex> l(m); cerrado = true; hay.notify_all(); }
private:
    std::mutex m;
    std::condition_variable hay;
    std::vector<uint8_t> datos = std::vector<uint8_t>(TUBO);
    size_t inicio = 0, lleno = 0;
    bool cerrado = false;
};

struct Enlace {
    Tubo sale, entra;
    std::atomic<bool> roto{false}, usado{false};
    std::atomic<int64_t> hechos{0}, total{0};
    std::atomic<int> hilos{0}, pausa{0};
    void corta() { roto = true; sale.cierra(); entra.cierra(); }
};
using EnlacePtr = std::shared_ptr<Enlace>;

std::mutex cerrojo;
std::unordered_map<int, EnlacePtr> enlaces;
int siguiente = 1;

EnlacePtr busca(int n) {
    std::lock_guard<std::mutex> l(cerrojo);
    auto it = enlaces.find(n);
    return it == enlaces.end() ? nullptr : it->second;
}
// El nombre que ggml da a la conexión: «enlace:7». Cada enlace tiene el suyo, así que nada de uno roto sirve para el siguiente.
const char * const NOMBRE = "enlace";
EnlacePtr busca(const std::string & nombre) { return busca(atoi(nombre.c_str() + strlen(NOMBRE) + 1)); }
bool vivo(const EnlacePtr & e) { return e && !e->roto; }

// El enlace por el que habla este hilo: dentro de ggml no se puede preguntar.
thread_local EnlacePtr de_este_hilo;

// ——— Los pesos guardados en el ayudante ———

class Guardado {
public:
    Guardado(std::string carpeta, int64_t disco) : carpeta(std::move(carpeta)), disco(disco), desde(time(nullptr)) { if (!this->carpeta.empty()) unlink(parte().c_str()); }
    ~Guardado() { deja(); }
    const char * donde() const { return carpeta.empty() ? nullptr : carpeta.c_str(); }

    void empieza(uint64_t bytes) {
        deja();
        if (carpeta.empty() || bytes == 0 || !sitio(bytes)) return;
        fd = open(parte().c_str(), O_CREAT | O_TRUNC | O_WRONLY | O_CLOEXEC, 0600);
        faltan = bytes; hash = fnv_hash(nullptr, 0);
    }
    void sigue(const uint8_t * d, size_t n) {
        if (fd < 0) return;
        if (n > faltan) return deja();
        hash = fnv_hash(d, n, hash);
        for (size_t van = 0; van < n;) {
            const ssize_t k = write(fd, d + van, n - van);
            if (k < 0 && errno == EINTR) continue;
            if (k <= 0) return deja();
            van += (size_t) k;
        }
        if ((faltan -= n) > 0) return;
        const bool bien = fsync(fd) == 0;
        close(fd); fd = -1;
        if (!bien || rename(parte().c_str(), ruta(hash).c_str()) != 0) unlink(parte().c_str());
    }
    void deja() { if (fd >= 0) { close(fd); fd = -1; unlink(parte().c_str()); } }

    // ggml se fía de lo que lee: se comprueba antes, y lo que no cuadra se borra.
    void comprueba(uint64_t h) const {
        if (carpeta.empty()) return;
        const std::string r = ruta(h);
        const int f = open(r.c_str(), O_RDONLY | O_CLOEXEC);
        if (f < 0) return;
        std::vector<uint8_t> b(MB);
        uint64_t x = fnv_hash(nullptr, 0);
        ssize_t k;
        while ((k = read(f, b.data(), b.size())) > 0) x = fnv_hash(b.data(), (size_t) k, x);
        close(f);
        if (k != 0 || x != h) unlink(r.c_str()); else utimensat(AT_FDCWD, r.c_str(), nullptr, 0);
    }

private:
    std::string carpeta;
    int64_t disco;
    time_t desde;
    int fd = -1;
    uint64_t faltan = 0, hash = 0;

    std::string parte() const { return carpeta + "/parte"; }
    std::string ruta(uint64_t h) const { char n[17]; snprintf(n, sizeof n, "%016" PRIx64, h); return carpeta + "/" + n; }

    // Hace sitio quitando lo más viejo que no se haya usado con este enlace.
    bool sitio(uint64_t bytes) const {
        struct Uno { std::string ruta; int64_t bytes; time_t usado; };
        std::vector<Uno> hay;
        int64_t total = 0;
        DIR * d = opendir(carpeta.c_str());
        if (!d) return false;
        while (const dirent * x = readdir(d)) {
            const std::string r = carpeta + "/" + x->d_name;
            struct stat s;
            if (stat(r.c_str(), &s) != 0 || !S_ISREG(s.st_mode)) continue;
            hay.push_back({r, (int64_t) s.st_size, s.st_mtime});
            total += s.st_size;
        }
        closedir(d);
        std::sort(hay.begin(), hay.end(), [](const Uno & a, const Uno & b) { return a.usado < b.usado; });
        for (const auto & x : hay) {
            if (total + (int64_t) bytes <= disco) break;
            if (x.usado >= desde || unlink(x.ruta.c_str()) != 0) return false;
            total -= x.bytes;
        }
        struct statvfs v;
        // Un teléfono sin sitio deja de funcionar bien (Modelos.RESERVA).
        return total + (int64_t) bytes <= disco && statvfs(carpeta.c_str(), &v) == 0 &&
            (uint64_t) v.f_bavail * v.f_frsize > bytes + 500 * MB;
    }
};

// ——— Lo que el ayudante deja pasar. Una orden es: 1 byte, su largo en 8 y lo de dentro. ———

class Portero {
public:
    Portero(Enlace & e, Guardado & g, std::function<void(int)> hilos) : e(e), g(g), pon_hilos(std::move(hilos)) {}

    // Se llama con cada trozo recién leído. Falso: se acaba.
    bool pasa(void * d, size_t n) {
        if (n == 0) return true;
        if (paso == 0) {
            orden = *(uint8_t *) d;
            if (n != 1 || !vale()) return false;
            if (const int h = e.hilos; h != puestos) { pon_hilos(h); puestos = h; }
            if (orden == RPC_CMD_GRAPH_COMPUTE || orden == RPC_CMD_GRAPH_RECOMPUTE) {
                if (const int p = e.pausa) std::this_thread::sleep_for(std::chrono::milliseconds(p));
            }
            if (orden == RPC_CMD_FREE_BUFFER) guardados = 0;
            if (orden == RPC_CMD_GRAPH_COMPUTE && ++guardados > 512) return false;
            paso = 1;
            return true;
        }
        if (paso == 1) {
            uint64_t largo;
            if (n != sizeof largo) return false;
            memcpy(&largo, d, n);
            quedan = largo;
            // Lo que se recibe entero en memoria, antes de saber si vale, tiene un tope. Los pesos van a trozos.
            if (orden != RPC_CMD_SET_TENSOR && largo > (orden == RPC_CMD_SET_TENSOR_2D ? 64 * MB : 4 * MB)) return false;
            paso = largo == 0 ? 0 : 2;
            primero = true;
            return true;
        }
        if (n > quedan) return false;
        if (primero) {
            primero = false;
            if (orden == RPC_CMD_SET_TENSOR && n == sizeof(rpc_msg_set_tensor_req)) {
                auto * r = (rpc_msg_set_tensor_req *) d;
                // Se guarda aquí, a trozos y sin dejar archivos a medias; a ggml se le dice que no guarde.
                if (r->cache_flag) { r->cache_flag = 0; g.empieza(quedan - n); }
            } else if (orden == RPC_CMD_SET_TENSOR_HASH && n == sizeof(rpc_msg_set_tensor_hash_req)) {
                g.comprueba(((rpc_msg_set_tensor_hash_req *) d)->hash);
            } else if (orden == RPC_CMD_GET_TENSOR && n == sizeof(rpc_msg_get_tensor_req)) {
                if (((rpc_msg_get_tensor_req *) d)->size > 64 * MB) return false;
            } else if (orden == RPC_CMD_GET_TENSOR_2D && n == sizeof(rpc_msg_tensor_2d_req)) {
                const auto * r = (rpc_msg_tensor_2d_req *) d;
                if (r->size > 64 * MB || r->n_copies > 64 * MB || r->size * r->n_copies > 64 * MB) return false;
            }
        } else if (orden == RPC_CMD_SET_TENSOR) g.sigue((const uint8_t *) d, n);
        if ((quedan -= n) == 0) paso = 0;
        return true;
    }

private:
    Enlace & e;
    Guardado & g;
    std::function<void(int)> pon_hilos;
    int paso = 0, puestos = 0, guardados = 0;
    uint8_t orden = 0;
    uint64_t quedan = 0;
    bool primero = false;

    // Lista cerrada: nada de las órdenes que conectan un servidor con otro.
    bool vale() const {
        switch (orden) {
            case RPC_CMD_HELLO: case RPC_CMD_DEVICE_COUNT: case RPC_CMD_ALLOC_BUFFER: case RPC_CMD_GET_ALIGNMENT: case RPC_CMD_GET_MAX_SIZE:
            case RPC_CMD_BUFFER_GET_BASE: case RPC_CMD_FREE_BUFFER: case RPC_CMD_BUFFER_CLEAR: case RPC_CMD_SET_TENSOR: case RPC_CMD_SET_TENSOR_HASH:
            case RPC_CMD_GET_TENSOR: case RPC_CMD_COPY_TENSOR: case RPC_CMD_GRAPH_COMPUTE: case RPC_CMD_GET_DEVICE_MEMORY: case RPC_CMD_INIT_TENSOR:
            case RPC_CMD_GET_ALLOC_SIZE: case RPC_CMD_GRAPH_RECOMPUTE: case RPC_CMD_MEMSET_TENSOR: case RPC_CMD_SET_TENSOR_2D: case RPC_CMD_GET_TENSOR_2D:
            case RPC_CMD_SUPPORTS_OP_BATCH: case RPC_CMD_SUPPORTS_OP: return true;
            default: return false;
        }
    }
};

// El portero del enlace que se está sirviendo, para que lo tome su conexión.
thread_local Portero * portero_nuevo = nullptr;

}  // namespace

static void no_se_cierra(const char * motivo, ...) {
    if (strncmp(motivo, "Remote RPC", 10) == 0) { if (de_este_hilo) de_este_hilo->corta(); return; }
    throw std::runtime_error("REPARTO");
}

}  // namespace reparto

// ——— En lugar de transport.cpp ———

struct socket_t::impl {
    reparto::EnlacePtr e;
    reparto::Portero * portero;
};
socket_t::socket_t(std::unique_ptr<impl> p) : pimpl(std::move(p)) {}
socket_t::~socket_t() { pimpl->e->corta(); }

bool socket_t::send_data(const void * data, size_t size) {
    reparto::de_este_hilo = pimpl->e;
    if (size == 0) return true;
    if (!pimpl->e->roto && pimpl->e->sale.mete((const uint8_t *) data, size)) return true;
    pimpl->e->corta();
    return false;
}

bool socket_t::recv_data(void * data, size_t size) {
    reparto::de_este_hilo = pimpl->e;
    auto * a = (uint8_t *) data;
    for (size_t van = 0; van < size;) {
        const int k = pimpl->e->roto ? -1 : pimpl->e->entra.saca(a + van, size - van, -1);
        if (k < 0) { pimpl->e->corta(); return false; }
        van += (size_t) k;
    }
    if (pimpl->portero == nullptr || pimpl->portero->pasa(data, size)) return true;
    pimpl->e->corta();
    return false;
}

bool socket_t::flush() { return true; }
socket_ptr socket_t::accept() { return nullptr; }
void socket_t::get_caps(uint8_t * caps) { memset(caps, 0, RPC_CONN_CAPS_SIZE); }
void socket_t::update_caps(const uint8_t *) {}
const char * socket_t::transport_name() const { return reparto::NOMBRE; }

static reparto::EnlacePtr sin_usar(const char * donde, int n) {
    auto e = strcmp(donde, reparto::NOMBRE) == 0 ? reparto::busca(n) : nullptr;
    return e && !e->roto && !e->usado.exchange(true) ? e : nullptr;
}
// No hay direcciones ni puertos: solo un enlace que Kotlin ya abrió, y una vez.
socket_ptr socket_t::connect(const char * donde, int n) {
    if (reparto::portero_nuevo) return nullptr;
    auto e = sin_usar(donde, n);
    return e ? socket_ptr(new socket_t(std::unique_ptr<impl>(new impl{e, nullptr}))) : nullptr;
}
socket_ptr socket_t::create_server(const char * donde, int n) {
    auto e = reparto::portero_nuevo ? sin_usar(donde, n) : nullptr;
    return e ? socket_ptr(new socket_t(std::unique_ptr<impl>(new impl{e, reparto::portero_nuevo}))) : nullptr;
}
bool rpc_transport_init() { return true; }
void rpc_transport_shutdown() {}

namespace reparto {

int abre() {
    std::lock_guard<std::mutex> l(cerrojo);
    enlaces[siguiente] = std::make_shared<Enlace>();
    return siguiente++;
}
int saca(int n, uint8_t * a, int cabe, int ms) { auto e = busca(n); return e && cabe > 0 ? e->sale.saca(a, (size_t) cabe, ms) : -1; }
bool mete(int n, const uint8_t * de, int k) { auto e = busca(n); return e && k >= 0 && e->entra.mete(de, (size_t) k); }
void corta(int n) { if (auto e = busca(n)) e->corta(); }
void suelta(int n) { corta(n); std::lock_guard<std::mutex> l(cerrojo); enlaces.erase(n); }
Avance avance(int n) { auto e = busca(n); return e ? Avance{e->hechos, e->total} : Avance{0, 0}; }
void ritmo(int n, int hilos, int pausa) { if (auto e = busca(n)) { e->hilos = hilos; e->pausa = pausa; } }

// ——— El ayudante ———

namespace {

// La CPU de siempre con un tope de memoria: lo que no cabe en lo prestado no se reserva.
struct Prestado {
    ggml_backend_device aparato;
    ggml_backend_buffer_type tipo;
    ggml_backend_buffer_type_t cpu;
    int64_t tope, usado = 0;
    std::unordered_map<ggml_backend_buffer_t, std::pair<int64_t, void (*)(ggml_backend_buffer_t)>> dados;

    static Prestado & de(ggml_backend_buffer_type_t t) { return *(Prestado *) t->context; }
    Prestado(ggml_backend_dev_t dev, int64_t tope) : aparato(*dev), cpu(ggml_backend_dev_buffer_type(dev)), tope(tope) {
        tipo = *cpu;
        tipo.context = this;
        tipo.device = &aparato;
        tipo.iface.alloc_buffer = [](ggml_backend_buffer_type_t t, size_t n) -> ggml_backend_buffer_t {
            auto & p = de(t);
            if (n > (uint64_t) (p.tope - p.usado)) return nullptr;
            auto * b = ggml_backend_buft_alloc_buffer(p.cpu, n);
            if (!b) return nullptr;
            p.dados[b] = {(int64_t) n, b->iface.free_buffer};
            p.usado += (int64_t) n;
            b->buft = t;
            b->iface.free_buffer = [](ggml_backend_buffer_t b) {
                auto & p = de(b->buft);
                const auto x = p.dados.at(b);
                p.dados.erase(b);
                p.usado -= x.first;
                if (x.second) x.second(b);
            };
            return b;
        };
        tipo.iface.get_max_size = [](ggml_backend_buffer_type_t t) { return (size_t) de(t).tope; };
        aparato.iface.get_buffer_type = [](ggml_backend_dev_t d) { return &((Prestado *) d)->tipo; };   // [aparato] va la primera
        aparato.iface.get_memory = [](ggml_backend_dev_t d, size_t * libre, size_t * total) {
            const auto * p = (Prestado *) d;
            *total = (size_t) p->tope; *libre = (size_t) (p->tope - p->usado);
        };
    }
};

template <typename F> F funcion(ggml_backend_dev_t dev, const char * nombre) {
    return (F) ggml_backend_reg_get_proc_address(ggml_backend_dev_backend_reg(dev), nombre);
}

}  // namespace

void sirve(int n, ggml_backend_dev_t cpu, int hilos, int64_t tope, const std::string & carpeta, int64_t disco) {
    auto e = busca(n);
    if (!vivo(e)) return;
    Prestado p(cpu, tope);
    ggml_backend_ptr b(ggml_backend_dev_init(cpu, nullptr));
    if (b) {
        b->device = &p.aparato;
        const auto pon = funcion<ggml_backend_set_n_threads_t>(cpu, "ggml_backend_set_n_threads");
        // Al cortar se deja también el cálculo que esté en marcha.
        funcion<ggml_backend_set_abort_callback_t>(cpu, "ggml_backend_set_abort_callback")(b.get(), [](void * d) { return ((Enlace *) d)->roto.load(); }, e.get());
        int nada = 0;
        e->hilos.compare_exchange_strong(nada, hilos);
        Guardado g(carpeta, disco);
        Portero portero(*e, g, [&](int h) { pon(b.get(), h); });
        portero_nuevo = &portero;
        try {
            const auto c = socket_t::create_server(NOMBRE, n);
            if (c) rpc_serve_client({b.get()}, g.donde(), c);
        } catch (...) {}   // una petición que no se puede atender: se acaba el enlace
        portero_nuevo = nullptr;
    }
    de_este_hilo = nullptr;
    e->corta();
}

// ——— El principal: el RPC de ggml, sin fiarse de lo que contesta ———

namespace {

bool buena_alineacion(size_t a) { return a > 0 && a <= 4096 && (a & (a - 1)) == 0; }

ggml_backend_buffer_t reserva(ggml_backend_buffer_type_t t, size_t n) {
    auto * b = ggml_backend_rpc_buffer_type_alloc_buffer(t, n);
    if (!b) return nullptr;
    auto e = busca(((ggml_backend_rpc_buffer_type_context *) t->context)->endpoint);
    // La dirección se pide ya: si se rompe entre medias, ggml comprobaría después que no es cero y cerraría la app.
    const auto base = (uint64_t) ggml_backend_rpc_buffer_get_base(b);
    if (!vivo(e) || base == 0 || b->size < n || base > UINT64_MAX - b->size) {
        if (e) e->corta();
        ggml_backend_buffer_free(b);
        return nullptr;
    }
    b->iface.set_tensor = [](ggml_backend_buffer_t b, ggml_tensor * x, const void * d, size_t en, size_t n) {
        ggml_backend_rpc_buffer_set_tensor(b, x, d, en, n);
        if (b->usage != GGML_BACKEND_BUFFER_USAGE_WEIGHTS) return;
        if (auto e = busca(((ggml_backend_rpc_buffer_type_context *) b->buft->context)->endpoint)) e->hechos += (int64_t) n;
    };
    // Lo que no llegó no puede ser lo que hubiera en la memoria.
    b->iface.get_tensor = [](ggml_backend_buffer_t b, const ggml_tensor * x, void * d, size_t en, size_t n) {
        ggml_backend_rpc_buffer_get_tensor(b, x, d, en, n);
        if (!vivo(busca(((ggml_backend_rpc_buffer_type_context *) b->buft->context)->endpoint))) memset(d, 0, n);
    };
    return b;
}

size_t ocupa(ggml_backend_buffer_type_t t, const ggml_tensor * x) {
    const size_t minimo = ggml_nbytes(x), dice = ggml_backend_rpc_buffer_type_get_alloc_size(t, x);
    if (dice <= 4 * minimo + 256 * MB) return dice;
    if (auto e = busca(((ggml_backend_rpc_buffer_type_context *) t->context)->endpoint)) e->corta();
    return minimo;
}

// Roto, contesta que sí a todo: con un «no», ggml no sabría dónde calcular lo que ya está allí y cerraría la app.
bool sabe(ggml_backend_dev_t d, const ggml_tensor * op) {
    const bool si = ggml_backend_rpc_device_supports_op(d, op);
    return si || (!rpc_op_has_client_pointers(op) && !vivo(busca(((ggml_backend_rpc_device_context *) d->context)->endpoint)));
}

struct DeVerdad : Lado {
    EnlacePtr e;
    std::shared_ptr<rpc_dispatcher> voz;   // mientras esté, el enlace es este y no se intenta otro
    ggml_backend_dev_t dev = nullptr;
    ggml_backend_buffer_type_t tipo = nullptr;

    ~DeVerdad() override { if (voz) voz->synchronize(); }
    ggml_backend_dev_t aparato() const override { return dev; }
    bool roto() const override { return e->roto; }
    void limpia() override { if (!e->roto) ggml_backend_buffer_free(ggml_backend_buft_alloc_buffer(tipo, 64)); }
    void espera(int64_t bytes) override { e->total = bytes; }
};

}  // namespace

std::unique_ptr<Lado> une(int n) {
    auto l = std::make_unique<DeVerdad>();
    l->e = busca(n);
    if (!vivo(l->e)) return nullptr;
    const std::string nombre = std::string(NOMBRE) + ":" + std::to_string(n);
    l->voz = get_dispatcher(nombre);
    if (!l->voz) return nullptr;
    auto * r = ggml_backend_rpc_add_server(nombre.c_str());
    if (!vivo(l->e) || !r || ggml_backend_reg_dev_count(r) != 1) return nullptr;
    l->dev = ggml_backend_reg_dev_get(r, 0);
    l->tipo = ggml_backend_rpc_buffer_type(nombre.c_str(), 0);
    if (!vivo(l->e) || !l->tipo || !buena_alineacion(ggml_backend_buft_get_alignment(l->tipo)) || ggml_backend_buft_get_max_size(l->tipo) == 0) return nullptr;
    l->tipo->iface.alloc_buffer = reserva;
    l->tipo->iface.get_alloc_size = ocupa;
    l->dev->iface.supports_op = sabe;
    return l;
}

Plan plan(const std::string & ruta, int64_t prestado, int64_t aqui) {
    gguf_init_params p{/*.no_alloc =*/ true, /*.ctx =*/ nullptr};
    gguf_context_ptr g(gguf_init_from_file(ruta.c_str(), p));
    if (!g) return {0, 0};
    std::vector<int64_t> capas;
    int64_t total = 0;
    for (int64_t i = 0; i < gguf_get_n_tensors(g.get()); i++) {
        const auto pesa = (int64_t) gguf_get_tensor_size(g.get(), i);
        total += pesa;
        int capa = -1;
        if (sscanf(gguf_get_tensor_name(g.get(), i), "blk.%d.", &capa) != 1 || capa < 0 || capa > 1000) continue;
        if ((size_t) capa >= capas.size()) capas.resize((size_t) capa + 1);
        capas[(size_t) capa] += pesa;
    }
    // Además de los pesos, allí van la memoria de la conversación y las cuentas de esas capas.
    const int64_t cabe = prestado - 400 * (int64_t) MB;
    Plan r{0, 0};
    for (size_t i = capas.size(); i-- > 0 && r.bytes + capas[i] <= cabe;) {
        if ((size_t) r.capas >= (capas.size() + 1) / 2 && total - r.bytes <= aqui) break;
        r.capas++; r.bytes += capas[i];
    }
    return total - r.bytes <= aqui ? r : Plan{0, 0};
}

}  // namespace reparto
