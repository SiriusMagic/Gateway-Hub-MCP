package com.zirakusa.telefonoservidor

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress

/*
 * Lo que hablan Arka y Arka Servidor. Este archivo y CodigoDeEmparejar.kt son iguales, letra por letra, en las dos apps
 * (lo comprueba una prueba). Va dentro de TLS y no es HTTP: una página web no puede hablarlo.
 */

/** Una trama: su tipo y, dentro, JSON en UTF-8. En [Tramas.DATOS] son bytes. */
class Trama(val tipo: Int, val datos: ByteArray)

object Tramas {
    const val VERSION = 1

    // De Arka al servidor.
    const val EMPAREJAR = 1
    const val ENTRAR = 2
    const val GENERAR = 4
    const val PARAR = 5

    // Entre dos Arka Servidor, un modelo repartido. Arka no las usa.
    const val REPARTIR = 6
    const val DATOS = 7
    const val PULSO = 8
    const val LISTO = 22
    const val ECO = 23

    // Del servidor a Arka.
    const val ESPERA = 16
    const val EMPAREJADO = 17
    const val ESTADO = 18
    const val TROZO = 19
    const val FIN = 20
    const val ERROR = 21

    /** Lo que cabe antes de saber quién es, en una petición y en una respuesta. */
    const val MAX_PRIMERA = 1024
    const val MAX_PETICION = 1024 * 1024
    const val MAX_RESPUESTA = 4 * 1024 * 1024
    const val MAX_DATOS = 64 * 1024

    /** El servidor da señales de vida al menos cada tanto; si Arka no oye nada en [SILENCIO_MS], se cayó. */
    const val LATIDO_MS = 4_000L
    const val SILENCIO_MS = 30_000

    /** Todo lo que puede salir mal, por su nombre. Nunca viaja un texto libre. */
    enum class Motivo { VERSION, CODIGO, NO_DEJADO, NO_EMPAREJADO, OCUPADO, PETICION, CONTEXTO, CALOR, APAGADO, MOTOR }

    class Mala(motivo: String) : IOException(motivo)

    /** Devuelve null si el otro lado cerró entre dos tramas. La memoria crece con lo que llega, no con lo que se anuncia. */
    fun lee(entrada: DataInputStream, maximo: Int): Trama? {
        val tipo = entrada.read()
        if (tipo < 0) return null
        val largo = entrada.readInt()
        if (largo < 0 || largo > maximo) throw Mala("LARGA")
        val datos = ByteArrayOutputStream(minOf(largo, 8192))
        val trozo = ByteArray(minOf(largo, 8192))
        while (datos.size() < largo) {
            val n = entrada.read(trozo, 0, minOf(trozo.size, largo - datos.size()))
            if (n < 0) throw EOFException()
            datos.write(trozo, 0, n)
        }
        return Trama(tipo, datos.toByteArray())
    }

    fun escribe(salida: OutputStream, tipo: Int, datos: ByteArray) {
        val todo = ByteArray(5 + datos.size)
        todo[0] = tipo.toByte()
        for (i in 0..3) todo[1 + i] = (datos.size ushr (24 - 8 * i)).toByte()
        datos.copyInto(todo, 5)
        salida.write(todo)
        salida.flush()
    }

    /** JSON con más escalones que [maximo] tira la pila de quien lo lee: se mira antes, sin leerlo. */
    fun honda(json: ByteArray, maximo: Int): Boolean {
        var hondo = 0
        var dentro = false
        var i = 0
        while (i < json.size) {
            when (json[i].toInt().toChar()) {
                '\\' -> if (dentro) i++
                '"' -> dentro = !dentro
                '{', '[' -> if (!dentro && ++hondo > maximo) return true
                '}', ']' -> if (!dentro) hondo--
            }
            i++
        }
        return false
    }

    /** Una dirección de casa (RFC 1918). Ninguna de internet, ni el propio teléfono, ni la red del operador (100.64/10). */
    fun deCasa(a: InetAddress): Boolean {
        val b = a.address.map { it.toInt() and 0xff }
        return b.size == 4 && (b[0] == 10 || b[0] == 172 && b[1] in 16..31 || b[0] == 192 && b[1] == 168)
    }

    /** El nombre de un teléfono es texto ajeno: sin controles, sin marcas que cambien el orden de las letras, y corto. */
    fun nombre(ajeno: String, siNada: String): String {
        val limpio = StringBuilder()
        var i = 0
        while (i < ajeno.length && limpio.length < 32) {
            val c = ajeno.codePointAt(i)
            i += Character.charCount(c)
            when (Character.getType(c).toByte()) {
                Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED,
                Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> limpio.append(' ')
                Character.NON_SPACING_MARK, Character.ENCLOSING_MARK -> Unit
                else -> limpio.appendCodePoint(c)
            }
        }
        return limpio.toString().replace(Regex("\\s+"), " ").trim().ifEmpty { siNada }
    }
}
