package com.zirakusa.arkaservidor

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.zirakusa.arkaservidor.modelo.Modelo
import com.zirakusa.arkaservidor.modelo.Ofrecido
import com.zirakusa.arkaservidor.red.Emparejado
import com.zirakusa.arkaservidor.ui.Manos
import com.zirakusa.arkaservidor.ui.Principal
import com.zirakusa.arkaservidor.ui.Tema
import com.zirakusa.arkaservidor.ui.cuadros
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.RedDirecta
import java.io.File
import java.util.concurrent.CompletableFuture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "es-w400dp-h880dp-xhdpi", application = android.app.Application::class)
class PantallaTest {
    @get:Rule val compose = createComposeRule()
    private val hecho = ArrayList<String>()
    private val manos = object : Manos {
        override val nombre = "El viejo del cajón"
        override fun llamar(nombre: String) { hecho += "llamar" }
        override fun modo(m: Modo) { hecho += "modo $m" }
        override fun enciende() { hecho += "enciende" }
        override fun apaga() { hecho += "apaga" }
        override fun ensena() { hecho += "ensena" }
        override fun esconde() { hecho += "esconde" }
        override fun caduco() { hecho += "caduco" }
        override fun copiaCodigo(codigo: String) { hecho += "copia" }
        override fun quitar(id: String) { hecho += "quitar $id" }
        override fun baja(o: Ofrecido) { hecho += "baja ${o.id}" }
        override fun dejaDeBajar() { hecho += "deja" }
        override fun archivo() { hecho += "archivo" }
        override fun elegir(id: String) { hecho += "elegir $id" }
        override fun borrar(id: String) { hecho += "borrar $id" }
        override fun cabe(bytes: Long) = bytes < 2_000_000_000
        override fun aMedias(o: Ofrecido) = if (o.id == "qwen35-2b") 5L else 0L
        override fun licencias() { hecho += "licencias" }
    }
    private val codigo = CodigoDeEmparejar("192.168.1.41", 41234, ByteArray(32) { (it * 5).toByte() }, ByteArray(16) { (it * 9).toByte() }).escrito()
    private val modelo = Modelo("qwen35-08b", "Qwen3.5 0.8B", File("/nada"))
    private val encendido = Estado(Fase.ENCENDIDO, salud = Salud(36.5f, 82, true), modelos = listOf(modelo), elegido = modelo.id, contexto = 8192, respuestas = 3, velocidad = 7.4,
        telefonos = listOf(Emparejado("a", "Infinix de casa", ByteArray(32), 1_766_000_000_000)))

    private fun pon(e: Estado, oscuro: Boolean = false, foto: String) { compose.setContent { Tema(oscuro) { Principal(e, manos) } }; compose.waitForIdle(); compose.onRoot().captureRoboImage("build/capturas/$foto.png") }

    @Test fun vacia() {
        pon(Estado(), foto = "vacia")
        compose.onNodeWithText("Encender").assertIsNotEnabled()
        compose.onNodeWithText("Seguir").performScrollTo().performClick()
        assertEquals(listOf("baja qwen35-2b"), hecho)
    }

    @Test fun encendida() {
        pon(encendido, foto = "encendida")
        compose.onNodeWithText("Emparejar un teléfono").performClick()
        compose.onNodeWithText("Quitar").performScrollTo().performClick()
        // Quitar pregunta antes.
        assertEquals(listOf("ensena"), hecho)
        compose.onNodeWithText("¿Quitar «Infinix de casa»?").assertExists()
        compose.onNodeWithText("Cancelar").performClick()
        compose.onNodeWithText("Apagar").performScrollTo().performClick()
        assertEquals(listOf("ensena", "apaga"), hecho)
    }

    @Test fun elegirElModo() {
        pon(encendido.copy(fase = Fase.APAGADO, modo = Modo.DIRECTO, aviso = Aviso.WIFI_APAGADA), foto = "directo")
        compose.onNodeWithText("Wi-Fi de casa").performClick()
        assertEquals(listOf("modo CASA"), hecho)
    }

    /** El QR más largo que puede salir sigue leyéndose. */
    @Test fun elQrDirectoSeLee() {
        compose.mainClock.autoAdvance = false
        val largo = CodigoDeEmparejar("192.168.249.141", 51234, ByteArray(32) { -1 }, ByteArray(16) { -1 }, RedDirecta.de("DIRECT-xy-" + "ñ".repeat(11), "~".repeat(63))).escrito()
        assertTrue(largo.length <= CodigoDeEmparejar.MAX)
        pon(encendido.copy(modo = Modo.DIRECTO, codigo = largo), foto = "qr-directo")
        assertEquals(largo, leido(largo))
    }

    @Test fun oscuraYCaliente() = pon(encendido.copy(ritmo = Ritmo.SUAVE, contesta = true), true, "caliente")
    @Test fun apagadaSola() = pon(encendido.copy(fase = Fase.APAGADO, aviso = Aviso.BATERIA), foto = "bateria")

    @Test @Config(qualifiers = "en-w400dp-h880dp-xhdpi") fun ingles() = pon(Estado(modelos = listOf(modelo), elegido = modelo.id, bajada = Bajada("Qwen3.5 2B", 400_000_000, 1_280_835_840)), foto = "ingles")

    @Test fun elQrSeLee() {
        compose.mainClock.autoAdvance = false
        pon(encendido.copy(codigo = codigo), foto = "qr")
        assertEquals(codigo, leido(codigo))
    }

    private fun leido(codigo: String): String {
        val m = cuadros(codigo)
        val lado = (m.width + 8) * 4
        val puntos = IntArray(lado * lado) { i -> val x = i % lado / 4 - 4; val y = i / lado / 4 - 4; if (x in 0 until m.width && y in 0 until m.height && m[x, y]) 0xff000000.toInt() else -1 }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(lado, lado, puntos)))).text
    }

    /** Lo ajeno va entre comillas y no hay nada debajo que tocar. */
    @Test fun pregunta() {
        val si = CompletableFuture<Boolean>()
        pon(encendido.copy(pregunta = Pregunta("Infinix X6873", si)), foto = "pregunta")
        compose.onNodeWithText("Apagar").assertDoesNotExist()
        assertFalse(si.isDone)
        compose.onNodeWithText("No").performClick()
        assertFalse(si.get())
        assertTrue(hecho.isEmpty())
    }
}
