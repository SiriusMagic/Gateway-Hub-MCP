// Un modelo repartido entre dos teléfonos: el RPC de ggml, sin puertos. Lo que un lado escribe sale por un tubo en memoria y
// Kotlin lo lleva al otro teléfono por la conexión cifrada de siempre (red/Puente.kt). Ver servidor/ARQUITECTURA.md, «Reparto».
#pragma once

#include <cstdint>
#include <memory>
#include <string>

#include "ggml-backend.h"

namespace reparto {

// ——— El enlace: dos tubos con un tope. Un número que ya no existe es un enlace cortado. ———
int abre();
// Espera hasta [ms] a que haya algo que mandar. 0: nada todavía. -1: cortado y ya no queda nada.
int saca(int enlace, uint8_t * a, int cabe, int ms);
// Espera si el tubo está lleno. Falso: cortado.
bool mete(int enlace, const uint8_t * de, int n);
void corta(int enlace);
void suelta(int enlace);

struct Avance { int64_t hechos, total; };
Avance avance(int enlace);
void ritmo(int enlace, int hilos, int pausa_ms);

// ——— El ayudante: atiende al principal hasta que se corta. ———
// [tope]: la memoria que presta, de verdad. [carpeta] vacía: no guarda pesos; si no, guarda como mucho [disco] bytes.
void sirve(int enlace, ggml_backend_dev_t cpu, int hilos, int64_t tope, const std::string & carpeta, int64_t disco);

// ——— El principal. ———
struct Lado {
    virtual ~Lado() = default;
    virtual ggml_backend_dev_t aparato() const = 0;
    // Desde que se rompe, nada de lo que devuelve el otro lado vale: ni un modelo cargado ni una palabra.
    virtual bool roto() const = 0;
    // El ayudante guarda cada cálculo que ve; se le pide que los olvide.
    virtual void limpia() = 0;
    virtual void espera(int64_t bytes) = 0;
};
// nullptr si el otro lado no contesta como se espera.
std::unique_ptr<Lado> une(int enlace);

// Cuántas de las últimas capas del archivo van al ayudante: la mitad, o más si aquí solo caben [aqui] bytes, sin pasar de lo
// que quepa en [prestado]. 0 si ni así cabe entre los dos.
struct Plan { int capas; int64_t bytes; };
Plan plan(const std::string & ruta, int64_t prestado, int64_t aqui);

}  // namespace reparto
