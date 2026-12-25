package com.zirakusa.gatewayhub.chat

import android.content.Context
import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.assistant.HumanRules
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.LearnedRules
import com.zirakusa.gatewayhub.assistant.ToolChoices
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lo que la persona le corrige a Arka: «esta frase es esta orden» ([ensenar]) y «esto no era una orden» ([noEsOrden]). Solo
 * lo hace ella, con un toque; ningún modelo escribe aquí. Las frases aprendidas están en el fichero de 1.1.2
 * (`learned_intents.lucia`), así que las de antes siguen valiendo. No sale del teléfono. Un solo objeto por proceso.
 */
internal class Frases(context: Context, private val reloj: () -> Long = System::currentTimeMillis) {
    private val carpeta = context.applicationContext.filesDir
    @Volatile var reglas: LearnedRules = LearnedRules.read(lee(LearnedRules.FILE, LearnedRules.MAX_BYTES)).rules; private set
    @Volatile var charla: List<String> = leeCharla(); private set

    /**
     * La orden que la persona le enseñó para [dicho], o null. Las enseñadas a mano mandan; las que en 1.1.2 propuso un
     * modelo y ella guardó, solo si Arka no [entiende] ya la frase por sí misma.
     */
    fun orden(dicho: String, entiende: (String) -> Boolean): String? = reglas.verified.match(dicho)?.takeIf(entiende)
        ?: if (entiende(dicho)) null else reglas.phrases.match(dicho)?.takeIf(entiende)

    fun esCharla(dicho: String): Boolean = clave(dicho).let { k -> charla.any { clave(it) == k } }

    /** Null si se guardó; si no, por qué. */
    @Synchronized fun ensenar(dicho: String, intento: String): String? = when (val r = reglas.addHuman(intento, listOf(dicho, HumanRules.tidy(dicho)), reloj())) {
        is LearnedRules.Outcome.Refused -> r.failure.name
        is LearnedRules.Outcome.Added -> { olvidarCharla(dicho); guarda(r.rules) }
    }

    /** Desde ahora [dicho] va al modelo, aunque las reglas lo entiendan. */
    @Synchronized fun noEsOrden(dicho: String): String? {
        val texto = dicho.trim()
        if (clave(texto).isBlank() || texto.length > OrdenesDelChat.MAX_LETRAS) return "VARIANTS"
        val sin = reglas.rules.filter { r -> r.variants.any { HumanRules.key(it) == HumanRules.key(texto) } }.fold(reglas) { r, x -> r.minus(x.intentId, texto) }
        if (sin != reglas) guarda(sin)?.let { return it }
        return guarda((listOf(texto) + charla.filter { clave(it) != clave(texto) }).take(MAX))
    }

    @Synchronized fun olvidar(intento: String, texto: String): String? = guarda(reglas.minus(intento, texto))
    @Synchronized fun olvidarCharla(texto: String): String? {
        val quedan = charla.filter { clave(it) != clave(texto) }
        return if (quedan.size == charla.size) null else guarda(quedan)
    }

    fun json(): JSONObject = JSONObject().put("ensenadas", JSONArray().also { a ->
        for (r in reglas.rules.asReversed()) for (v in r.variants) a.put(JSONObject().put("texto", v).put("intento", r.intentId)
            .apply { val c = ToolChoices.all.firstOrNull { it.intent == r.intentId }; put("orden", if (Idioma.ingles && c != null) c.label else r.canonicalPhrase).put("app", c?.app.orEmpty()) })
    }).put("charla", JSONArray(charla))

    private fun guarda(nuevas: LearnedRules): String? { if (!escribe(LearnedRules.FILE, nuevas.toJson())) return NO_SE_GUARDO; reglas = nuevas; return null }
    private fun guarda(nuevas: List<String>): String? {
        if (!escribe(CHARLA, JSONObject().put("version", 1).put("frases", JSONArray(nuevas)).toString())) return NO_SE_GUARDO
        charla = nuevas; return null
    }

    private fun leeCharla(): List<String> = runCatching {
        val a = JSONObject(lee(CHARLA, 200 * 1024) ?: return emptyList()).getJSONArray("frases")
        (0 until minOf(a.length(), MAX)).mapNotNull { (a.opt(it) as? String)?.take(OrdenesDelChat.MAX_LETRAS)?.takeIf { t -> clave(t).isNotBlank() } }
    }.getOrDefault(emptyList())

    private fun lee(nombre: String, max: Int) = runCatching { File(carpeta, nombre).takeIf { it.length() <= max }?.readText() }.getOrNull()
    /** Entero o nada: una escritura cortada no estropea lo que había. */
    private fun escribe(nombre: String, texto: String) = runCatching { File(carpeta, "$nombre.part").apply { writeText(texto) }.renameTo(File(carpeta, nombre)) }.getOrDefault(false)
    private fun clave(t: String) = IntentDataset.key(t)

    companion object {
        const val CHARLA = "arka-no-son-ordenes.json"
        const val MAX = 300
        const val NO_SE_GUARDO = "STORAGE"
        @Volatile private var una: Frases? = null
        fun de(context: Context): Frases = una ?: synchronized(this) { una ?: Frases(context).also { una = it } }
        /** Pruebas: como en un proceso nuevo. */
        internal fun olvidaElProceso() { una = null }
    }
}
