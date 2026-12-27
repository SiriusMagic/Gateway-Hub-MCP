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
        override fun papel(p: Papel) { hecho += "papel $p" }
        override fun ponAyudante(codigo: String) { hecho += "pon $codigo" }
        override fun quitaAyudante() { hecho += "olvida" }
        override fun reparte(si: Boolean) { hecho += "reparte $si" }
        override fun borraPesos() { hecho += "pesos" }
    }
    private val codigo = CodigoDeEmparejar("192.168.1.41", 41234, ByteArray(32) { (it * 5).toByte() }, ByteArray(16) { (it * 9).toByte() }).escrito()
    private val modelo = Modelo("qwen35-08b", "Qwen3.5 0.8B", File("/nada"))
    private val encendido = Estado(Fase.ENCENDIDO, salud = Salud(36.5f, 82, true), modelos = listOf(modelo), elegido = modelo.id, contexto = 8192, respuestas = 3, medidas = Medidas(41.0, 7.4),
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

    // ——— repartir un modelo ———

    private val ayudante = Estado(papel = Papel.AYUDANTE, salud = encendido.salud, guardado = 1_300_000_000, telefonos = listOf(Emparejado("a", "Mi teléfono nuevo", ByteArray(32), 1_766_000_000_000)))

    @Test fun ayudar() {
        pon(ayudante.copy(fase = Fase.ENCENDIDO, sitio = "192.168.1.41:41234", contesta = true, ayudaA = "Mi teléfono nuevo", presta = 3_000_000_000, medidas = Medidas(41.0, 7.4)), foto = "ayudante")
        // Un ayudante no necesita modelo, y con él encendido no se borra lo guardado.
        compose.onNodeWithText("Modelos").assertDoesNotExist()
        compose.onNodeWithText("Ayudando").assertExists()
        compose.onNodeWithText("Borrar lo guardado").assertIsNotEnabled()
    }

    @Test fun ayudanteApagado() {
        pon(ayudante, foto = "ayudante-apagado")
        compose.onNodeWithText("Encender").performClick()
        compose.onNodeWithText("Contestar a Arka").performClick()
        compose.onNodeWithText("Borrar lo guardado").performScrollTo().performClick()
        assertEquals(listOf("enciende", "papel SERVIDOR"), hecho)
        compose.onNodeWithText("Borrar").performClick()
        assertEquals("pesos", hecho.last())
    }

    @Test fun repartido() {
        pon(encendido.copy(reparte = true, ayudante = "El viejo", repartido = true, retraso = 9, gradosDeAlli = 38.5f), foto = "repartido")
        compose.onNodeWithText("9 ms").assertExists(); compose.onNodeWithText("Olvidar el otro teléfono").assertDoesNotExist()
    }

    @Test fun mandandoLosPesos() {
        pon(encendido.copy(fase = Fase.ENCENDIENDO, reparte = true, ayudante = "El viejo", envio = Bajada("", 1_200_000_000, 2_500_000_000)), foto = "enviando")
        compose.onNodeWithText("Enviando parte del modelo: 1.2 GB de 2.5 GB".replace('.', ',')).assertExists()
    }

    @Test fun seFueElAyudante() {
        pon(encendido.copy(fase = Fase.APAGADO, reparte = true, ayudante = "El viejo", aviso = Aviso.AYUDANTE), foto = "sin-ayudante")
        compose.onNodeWithText("Wi-Fi de casa").assertDoesNotExist()
        compose.onNodeWithText("Usar Qwen3.5 0.8B solo en este teléfono").performClick()
        compose.onNodeWithText("Olvidar el otro teléfono").performScrollTo().performClick()
        assertEquals(listOf("reparte false", "elegir qwen35-08b", "olvida"), hecho)
    }

    @Test fun faltaTocarAlli() {
        pon(encendido.copy(fase = Fase.APAGADO, buscando = Buscando.PREGUNTA), foto = "toca-alli")
        compose.onNodeWithText("Toca «Dejar entrar» en el otro teléfono.").assertExists()
        compose.onNodeWithText("Encender").assertIsNotEnabled()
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
