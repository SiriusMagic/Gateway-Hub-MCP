package com.zirakusa.arkaservidor.motor

import com.zirakusa.arkaservidor.red.Tubo
import java.util.concurrent.atomic.AtomicBoolean

/** El motivo es un nombre: MODELO, MEMORIA, PLANTILLA, CONTEXTO, PETICION, PARADO, MOTOR o AYUDANTE (el otro teléfono de un modelo repartido se cortó). */
class FalloDelMotor(motivo: String) : Exception(motivo)

/** Lo que va saliendo. Lanzar algo desde aquí deja la generación. */
interface Oyente {
    /** JSON: `c` texto, `r` razonamiento, `h` trozos de llamadas a herramientas. */
    fun trozo(nuevo: ByteArray)
    fun leido(van: Int, total: Int)
}

internal object Nativo {
    external fun preparar(variantes: Array<String>): String?
    external fun cargar(ruta: ByteArray, contexto: Int, hilos: Int, enlace: Int, prestado: Long, aqui: Long): Long
    external fun contexto(motor: Long): Int
    external fun generar(motor: Long, peticion: ByteArray, oyente: Oyente): ByteArray
    external fun parar(motor: Long)
    external fun ritmo(motor: Long, hilos: Int, pausa: Int)
    external fun olvidar(motor: Long)
    external fun soltar(motor: Long)

    // El reparto: reparto.h.
    external fun enlaceAbre(): Int
    external fun enlaceSaca(enlace: Int, a: ByteArray, ms: Int): Int
    external fun enlaceMete(enlace: Int, de: ByteArray, cuanto: Int): Boolean
    external fun enlaceCorta(enlace: Int)
    external fun enlaceSuelta(enlace: Int)
    external fun enlaceRitmo(enlace: Int, hilos: Int, pausa: Int)
    external fun enlaceAvance(enlace: Int): LongArray
    external fun servir(enlace: Int, hilos: Int, tope: Long, carpeta: ByteArray, disco: Long)
}

/** El del motor de verdad. Después de [suelta], todo contesta como si estuviera cortado. */
class TuboDelMotor : Tubo {
    init { Motor.preparar() }
    internal val enlace = Nativo.enlaceAbre()
    override fun saca(a: ByteArray, ms: Int) = Nativo.enlaceSaca(enlace, a, ms)
    override fun mete(de: ByteArray, cuanto: Int) = Nativo.enlaceMete(enlace, de, cuanto)
    override fun corta() = Nativo.enlaceCorta(enlace)
    override fun suelta() = Nativo.enlaceSuelta(enlace)
    override fun avance() = Nativo.enlaceAvance(enlace).let { it[0] to it[1] }
    override fun ritmo(suave: Boolean, hilos: Int) = if (suave) Nativo.enlaceRitmo(enlace, maxOf(1, hilos / 2), Motor.PAUSA_MS) else Nativo.enlaceRitmo(enlace, hilos, 0)
}

/** Un modelo abierto, o en las pruebas uno de mentira. */
interface Maquina {
    val contexto: Int
    fun generar(quien: String, peticion: ByteArray, oyente: Oyente): ByteArray
    fun parar()
    fun ritmo(suave: Boolean)
    fun soltar()
}

/** El de llama.cpp. Las generaciones van de una en una; [soltar] espera a que acabe la que haya. */
class Motor private constructor(private var asa: Long, private val hilos: Int) : Maquina {
    private val cerrojo = Any()
    private val soltado = AtomicBoolean()
    /** Para lo que se toca sin esperar a que acabe la generación: nadie usa [asa] mientras se suelta. */
    private val viva = Any()
    private var ultimo: String? = null
    override val contexto = Nativo.contexto(asa)

    /**
     * Lo leído se aprovecha solo para el mismo [quien]: cuánto se aprovechó se le dice al que pregunta, y otro teléfono
     * podría ir probando frases para saber qué se habló antes.
     */
    override fun generar(quien: String, peticion: ByteArray, oyente: Oyente): ByteArray = synchronized(cerrojo) {
        if (soltado.get()) throw FalloDelMotor("PARADO")
        if (quien != ultimo) { Nativo.olvidar(asa); ultimo = quien }
        Nativo.generar(asa, peticion, oyente)
    }

    /** Deja la generación que esté en marcha. Quien la pidió comprueba también su propia señal: aquí no se sabe de quién es. */
    override fun parar() = synchronized(viva) { if (asa != 0L) Nativo.parar(asa) }

    override fun ritmo(suave: Boolean) = synchronized(viva) { if (asa != 0L) if (suave) Nativo.ritmo(asa, maxOf(1, hilos / 2), PAUSA_MS) else Nativo.ritmo(asa, hilos, 0) }

    override fun soltar() {
        parar()
        if (!soltado.compareAndSet(false, true)) return
        synchronized(cerrojo) { synchronized(viva) { Nativo.soltar(asa); asa = 0 } }
    }

    companion object {
        internal const val PAUSA_MS = 60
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
            return Motor(Nativo.cargar(ruta.toByteArray(), contexto, hilos, 0, 0, 0), hilos)
        }

        /** Las últimas capas, en el ayudante del otro lado de [tubo], que presta [prestado] bytes; aquí caben [aqui] de pesos. */
        fun abrirRepartido(ruta: String, contexto: Int, hilos: Int, tubo: TuboDelMotor, prestado: Long, aqui: Long): Motor =
            Motor(Nativo.cargar(ruta.toByteArray(), contexto, hilos, tubo.enlace, prestado, aqui), hilos)

        /** Trabaja para el principal del otro lado de [tubo] hasta que se corta. [carpeta]: donde guarda los pesos, hasta [disco] bytes. */
        fun ayudar(tubo: TuboDelMotor, hilos: Int, tope: Long, carpeta: String, disco: Long) =
            Nativo.servir(tubo.enlace, hilos, tope, carpeta.toByteArray(), disco)
    }
}
