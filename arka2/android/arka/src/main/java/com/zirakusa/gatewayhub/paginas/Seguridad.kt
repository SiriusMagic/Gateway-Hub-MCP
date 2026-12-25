package com.zirakusa.gatewayhub.paginas

import android.content.Context
import com.zirakusa.gatewayhub.assistant.local.PhoneMcp
import com.zirakusa.gatewayhub.assistant.security.AccessEntry
import com.zirakusa.gatewayhub.assistant.security.AccessStats
import com.zirakusa.gatewayhub.assistant.security.AppAudit
import com.zirakusa.gatewayhub.assistant.security.AppInspector
import com.zirakusa.gatewayhub.assistant.security.AppReport
import com.zirakusa.gatewayhub.assistant.security.CrashLog
import com.zirakusa.gatewayhub.assistant.security.PortFinding
import com.zirakusa.gatewayhub.assistant.security.PortScanner
import com.zirakusa.gatewayhub.assistant.security.Ports
import com.zirakusa.gatewayhub.assistant.security.Risk
import com.zirakusa.gatewayhub.data.PackageScanner
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * «Seguridad»: los puertos abiertos en este teléfono, por dónde se puede llegar a cada app de la familia, quién llamó a su
 * canal y los cierres de Arka. Solo lee, y nada de esto sale del teléfono. Bloquea: fuera del hilo principal.
 */
internal class Seguridad(private val context: Context, private val ahora: () -> Long = System::currentTimeMillis) {
    private val telefono = PhoneMcp(context)

    /** [completo]: los 65 535; si no, los conocidos. Lo interrumpe quien interrumpa el hilo. */
    fun puertos(completo: Boolean): JSONArray =
        runBlocking { PortScanner().scan(if (completo) Ports.FULL else Ports.QUICK) }.map(::puerto).json()

    /** Cada parte por separado: una app que conteste mal deja vacía la suya. */
    fun resumen(): JSONObject {
        val apps = runCatching { AppInspector(context).facts(PackageScanner(context).installed(), emptyMap()) }.getOrDefault(emptyList())
        val accesos = runCatching { runBlocking { telefono.accessLogs() } }.getOrDefault(emptyList())
        return JSONObject().put("apps", AppAudit.reports(apps, null).map(::app).json()).put("accesos", accesos(accesos, ahora()))
            .put("cierres", CrashLog.read(context).map { JSONObject().put("cuando", it.at).put("error", it.error).put("informe", it.report()) }.json())
    }

    fun borrarCierres() = CrashLog.clear(context)

    companion object {
        fun puerto(p: PortFinding): JSONObject = JSONObject().put("puerto", p.port).put("nombre", p.known?.name.orEmpty()).put("riesgo", p.risk.name)
            .put("protocolo", p.protocol.orEmpty()).put("anunciado", p.heard != null)

        fun app(r: AppReport): JSONObject = JSONObject().put("paquete", r.facts.packageName).put("nombre", r.facts.label).put("riesgo", r.risk.name)
            .put("entradas", r.channels.map { (c, donde) -> JSONObject().put("tipo", c.name).put("donde", donde) }.json())
            .put("permisos", JSONArray(r.facts.sensitive.map { it.label }))
            .put("avisos", r.issues.filter { it.risk != Risk.OK }.map { JSONObject().put("codigo", it.code).put("detalle", it.detail) }.json())

        fun accesos(todos: List<AccessEntry>, ahora: Long): JSONObject = AccessStats.of(todos, ahora).let { s ->
            JSONObject().put("total", s.total).put("rechazados", s.refused).put("rechazadosHoy", s.refusedToday).put("alarma", s.alarm)
                .put("sospechosos", s.suspects.take(5).map { (de, n) -> JSONObject().put("de", de).put("veces", n) }.json())
                .put("ultimos", todos.take(50).map {
                    JSONObject().put("app", it.app).put("cuando", it.at).put("de", if (it.byArka) "Arka" else if (it.from == "local") "?" else it.from)
                        .put("que", it.what).put("motivo", it.reason).put("rechazado", it.refused)
                }.json())
        }

        private fun List<JSONObject>.json() = JSONArray().also { a -> forEach(a::put) }
    }
}
