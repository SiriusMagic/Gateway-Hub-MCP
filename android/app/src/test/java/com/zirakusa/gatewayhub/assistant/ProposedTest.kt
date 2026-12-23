package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.assistant.local.ChannelState
import com.zirakusa.gatewayhub.assistant.local.IpcClient
import com.zirakusa.gatewayhub.assistant.local.PhoneMcpApp
import com.zirakusa.gatewayhub.assistant.local.PhoneMcpStatus
import com.zirakusa.gatewayhub.assistant.local.SwitchedAll
import com.zirakusa.gatewayhub.data.LocalApp
import com.zirakusa.gatewayhub.family.FamilyApp as InstalledFamilyApp
import com.zirakusa.gatewayhub.ui.HubTheme
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What an app only proposed, or refused, is never told as done; and «MCP» says how each app's channel is. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class ProposedTest {
    @get:Rule val compose = createComposeRule()
    private val done = Regex("\\b(?:listo|enviad[oa]\\.|^hecho|archivad[oa]|borrado|silenciad[oa])", RegexOption.IGNORE_CASE)
    private fun json(s: String) = JSONObject(s)

    /** The answers as SMS, Teléfono, Calendario, Walkie-Talkie and Reloj write them. */
    @Test fun whatWaitsIsToldAsWaiting() {
        for ((tool, r, where) in listOf(
            Triple("sms_send_request", json("""{"proposed":true,"to":"099","sms_parts":1}"""), "SMS"),
            Triple("sms_thread_mark", json("""{"thread_id":3,"archived":false,"needs_confirmation":["archived","muted"]}"""), "SMS"),
            Triple("phone_call_request", json("""{"asked":true,"needs_confirmation":true}"""), "Teléfono"),
            Triple("calendar_event_delete", json("""{"pending":true,"id":3}"""), "Calendario"),
            Triple("calendar_event_update", json("""{"events":[],"pending_deletes":1}"""), "Calendario"),
            Triple("files_delete", json("""{"asked":true,"done":false,"needs_confirmation":true,"items":2}"""), "Filem"),
            Triple("walkie_call", json("""{"ok":true,"status":"waiting_for_person"}"""), "walkie"),
            Triple("clock_alarm_delete", json("""{"status":"pending_confirmation"}"""), "app"))) {
            assertTrue(tool, ToolStatus.isWaiting(r))
            val said = Speech.say(tool, r, LocalDate.of(2026, 12, 23))
            assertTrue(said, "falta que" in said.lowercase() && where in said); assertFalse(said, done.containsMatchIn(said))
            val model = ToolStatus.forModel(where, tool, r)
            assertEquals(false, model.get("done")); assertTrue("alta que" in model.getString("tell_the_person"))
        }
        assertEquals("El mensaje no se ha enviado: falta que lo aceptes en SMS.", Speech.say("sms_send_request", json("""{"proposed":true}"""), LocalDate.now()))
        assertTrue("(archivar y silenciar)" in Speech.say("sms_thread_mark", json("""{"needs_confirmation":["archived","muted"]}"""), LocalDate.now()))
        assertTrue("emergencias" in Speech.say("sms_send_request", json("""{"proposed":true,"emergency":true}"""), LocalDate.now()))
        for (r in listOf("{}", """{"needs_confirmation":[]}""", """{"needs_confirmation":false}""", """{"proposed":false}""", """{"pending":4}""", """{"pending_deletes":0}""", """{"needs_confirmation":null}"""))
            json(r).let { assertFalse(r, ToolStatus.isWaiting(it)); assertTrue(it === ToolStatus.forModel("SMS", "x", it)) }
    }

    /** Calendario only asks on the phone: Lucía used to say «borrado» right away. */
    @Test fun luciaDoesNotSayDeletedWhileCalendarioAsks() {
        val hands = object : FakeHands() {
            override fun tool(app: FamilyApp, name: String, args: JSONObject) = if (name == "calendar_event_delete") json("""{"pending":true,"id":7}""")
                else json("""{"events":[{"id":7,"title":"Dentista"}]}""")
        }
        val brain = Brain(hands)
        assertEquals(Say.CONFIRM, brain.handle("borra el evento Dentista").reply.say)
        assertEquals("Falta que lo confirmes en Calendario.", brain.handle("sí").reply.args.single())
    }

    @Test fun everyRefusalHasItsWordsAndNoneSaysDone() {
        for (code in listOf("TOO_MANY", "NOTIFICATIONS_OFF", "IPC_OFF", "NO_SESSION", "BUSY", "STALE", "REPLAY", "BAD_MAC", "NEEDS_PERSON", IpcClient.UPDATE_APP, IpcClient.UNSIGNED_ANSWER)) {
            val text = ChannelErrors.text("SMS", code); assertNotNull(code, text)
            assertNotNull(code, ToolStatus.errorText(Catalog.byId("sms"), code)); assertNotNull(code, ToolStatus.errorText(Catalog.byId("nivel"), code))
            ChannelErrors.forModel("SMS", code).let { assertEquals(code, it.getString("error")); assertTrue(it.get("done") != true); assertTrue(it.getString("message").startsWith("SMS: ")) }
        }
        assertEquals("unknown", ChannelErrors.forModel("SMS", IpcClient.UNSIGNED_ANSWER).get("done"))
        assertNull(ChannelErrors.text("SMS", "OTRA"))
        assertEquals(ChannelState.MAX_MESSAGE, ChannelErrors.forModel("SMS", "OTRA", "y".repeat(9_000)).getString("message").length)
        val hands = object : FakeHands() { override fun tool(app: FamilyApp, name: String, args: JSONObject): JSONObject? = throw Hands.ToolError("IPC_OFF", "x") }
        Brain(hands).handle("tengo mensajes sin leer").let { assertFalse(it.ok); assertTrue(it.reply.args.toString(), "Enciéndela en SMS" in it.reply.args[1]) }
    }

    private fun app(pkg: String, label: String) = LocalApp(pkg, label, "1.0", null, true, "$pkg.hublink")

    @Test fun theCardsSayHowEachChannelIs() {
        val context = RuntimeEnvironment.getApplication()
        InstalledFamilyApp(context, "com.zirakusa.sms", "SMS") { _, _ -> null }
        val off = PhoneMcpApp(app("com.zirakusa.sms", "SMS"), PhoneMcpStatus.IPC_OFF, channel = ChannelState(false, personOnly = true, why = ChannelState.Why.EXPIRED, where = "SMS › Ajustes"))
        val on = PhoneMcpApp(app("com.zirakusa.telefono", "Teléfono"), PhoneMcpStatus.LISTED, channel = ChannelState(true, true, 7, 3 * 86_400_000L, System.currentTimeMillis() + 3 * 86_400_000L))
        val old = PhoneMcpApp(app("com.zirakusa.notas", "Notas"), PhoneMcpStatus.LISTED, channel = ChannelState(true))
        compose.setContent { HubTheme { Column {
            PhoneMcpCard(off, null) {}; PhoneMcpCard(on, null) {}; PhoneMcpCard(old, null) {}
        } } }
        compose.onNodeWithText("Apagada: se acabó el tiempo que le diste.").assertExists()
        compose.onNodeWithText("Se enciende en SMS › Ajustes.").assertExists()
        compose.onNodeWithText("Encendida hasta el", substring = true).assertExists()
        compose.onNodeWithText("Quedan 3 días. Permiso de 7 días.").assertExists()
        compose.onNodeWithText("Encendida, sin fecha de fin", substring = true).assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/mcp-channel-cards.png")
        compose.onNodeWithText("Encender en SMS").performClick()
        assertTrue(shadowOf(context).nextStartedActivity.getBooleanExtra(ChannelState.OPEN, false))
    }

    @Test fun allAppsAtOnceListsThoseOnlyThePersonCanSwitchOn() {
        val asked = mutableListOf<Boolean>()
        compose.setContent { HubTheme { PhoneMcpControls(1, 4, { asked += it }, true, {},
            SwitchedAll(true, listOf(app("a.a", "Notas")), listOf(app("com.zirakusa.sms", "SMS"), app("com.zirakusa.telefono", "Teléfono")), listOf(app("b.b", "Clima")))) } }
        compose.onNodeWithText("Encendidas: 1 de 4.").assertExists(); compose.onNodeWithText("1 app encendida.").assertExists()
        compose.onNodeWithText("Faltan 2: solo tú puedes encenderlas, dentro de cada app, una a una.").assertExists()
        compose.onNodeWithText("Encender en SMS").assertExists(); compose.onNodeWithText("Encender en Teléfono").assertExists()
        compose.onNodeWithText("No respondieron: Clima.").assertExists()
        compose.onNodeWithText("Encender las que faltan").performClick(); assertEquals(listOf(true), asked)
        compose.onRoot().captureRoboImage("build/screenshots/mcp-channel-all.png")
    }
}
