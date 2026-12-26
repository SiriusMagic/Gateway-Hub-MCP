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
