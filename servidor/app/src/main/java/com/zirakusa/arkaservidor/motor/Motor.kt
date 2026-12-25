package com.zirakusa.arkaservidor.motor

import java.util.concurrent.atomic.AtomicBoolean

/** El motivo es un nombre: MODELO, MEMORIA, PLANTILLA, CONTEXTO, PETICION, PARADO o MOTOR. */
class FalloDelMotor(motivo: String) : Exception(motivo)

/** Lo que va saliendo. Lanzar algo desde aquí deja la generación. */
interface Oyente {
    /** JSON: `c` texto, `r` razonamiento, `h` trozos de llamadas a herramientas. */
    fun trozo(nuevo: ByteArray)
    fun leido(van: Int, total: Int)
}

internal object Nativo {
    external fun preparar(variantes: Array<String>): String?
    external fun cargar(ruta: ByteArray, contexto: Int, hilos: Int): Long
    external fun contexto(motor: Long): Int
    external fun generar(motor: Long, peticion: ByteArray, oyente: Oyente): ByteArray
    external fun parar(motor: Long)
    external fun ritmo(motor: Long, hilos: Int, pausa: Int)
    external fun olvidar(motor: Long)
    external fun soltar(motor: Long)
}

/** Un modelo abierto. Las generaciones van de una en una; [soltar] espera a que acabe la que haya. */
class Motor private constructor(private var asa: Long, private val hilos: Int) {
    private val cerrojo = Any()
    private val soltado = AtomicBoolean()
    val contexto = Nativo.contexto(asa)

    fun generar(peticion: ByteArray, oyente: Oyente): ByteArray = synchronized(cerrojo) {
        if (soltado.get()) throw FalloDelMotor("PARADO")
        Nativo.generar(asa, peticion, oyente)
    }

    /** Deja la generación que esté en marcha. Quien la pidió comprueba también su propia señal: aquí no se sabe de quién es. */
    fun parar() { if (!soltado.get()) Nativo.parar(asa) }

    fun ritmo(suave: Boolean) { if (!soltado.get()) if (suave) Nativo.ritmo(asa, maxOf(1, hilos / 2), PAUSA_MS) else Nativo.ritmo(asa, hilos, 0) }

    /** Borra de la memoria la última conversación. */
    fun olvidar() = synchronized(cerrojo) { if (!soltado.get()) Nativo.olvidar(asa) }

    fun soltar() {
        parar()
        if (!soltado.compareAndSet(false, true)) return
        synchronized(cerrojo) { Nativo.soltar(asa); asa = 0 }
    }

    companion object {
        private const val PAUSA_MS = 60
        // De la mejor a la peor; ggml rechaza la que el teléfono no entiende.
        private val VARIANTES = arrayOf("libggml-cpu-android_armv8.6_1.so", "libggml-cpu-android_armv8.2_2.so", "libggml-cpu-android_armv8.0_1.so")

        /** La variante con la que trabaja, para enseñarla y para las medidas. */
        @Volatile var variante: String? = null
            private set

        @Synchronized
        fun preparar(cargar: () -> Unit = { System.loadLibrary("arka_motor") }, variantes: Array<String> = VARIANTES) {
            if (variante != null) return
            cargar()
            variante = Nativo.preparar(variantes) ?: throw FalloDelMotor("MOTOR")
        }

        fun abrir(ruta: String, contexto: Int, hilos: Int): Motor {
            preparar()
            return Motor(Nativo.cargar(ruta.toByteArray(), contexto, hilos), hilos)
        }
    }
}
