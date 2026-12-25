package com.zirakusa.gatewayhub.migracion

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Con las mismas carpetas y nombres que `ModelStore` de 1.1.2. Los tamaños reales, en ficheros con huecos: no ocupan. */
@RunWith(RobolectricTestRunner::class)
class ModelosAntiguosTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val raiz = File(app.filesDir, "lucia-models")
    private val turbo = "voz turbo".toByteArray()
    private val voz = listOf(ModelosAntiguos.Voz("large-turbo", "ggml-large-v3-turbo-q5_0.bin", turbo.size.toLong(), suma(turbo)))
    private val gguf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).putInt(0x46554747).putInt(3).putLong(5).putLong(9).array()

    @Before @After fun limpio() {
        listOf("lucia-models", "models", "asr").forEach { File(app.filesDir, it).deleteRecursively() }
        listOf("migracion_112", "assistant").forEach { app.getSharedPreferences(it, 0).edit().clear().commit() }
    }

    private fun suma(b: ByteArray) = File.createTempFile("suma", null).run { writeBytes(b); ModelosAntiguos.sha256(this).also { delete() } }
    private fun pon(id: String, b: ByteArray, bytes: Long = b.size.toLong()) = File(raiz, id).apply {
        parentFile!!.mkdirs(); writeBytes(b); RandomAccessFile(this, "rw").use { it.setLength(bytes) }
    }
    private fun modelos(mueve: (File, File) -> Unit = ModelosAntiguos::renombra) = ModelosAntiguos(app, voz, mueve)
    private fun JSONObject.ids(k: String) = getJSONArray(k).let { a -> (0 until a.length()).associate { i -> a.getJSONObject(i).run { getString("id") to optString("porque", optString("tipo")) } } }
    private fun enlaza(vararg m: Triple<String, String, Long>) = app.getSharedPreferences("assistant", 0).edit().putString("linked_models",
        JSONArray(m.map { JSONObject().put("uri", it.first).put("name", it.second).put("size", it.third).put("template", "QWEN3") }).toString()).commit()

    @Test fun mueve_los_que_entiende_y_ensena_los_demas() {
        val q = "Qwen3.5-0.8B-Q4_K_M.gguf"; pon(q, gguf, 532_517_120)
        val hf = "hugging-face/${suma(gguf)}.gguf"; val hfF = pon(hf, gguf)
        enlaza(Triple("file://${hfF.path}", "Mi modelo/raro.gguf", 64), Triple("content://carpeta/1", "Otro.gguf", 90_000_000))
        pon("voice/ggml-large-v3-turbo-q5_0.bin", turbo); pon("voice/ggml-large-v3-turbo-q8_0.bin", byteArrayOf(1))
        pon("voice/imported/123_ggml-large-v3-turbo-q5_0.bin", turbo); pon("voice/imported/abc_Mi voz.bin", byteArrayOf(1, 2))
        pon("voice/cohere/cohere-transcribe-2.0-nano-Q4_K_M.gguf", gguf); pon("model-9.part", byteArrayOf(1))
        val m = modelos()
        val e = m.estado()
        assertEquals(mapOf(q to "chat", hf to "chat", "voice/ggml-large-v3-turbo-q5_0.bin" to "large-turbo"), e.ids("pendientes"))
        assertEquals(mapOf("model-9.part" to "A_MEDIAS", "voice/cohere/cohere-transcribe-2.0-nano-Q4_K_M.gguf" to "NO_SIRVE", "voice/ggml-large-v3-turbo-q8_0.bin" to "NO_SIRVE",
            "voice/imported/123_ggml-large-v3-turbo-q5_0.bin" to "REPETIDO", "voice/imported/abc_Mi voz.bin" to "NO_SIRVE"), e.ids("sobran"))
        assertEquals("Otro.gguf", e.getJSONArray("enlazados").getJSONObject(0).getString("nombre")); assertEquals(1, e.getJSONArray("enlazados").length())

        for (id in e.ids("pendientes").keys) { m.mover(id, 4); assertFalse(File(raiz, id).exists()); assertTrue(m.registrado(id)) }
        assertEquals(532_517_120, File(app.filesDir, "models/local/$q").length())
        assertTrue(File(app.filesDir, "models/local/Mi modelo_raro.gguf").exists())
        val v = File(app.filesDir, "asr/large-turbo/ggml-large-v3-turbo-q5_0.bin")
        assertEquals("voz turbo", v.readText()); assertEquals("{\"version\":4}", File(v.parentFile, "model-version.json").readText())
        val fin = modelos().estado()
        assertEquals(0, fin.getJSONArray("pendientes").length()); assertEquals(5, fin.getJSONArray("sobran").length()); assertEquals(3, fin.getJSONArray("traidos").length())
    }

    @Test fun uno_danado_se_queda_y_se_dice() {
        val corto = pon("Qwen3.5-2B-Q4_K_M.gguf", gguf); val otro = pon("Qwen3.5-0.8B-Q4_K_M.gguf", ByteArray(64), 532_517_120)
        val hf = pon("hugging-face/${"a".repeat(64)}.gguf", gguf); val vacio = pon("raro.gguf", ByteArray(0))
        val m = modelos()
        assertEquals("DANADO", m.estado().ids("sobran")["Qwen3.5-2B-Q4_K_M.gguf"])
        for (id in m.estado().ids("pendientes").keys) assertEquals("DANADO", assertThrows(ModelosAntiguos.Fallo::class.java) { m.mover(id, 1) }.message)
        assertEquals(setOf("DANADO"), modelos().estado().ids("sobran").values.toSet()); assertEquals(4, m.estado().getJSONArray("sobran").length())
        listOf(corto, otro, hf, vacio).forEach { assertTrue(it.exists()) }
        // No se vuelve a comprobar cada vez; si la persona lo pide, sí.
        assertTrue(m.reintentar("raro.gguf")); assertEquals(setOf("raro.gguf"), m.estado().ids("pendientes").keys)
    }

    @Test fun un_corte_en_cada_paso_no_pierde_nada() {
        val id = "Qwen3.5-0.8B-Q4_K_M.gguf"
        val origen = pon(id, gguf, 532_517_120); val a = File(app.filesDir, "models/local/$id")
        // Apuntado, y Arka se cierra antes de mover.
        app.getSharedPreferences("migracion_112", 0).edit().putString("m:$id", JSONObject().put("a", a.path).put("nombre", id).put("tipo", "chat").toString()).commit()
        assertEquals(setOf(id), modelos().estado().ids("pendientes").keys)
        // Falla al mover: el original sigue y no queda nada apuntado.
        assertThrows(ModelosAntiguos.Fallo::class.java) { modelos { _, _ -> throw IOException("disco") }.mover(id, 1) }
        assertTrue(origen.exists()); assertFalse(a.exists()); assertNull(app.getSharedPreferences("migracion_112", 0).getString("m:$id", null))
        // Movido, y Arka se cierra antes de apuntarlo en la lista: se ofrece otra vez, sin moverlo.
        modelos().mover(id, 1)
        val m = modelos { _, _ -> error("ya estaba") }
        assertEquals(mapOf(id to "chat"), m.estado().ids("pendientes")); assertEquals(a.path, m.mover(id, 1).getString("ruta"))
        assertTrue(m.registrado(id)); assertFalse(m.registrado(id)); assertEquals(0, m.estado().getJSONArray("pendientes").length())
        assertThrows(ModelosAntiguos.Fallo::class.java) { m.mover(id, 1) }
    }

    @Test fun la_voz_no_deja_marca_si_no_llega() {
        val id = "voice/ggml-large-v3-turbo-q5_0.bin"; val origen = pon(id, turbo)
        assertThrows(ModelosAntiguos.Fallo::class.java) { modelos { _, _ -> throw IOException() }.mover(id, 1) }
        assertTrue(origen.exists()); assertFalse(File(app.filesDir, "asr/large-turbo/model-version.json").exists())
        // Un resto de otra descarga a medias se sustituye.
        File(app.filesDir, "asr/large-turbo/ggml-large-v3-turbo-q5_0.bin").writeText("mitad")
        modelos().mover(id, 1); assertEquals("voz turbo", File(app.filesDir, "asr/large-turbo/ggml-large-v3-turbo-q5_0.bin").readText())
    }

    @Test fun sin_sitio_para_la_carpeta_nada_se_mueve() {
        val origen = pon("otro.gguf", gguf); File(app.filesDir, "models").writeText("estorbo")
        assertEquals("SIN_SITIO", assertThrows(ModelosAntiguos.Fallo::class.java) { modelos().mover("otro.gguf", 1) }.message)
        assertTrue(origen.exists()); assertEquals(setOf("otro.gguf"), modelos().estado().ids("pendientes").keys)
    }

    @Test fun el_que_no_abre_vuelve_y_no_pisa_a_otro() {
        pon("otro.gguf", gguf); File(app.filesDir, "models/local").mkdirs(); val mio = File(app.filesDir, "models/local/otro.gguf").apply { writeText("mío") }
        val m = modelos(); assertTrue(m.mover("otro.gguf", 1).getString("ruta").endsWith("/otro_1.gguf")); assertEquals("mío", mio.readText())
        assertTrue(m.devolver("otro.gguf")); assertTrue(File(raiz, "otro.gguf").exists()); assertEquals(mapOf("otro.gguf" to "NO_SE_LEE"), m.estado().ids("sobran"))
    }

    @Test fun solo_borra_lo_que_sobra() {
        pon("otro.gguf", gguf); val x = pon("voice/cohere/x.gguf", gguf); val fuera = File(app.filesDir, "chats.json").apply { writeText("{}") }
        val m = modelos()
        for (id in listOf("otro.gguf", "../chats.json", "voice/cohere", "", "no")) assertFalse(id, m.borrar(id))
        assertTrue(fuera.exists()); assertTrue(File(raiz, "otro.gguf").exists())
        assertTrue(m.borrar("voice/cohere/x.gguf")); assertFalse(x.exists()); assertFalse(File(raiz, "voice").exists()); assertTrue(raiz.exists())
        fuera.delete()
    }

    /** Cohere son dos ficheros en la misma carpeta: van juntos o no van. */
    @Test fun los_dos_de_cohere() {
        val dos = listOf("dec.gguf" to "uno", "mmproj.gguf" to "el otro")
        val voces = dos.map { (n, t) -> ModelosAntiguos.Voz("cohere", n, t.length.toLong(), suma(t.toByteArray())) }
        fun m(mueve: (File, File) -> Unit = ModelosAntiguos::renombra) = ModelosAntiguos(app, voces, mueve)
        val (dec, mmproj) = dos.map { "voice/cohere/${it.first}" }
        pon(dec, "uno".toByteArray())
        assertEquals(mapOf(dec to "A_MEDIAS"), m().estado().ids("sobran"))
        pon(mmproj, "el otro".toByteArray())
        assertEquals(mapOf(dec to "cohere", mmproj to "cohere"), m().estado().ids("pendientes"))

        val a = File(app.filesDir, "asr/cohere"); val marca = File(a, "model-version.json")
        m().mover(dec, 1); assertTrue(marca.exists())
        assertThrows(ModelosAntiguos.Fallo::class.java) { m { _, _ -> throw IOException() }.mover(mmproj, 1) }
        // Sin la marca, una descarga borraría el que ya está.
        assertTrue(marca.exists()); assertEquals("uno", File(a, "dec.gguf").readText())
        assertEquals(mapOf(dec to "cohere", mmproj to "cohere"), m().estado().ids("pendientes"))
        m().mover(mmproj, 1); assertEquals("el otro", File(a, "mmproj.gguf").readText())
        assertTrue(m().registrado(dec)); assertTrue(m().registrado(mmproj))
        assertEquals(0, m().estado().getJSONArray("pendientes").length())
        pon(dec, "uno".toByteArray()); assertEquals(mapOf(dec to "REPETIDO"), m().estado().ids("sobran"))
    }
}
