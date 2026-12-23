package com.zirakusa.gatewayhub.data

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.ArkaApp
import com.zirakusa.gatewayhub.assistant.CredentialNotice
import com.zirakusa.gatewayhub.assistant.WipeCard
import com.zirakusa.gatewayhub.assistant.agent.AgentStore
import com.zirakusa.gatewayhub.assistant.agent.BackupRules
import com.zirakusa.gatewayhub.assistant.agent.RemoteServer
import com.zirakusa.gatewayhub.assistant.agent.ScheduledTask
import com.zirakusa.gatewayhub.assistant.agent.ServerRules
import com.zirakusa.gatewayhub.assistant.agent.TaskAlarmReceiver
import com.zirakusa.gatewayhub.assistant.refill.RefillJob
import com.zirakusa.gatewayhub.text.TextProvider
import com.zirakusa.gatewayhub.ui.HubTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The first start of 1.1.0 leaves no credential of an older version, whoever starts the process, and says it once. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class CredentialWipeTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val secrets = listOf("deepseek", "claude", "custom_api", "exit", "hf_token", "otro_proveedor")
    private val marks = listOf("hub_dueno_secreto", "gw_enlace_secreto", "clave-secreta", "ficha-en-la-direccion-0123456789")

    @Before fun fresh() { FakeKeystore.install(); newProcess() }
    @After fun done() { FakeKeystore.remove(); newProcess(); CredentialWipe.vault = KeyVault.Android }

    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    /** Everything an older Arka could have kept, as 1.0.1 left it: as if this version had never run. */
    private fun seed() {
        val store = AgentStore.get(context)
        for (n in secrets) assertTrue(KeystoreSecret(context, n).save("clave-secreta-$n"))
        prefs("hub_session").edit().putString("sealed", "hub_dueno_secreto").putString("url", "https://hub.example").commit()
        prefs("lucia_mcp").edit().putString("sealed", "gw_enlace_secreto").commit()
        prefs("hub_prefs").edit().putString("url", "https://hub.example").commit()
        for (alias in listOf("gateway_hub_owner", "gateway_hub_lucia_agent"))
            FakeKeystore.keys[alias] = javax.crypto.spec.SecretKeySpec(ByteArray(32), "AES")
        FakeKeystore.keys["de_otra_cosa"] = javax.crypto.spec.SecretKeySpec(ByteArray(32), "AES")
        prefs("exit").edit().putString("address", "https://mio.example.dev").putString("model", "m").putBoolean("on", true).commit()
        prefs("rellenado").edit().putString("provider", "CUSTOM").putString("custom_url", "https://ia.example.com").putString("custom_model", "m").putString("mode", "UNLIMITED_API").commit()
        prefs("mcp_diagnostics").edit().putString("pending", "[]").putBoolean("sending", true).commit()
        prefs("assistant").edit().putString("nombre", "Luna").commit()
        assertTrue(store.saveServer(RemoteServer(0, "Mío", "https://mcp.example.dev/s/ficha-en-la-direccion-0123456789/mcp?token=clave-secreta", "Authorization", trusted = setOf("x")), "clave-secreta").isEmpty())
        store.saveTask(ScheduledTask(0, "Noticias", "dime algo", 9, 0))
        store.remember("Mi hija se llama Ana")
        val jobs = context.getSystemService(JobScheduler::class.java)
        for (id in listOf(8451, 7701)) jobs.schedule(JobInfo.Builder(id, ComponentName(context, RefillJob::class.java)).setOverrideDeadline(1).build())
        prefs("credential_wipe").edit().clear().commit()
        newProcess()
    }

    private fun files() = listOf(File(context.applicationInfo.dataDir, "shared_prefs"), context.filesDir).flatMap { d -> d.walk().filter { it.isFile }.toList() }

    private fun assertEmpty() {
        for (n in secrets) assertFalse(n, KeystoreSecret(context, n).present)
        for (n in listOf("hub_session", "lucia_mcp", "hub_prefs", "exit")) assertTrue(n, prefs(n).all.isEmpty())
        for (f in files()) { val text = f.readText(); for (m in marks) assertFalse("$m in ${f.name}", m in text) }
        assertEquals(setOf("de_otra_cosa"), FakeKeystore.keys.keys.toSet())
        assertFalse(InternetExit.on(context)); assertFalse(InternetExit.configured(context)); assertFalse(InternetExit.hasKey(context))
        assertEquals("", prefs("rellenado").all.keys.filter { it == "provider" || it.startsWith("custom") }.joinToString())
        assertFalse(prefs("mcp_diagnostics").contains("pending"))
        val store = AgentStore.get(context)
        store.servers.single().let { assertFalse(it.on); assertTrue(it.trusted.isEmpty()); assertNull(store.headerValue(it)); assertEquals("https://mcp.example.dev/s", it.url) }
        assertFalse(store.tasks.single().on)
        val jobs = context.getSystemService(JobScheduler::class.java)
        assertNull(jobs.getPendingJob(8451)); assertNull(jobs.getPendingJob(7701))
        // What is not a credential stays.
        assertEquals("Luna", prefs("assistant").getString("nombre", null)); assertEquals("UNLIMITED_API", prefs("rellenado").getString("mode", null))
        assertEquals(1, store.facts.size); assertEquals("Mío", store.servers.single().name); assertEquals("dime algo", store.tasks.single().prompt)
    }

    @Test fun theFirstStartDeletesThemAllWithoutTheNetwork() {
        seed()
        FakeNet().use { net ->
            (context as ArkaApp).onCreate()
            assertEmpty()
            assertTrue(net.asked.isEmpty())
        }
        assertTrue(CredentialWipe.notice(context))
    }

    /** A family app asking for text can start the process before Arka's own start: they go first there too. */
    @Test fun aFamilyAppStartingTheProcessDeletesThemToo() {
        seed()
        Robolectric.buildContentProvider(TextProvider::class.java).create(context.packageName + ".text").get().call(TextProvider.METHOD_CANCEL, null, null)
        assertEmpty()
    }

    /** After the boot nothing scheduled goes on by itself. */
    @Test fun theBootStartsNoTask() {
        seed()
        (context as ArkaApp).onCreate()
        TaskAlarmReceiver.check(context)
        assertNull(org.robolectric.Shadows.shadowOf(context.getSystemService(android.app.AlarmManager::class.java)).nextScheduledAlarm)
        assertNull(context.getSystemService(JobScheduler::class.java).getPendingJob(7701))
    }

    @Test fun itRunsOnceAndLeavesTheNewKeysAlone() {
        seed()
        assertTrue(CredentialWipe.ensure(context))
        openExit(context, key = "clave-nueva-1234")
        newProcess()
        assertTrue(CredentialWipe.ensure(context))
        assertTrue(InternetExit.on(context)); assertTrue(InternetExit.hasKey(context))
    }

    /** What can't be deleted is tried again on the next start; the sealed values go anyway. */
    @Test fun aKeystoreThatFailsIsTriedAgain() {
        seed()
        FakeKeystore.broken = true
        assertTrue(CredentialWipe.ensure(context))
        for (n in secrets) assertFalse(n, KeystoreSecret(context, n).present)
        assertTrue(FakeKeystore.keys.keys.any { it.startsWith("gateway_hub_") })
        FakeKeystore.broken = false
        newProcess()
        assertTrue(CredentialWipe.ensure(context))
        assertEmpty()
    }

    /** While something could not be deleted the exit can't be on, and the next start tries again. */
    @Test fun whileSomethingIsLeftTheExitStaysClosed() {
        seed()
        val blocked = File(context.filesDir, AgentStore.SERVERS + ".part").apply { mkdirs(); resolve("x").writeText("x") }      // can't be written
        assertFalse(CredentialWipe.ensure(context))
        openPrefs()
        assertFalse(InternetExit.on(context))
        blocked.deleteRecursively()
        newProcess()
        assertTrue(CredentialWipe.ensure(context))
        assertEmpty()
    }
    private fun openPrefs() { prefs("exit").edit().putString("address", "https://mio.example.dev").putString("model", "m").putBoolean("on", true).commit() }

    @Test fun aNewPhoneSeesNoNotice() {
        assertTrue(CredentialWipe.ensure(context))
        assertFalse(CredentialWipe.notice(context))
    }

    @Test fun theNoticeIsShownOnceAndSaysToRevokeThem() {
        seed(); CredentialWipe.ensure(context)
        compose.setContent { HubTheme { CredentialNotice() } }
        compose.onNodeWithText("Borrarlas aquí NO las anula", substring = true).assertExists()
        compose.onNodeWithText("revócalas", substring = true).assertExists()
        compose.onNodeWithText("Entendido").performClick()
        compose.onNodeWithText("Borré las claves guardadas").assertDoesNotExist()
        assertFalse(CredentialWipe.notice(context))
    }

    @Test fun theButtonAsksAndDeletesThemAll() {
        CredentialWipe.ensure(context)
        openExit(context, key = "clave-nueva-1234")
        compose.setContent { HubTheme { WipeCard() } }
        compose.onNodeWithText("Borrar todas las credenciales").performClick()
        assertTrue(InternetExit.hasKey(context))                                     // nothing before the «sí»
        compose.onNodeWithText("Borrar").performClick()
        assertFalse(InternetExit.hasKey(context)); assertFalse(InternetExit.on(context)); assertTrue(FakeKeystore.keys.isEmpty())
        compose.onNodeWithText("Borradas de este teléfono. Anúlalas también en cada proveedor.").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/settings-credentials.png")
    }

    @Test fun aBackupNeitherCarriesNorBringsACredential() {
        val url = "https://mcp.example.dev/s/ficha-en-la-direccion-0123456789/mcp?token=clave-secreta"
        val server = RemoteServer(1, "Mío", url, "Authorization", trusted = setOf("x"))
        val text = BackupRules.write(BackupRules.Parts(emptyList(), emptyList(), true, emptyList(), emptyList(), listOf(server)), 1)
        for (m in marks) assertFalse(m, m in text)
        // A file made by an older version, or crafted, with the token still in the address.
        val old = org.json.JSONObject(text).apply { getJSONObject("servers").getJSONArray("servers").getJSONObject(0).put("url", url).put("on", true).put("value", "clave-secreta") }
        val back = assertNotNull(BackupRules.read(old.toString())).let { BackupRules.read(old.toString())!! }
        back.servers.single().let { assertEquals("https://mcp.example.dev/s", it.url); assertFalse(it.on); assertTrue(it.trusted.isEmpty()) }
        assertFalse("clave-secreta" in ServerRules.toJson(back.servers))
    }

    @Test fun addressesLoseOnlyWhatCouldBeAToken() {
        assertEquals("https://a.dev/mcp", ServerRules.withoutSecrets("https://a.dev/mcp?key=x"))
        assertEquals("https://a.dev", ServerRules.withoutSecrets("https://a.dev"))
        assertEquals("https://a.dev/v1/herramientas-de-la-casa/mcp", ServerRules.withoutSecrets("https://a.dev/v1/herramientas-de-la-casa/mcp"))
        assertEquals("https://a.dev/d", ServerRules.withoutSecrets("https://a.dev/d/3e6076f88b2ae131ea6e/mcp"))
    }
}
