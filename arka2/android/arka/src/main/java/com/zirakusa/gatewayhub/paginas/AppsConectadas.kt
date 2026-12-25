package com.zirakusa.gatewayhub.paginas

import android.content.Context
import android.content.Intent
import com.zirakusa.gatewayhub.assistant.Catalog
import com.zirakusa.gatewayhub.assistant.Examples
import com.zirakusa.gatewayhub.assistant.Skills
import com.zirakusa.gatewayhub.assistant.local.ChannelState
import com.zirakusa.gatewayhub.assistant.local.PhoneMcp
import com.zirakusa.gatewayhub.assistant.local.PhoneMcpApp
import com.zirakusa.gatewayhub.assistant.local.SwitchedAll
import com.zirakusa.gatewayhub.data.LocalApp
import com.zirakusa.gatewayhub.data.PackageScanner
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * «Apps conectadas»: las apps de la familia en este teléfono, cómo está la conexión de cada una con Arka y qué se les
 * puede pedir. Encender una conexión solo lo hace la persona, aquí o dentro de la app. Bloquea: fuera del hilo principal.
 */
internal class AppsConectadas(private val context: Context) {
    private val telefono = PhoneMcp(context)

    fun lista(): JSONArray = runBlocking { telefono.inventory() }.map(::app).json()

    /** Cómo quedó la conexión: con el canal estricto sigue apagada, porque solo se enciende dentro de la app. */
    fun conectar(paquete: String, si: Boolean): JSONObject? = instalada(paquete)?.let { canal(runBlocking { telefono.setIpc(it, si) }) }
    fun conectarTodas(si: Boolean): JSONObject = todas(runBlocking { telefono.setIpcAll(si) })

    /** Abre la app o, con [conexion], su página de «Conexión IPC». Solo las que Arka tiene en la lista. */
    fun abrir(paquete: String, conexion: Boolean): Boolean {
        instalada(paquete) ?: return false
        if (conexion) return ChannelState.open(context, paquete)
        return runCatching {
            context.startActivity(Intent(PackageScanner.ACTION).addCategory(Intent.CATEGORY_DEFAULT).setPackage(paquete).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }

    private fun instalada(paquete: String): LocalApp? = PackageScanner(context).installed().firstOrNull { it.packageName == paquete && it.sameDeveloper }

    companion object {
        fun app(a: PhoneMcpApp): JSONObject {
            val familia = Catalog.byPackage(a.app.packageName)
            // Lo que se le puede decir en el chat: las frases están probadas contra las reglas de Arka.
            val frases = Skills.every.filter { it.app == familia?.id }.mapNotNull { Examples.tools[it.tool] }.distinct()
            return JSONObject().put("paquete", a.app.packageName).put("nombre", a.app.label).put("version", a.app.version)
                .put("estado", a.status.name).put("canal", canal(a.channel)).put("problema", a.problem.orEmpty())
                .put("herramientas", a.tools.map { t ->
                    JSONObject().put("nombre", t.title.ifBlank { t.name }).put("detalle", t.description.lineSequence().firstOrNull().orEmpty().take(120))
                }.json())
                .put("ejemplos", JSONArray(frases))
        }

        fun canal(c: ChannelState): JSONObject = JSONObject().put("encendido", c.on ?: JSONObject.NULL).put("soloPersona", c.personOnly)
            .put("dias", c.days ?: 0).put("queda", c.left ?: 0).put("hasta", c.until ?: 0).put("porque", c.why?.name.orEmpty())
            .put("donde", c.where).put("mensaje", c.message)

        fun todas(s: SwitchedAll): JSONObject {
            fun List<LocalApp>.nombres() = map { JSONObject().put("paquete", it.packageName).put("nombre", it.label) }.json()
            return JSONObject().put("encendidas", s.on).put("hechas", s.done.nombres()).put("persona", s.person.nombres()).put("calladas", s.silent.nombres())
        }

        private fun List<JSONObject>.json() = JSONArray().also { a -> forEach(a::put) }
    }
}
