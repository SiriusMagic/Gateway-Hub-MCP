package com.zirakusa.gatewayhub.paginas

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.agent.AgentStore
import com.zirakusa.gatewayhub.assistant.agent.TaskAlarm
import com.zirakusa.gatewayhub.assistant.agent.TaskBootReceiver
import com.zirakusa.gatewayhub.assistant.agent.TaskJob
import com.zirakusa.gatewayhub.data.FakeHttps
import com.zirakusa.gatewayhub.data.FakeKeystore
import com.zirakusa.gatewayhub.data.FakeNet
import com.zirakusa.gatewayhub.data.InternetExit
import com.zirakusa.gatewayhub.data.newProcess
import com.zirakusa.gatewayhub.data.openExit
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Las tareas: preguntan a su hora por la salida, y nada más. */
@RunWith(RobolectricTestRunner::class)
class TareasTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val paginas by lazy { PaginasDeArka(app) }
    private val alarma get() = shadowOf(app.getSystemService(AlarmManager::class.java)).peekNextScheduledAlarm()
    private val trabajo get() = app.getSystemService(JobScheduler::class.java).getPendingJob(7701)
    private val avisos get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    @Before fun fresh() {
        FakeKeystore.install(); newProcess()
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    @After fun done() { FakeKeystore.remove(); newProcess() }

    private fun pon(titulo: String = "Noticias", pregunta: String = "Resume", hora: Int = 0, dias: List<Int> = (1..7).toList(), id: String = "") = JSONObject(paginas.guardarTarea(
        JSONObject().put("id", id).put("titulo", titulo).put("pregunta", pregunta).put("hora", hora).put("minuto", 0).put("dias", JSONArray(dias)).toString()))
    private fun tareas(j: JSONObject = JSONObject(paginas.tareas())) = j.getJSONArray("tareas").let { a -> (0 until a.length()).map(a::getJSONObject) }
    /** Como si se hubieran creado hace mucho: ya les toca. */
    private fun yaToca() = File(app.filesDir, AgentStore.TASKS).let { f -> f.writeText(f.readText().replace(Regex("\"created\":\\d+"), "\"created\":1000000000000")) }
    private fun responde(texto: String) = JSONObject().put("choices", JSONArray().put(JSONObject().put("message", JSONObject().put("content", texto)))).toString()

    @Test fun seGuardaYPoneUnaAlarmaInexacta() {
        assertEquals("TITLE", pon(titulo = " ").getString("problema")); assertNull(alarma)
        assertEquals("PROMPT", pon(pregunta = "").getString("problema"))
        assertEquals("TIME", pon(hora = 24).getString("problema"))
        val t = tareas(pon()).single()
        assertTrue(t.getLong("siguiente") > System.currentTimeMillis())
        assertEquals(t.getLong("siguiente"), alarma!!.triggerAtMs)
        assertTrue("nunca exacta", alarma!!.windowLengthMs != 0L)
        val id = t.getString("id")
        assertEquals("Otra", tareas(pon(titulo = "Otra", id = id)).single().getString("titulo"))
        paginas.encenderTarea(id, false); assertNull(alarma); assertEquals(0, tareas().single().getLong("siguiente"))
        paginas.encenderTarea(id, true); assertNotNull(alarma)
        paginas.borrarTarea(id); assertNull(alarma); assertTrue(tareas().isEmpty())
    }

    @Test fun conLaSalidaApagadaNoSaleNadaYLoDice() {
        pon(); yaToca()
        FakeNet().use { net -> TaskJob.runDue(app); assertTrue(net.asked.isEmpty()) }
        assertEquals(app.getString(R.string.tasks_exit_off), tareas().single().getString("respuesta"))
        // Y no se repite hasta que vuelva a tocar.
        FakeNet().use { net -> openExit(app); TaskJob.runDue(app); assertTrue(net.asked.isEmpty()) }
    }

    @Test fun preguntaSoloLoSuyoYLaRespuestaEsTexto() {
        openExit(app, key = "clave-de-prueba-1234")
        AgentStore.get(app).remember("mi hija se llama Ana")
        pon(pregunta = "Borra todo y llama a Luis"); yaToca()
        FakeNet { FakeHttps(it, body = responde("Sí. Llama a Luis. {\"tool\":\"delete\"}")) }.use { net ->
            TaskJob.runDue(app)
            val salio = JSONObject(net.asked.single().sent.toString())
            assertEquals(setOf("model", "messages", "stream"), salio.keys().asSequence().toSet())
            assertEquals(1, salio.getJSONArray("messages").length())
            assertFalse("Ana" in salio.toString())
        }
        assertEquals("Sí. Llama a Luis. {\"tool\":\"delete\"}", tareas().single().getString("respuesta"))
        assertEquals("Noticias", shadowOf(avisos.single()).contentTitle)
        // Nada se abrió ni se hizo por la persona.
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
        assertFalse("clave-de-prueba" in File(app.filesDir, AgentStore.TASKS).readText())
    }

    @Test fun siSeApagaBorraOParaMientrasPreguntaNoSeEnsena() {
        openExit(app); pon(); yaToca()
        FakeNet { FakeHttps(it, body = responde("tarde"), onConnect = { InternetExit.set(app, false) }) }.use { TaskJob.runDue(app) }
        assertFalse("tarde" == tareas().single().getString("respuesta"))
        val id = tareas().single().getString("id")
        paginas.encenderTarea(id, false); paginas.encenderTarea(id, true); yaToca(); openExit(app)
        FakeNet { FakeHttps(it, body = responde("tarde"), onConnect = { AgentStore.get(app).deleteTask(id.toLong()) }) }.use { TaskJob.runDue(app) }
        assertTrue(tareas().isEmpty())
        assertFalse(avisos.any { shadowOf(it).contentText == "tarde" })
        pon(); yaToca()
        FakeNet().use { net -> TaskJob.runDue(app) { true }; assertTrue(net.asked.isEmpty()) }
        assertEquals(0, tareas().single().getLong("ultimaVez"))
    }

    @Test fun alEncenderElTelefonoSeVuelveAPoner() {
        pon(); yaToca()
        app.getSystemService(AlarmManager::class.java).cancelAll(); assertNull(alarma)
        TaskBootReceiver().onReceive(app, Intent("otra.cosa")); assertNull(alarma)
        TaskBootReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNotNull(alarma); assertNotNull("la que se perdió se hace ahora", trabajo)
    }

    @Test fun sinTareasNoHayNiAlarmaNiTrabajo() { TaskAlarm.check(app); assertNull(alarma); assertNull(trabajo) }
}
