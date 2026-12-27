package com.zirakusa.arkaservidor.modelo

import android.app.ActivityManager
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.edit
import com.zirakusa.arkaservidor.R
import com.zirakusa.telefonoservidor.Tramas
import java.io.File
import java.io.IOException

/** Un modelo que se puede descargar: la revisión y el SHA-256 van fijos, así que lo que llega es lo que se probó. */
class Ofrecido(val id: String, val nombre: String, val repo: String, val revision: String, val archivo: String, val bytes: Long, val sha256: String,
    val licencia: String = "Apache 2.0", /** Lo que hay que saber antes de descargarlo. */ val nota: Int? = null) {
    val url get() = "https://huggingface.co/$repo/resolve/$revision/$archivo"
}

/** Un modelo que está en el teléfono. */
class Modelo(val id: String, val nombre: String, val archivo: File)

/** Los modelos, en la carpeta privada de la app y fuera de las copias de seguridad. */
class Modelos(private val app: Context) {
    private val ajustes = app.getSharedPreferences("modelos", Context.MODE_PRIVATE)
    private val carpeta = File(app.noBackupFilesDir, "modelos").apply { mkdirs() }

    fun archivo(o: Ofrecido) = File(carpeta, "${o.id}.gguf")
    fun parte(o: Ofrecido) = File(carpeta, "${o.id}.parte")
    private val propio = File(carpeta, "$PROPIO.gguf")

    fun lista(): List<Modelo> = OFRECIDOS.filter { archivo(it).isFile }.map { Modelo(it.id, it.nombre, archivo(it)) } +
        if (propio.isFile) listOf(Modelo(PROPIO, ajustes.getString("nombre", null) ?: "GGUF", propio)) else emptyList()

    var elegido: String
        get() = ajustes.getString("elegido", null)?.takeIf { e -> lista().any { it.id == e } } ?: lista().firstOrNull()?.id.orEmpty()
        set(v) = ajustes.edit { putString("elegido", v) }

    fun borrar(id: String) { File(carpeta, "$id.gguf").delete(); File(carpeta, "$id.parte").delete(); if (id == PROPIO) ajustes.edit { remove("nombre") } }

    /** Copia el archivo elegido: así no depende de que siga donde estaba. Solo se mira que empiece como un GGUF. */
    fun copiar(uri: Uri, cr: ContentResolver, va: (Long, Long) -> Unit, sigue: () -> Boolean) {
        var nombre = "modelo.gguf"; var total = -1L
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) { nombre = it.getString(0) ?: nombre; if (!it.isNull(1)) total = it.getLong(1) }
        }
        if (total > carpeta.usableSpace - RESERVA) throw IOException("SITIO")
        val parte = File(carpeta, "$PROPIO.parte")
        try {
            (cr.openInputStream(uri) ?: throw IOException("LEER")).use { de ->
                parte.outputStream().use { a ->
                    val b = ByteArray(1 shl 20); var van = 0L
                    while (true) {
                        val n = de.read(b); if (n < 0) break
                        if (!sigue()) throw IOException("DEJADA")
                        if (van == 0L && (n < 4 || String(b, 0, 4, Charsets.ISO_8859_1) != "GGUF")) throw IOException("NO_ES")
                        a.write(b, 0, n); van += n; va(van, total)
                        if (carpeta.usableSpace < RESERVA) throw IOException("SITIO")
                    }
                    if (van == 0L) throw IOException("NO_ES")
                }
            }
            propio.delete()
            if (!parte.renameTo(propio)) throw IOException("SITIO")
        } finally { parte.delete() }
        ajustes.edit { putString("nombre", Tramas.nombre(nombre.removeSuffix(".gguf"), "GGUF")) }
        elegido = PROPIO
    }

    companion object {
        const val PROPIO = "propio"
        /** Un teléfono sin sitio deja de funcionar bien: esto no se toca. */
        const val RESERVA = 500L * 1024 * 1024

        val OFRECIDOS = listOf(
            Ofrecido("qwen35-08b", "Qwen3.5 0.8B", "unsloth/Qwen3.5-0.8B-GGUF", "6ab461498e2023f6e3c1baea90a8f0fe38ab64d0", "Qwen3.5-0.8B-Q4_K_M.gguf", 532_517_120, "bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517"),
            Ofrecido("qwen35-2b", "Qwen3.5 2B", "unsloth/Qwen3.5-2B-GGUF", "f6d5376be1edb4d416d56da11e5397a961aca8ae", "Qwen3.5-2B-Q4_K_M.gguf", 1_280_835_840, "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223"),
            Ofrecido("qwen35-4b", "Qwen3.5 4B", "unsloth/Qwen3.5-4B-GGUF", "e87f176479d0855a907a41277aca2f8ee7a09523", "Qwen3.5-4B-Q4_K_M.gguf", 2_740_937_888, "00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4"),
            // De expertos: grande, pero en cada palabra solo trabaja una parte.
            Ofrecido("lfm25-8b", "LFM2.5 8B", "LiquidAI/LFM2.5-8B-A1B-GGUF", "49c14831707011e64d70b2ebd8462ba08d608434", "LFM2.5-8B-A1B-Q4_K_M.gguf", 5_155_564_768, "4923ec14f06b968b74d663e5949867d2d9c3bf13a20b8be1a9f9af39989b2bb0", "LFM Open License 1.0", R.string.licencia_lfm),
        )

        fun memoria(c: Context): Long = ActivityManager.MemoryInfo().also { c.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem

        /** Lo que Android deja a una app grande, más o menos, sin el modelo. */
        private fun sobra(memoria: Long, modelo: Long) = memoria * 55 / 100 - modelo
        private const val CUENTAS = 250L * 1024 * 1024
        fun cabe(memoria: Long, modelo: Long) = sobra(memoria, modelo) > CUENTAS
        /** Los pesos que caben como mucho en este teléfono. */
        fun caben(memoria: Long) = sobra(memoria, CUENTAS)
        /** Lo que presta un ayudante, entre pesos y cuentas. */
        fun presta(memoria: Long) = memoria / 2
        fun contexto(memoria: Long, modelo: Long) = if (sobra(memoria, modelo) > 900L * 1024 * 1024) 8192 else 4096

        /** Solo los núcleos rápidos: con los lentos, el modelo va al paso del más lento. */
        fun hilos(maximos: List<Int>): Int {
            if (maximos.isEmpty()) return 4
            val lentos = maximos.min()
            val rapidos = maximos.count { it > lentos }
            return (if (rapidos == 0) maximos.size / 2 else rapidos).coerceIn(2, 4)
        }

        fun hilos() = hilos((0 until Runtime.getRuntime().availableProcessors()).mapNotNull { runCatching { File("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq").readText().trim().toInt() }.getOrNull() })
    }
}
