package com.zirakusa.gatewayhub.assistant.local

import androidx.test.core.app.ApplicationProvider
import com.zirakusa.gatewayhub.assistant.Categories
import com.zirakusa.gatewayhub.assistant.Classifier
import com.zirakusa.gatewayhub.assistant.DatasetAsk
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.LearnedControls
import com.zirakusa.gatewayhub.assistant.LearnedRules
import com.zirakusa.gatewayhub.assistant.RecoveredIntent
import com.zirakusa.gatewayhub.assistant.RecoveryFailure
import com.zirakusa.gatewayhub.assistant.SaveOutcome
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * `learned_intents.lucia` on disk: «Guardar en reglas» and a category change are written at once (inside Arka while
 * «Descargas/model/» isn't linked, with the toast saying so) and are what a new start reads back; a refused rule writes
 * nothing. Also «Ampliar con IA» keeps the template markers in the phrases it gets back.
 */
@RunWith(RobolectricTestRunner::class)
class LearnedStoreTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val file = File(context.filesDir, LearnedRules.FILE)

    @After fun stop() = scope.cancel()

    private fun store(): LearnedStore {
        val prefs = context.getSharedPreferences("learned-test", 0)
        val folder = ModelFolderAccess(context, prefs, scope, { true }) { _, _ -> }
        return LearnedStore(context, folder, scope, { IntentDataset.EMPTY }) { 1_764_000_000_000 }
    }

    private fun waitFor(what: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!what() && System.currentTimeMillis() < until) Thread.sleep(10)
        assertTrue(what())
    }

    private val time = RecoveredIntent("me dices la horita", "lucia.time_now", "lucia", "qué hora es",
        listOf("dime la hora porfa"), 0.9, by = Classifier())

    @Test fun savedRulesAndCategoriesAreWrittenAtOnceAndReadBack() {
        file.delete()
        val s = store()
        assertEquals(null, s.where)                                                // not linked: inside Arka only
        // A refused one writes nothing.
        assertEquals(SaveOutcome.Refused(RecoveryFailure.COLLISION, "abre la cámara"), s.verify(time.copy(variants = listOf("abre la cámara"))))
        assertEquals(SaveOutcome.Refused(RecoveryFailure.COLLISION, "abre la cámara"), s.keep(time.copy(variants = listOf("abre la cámara"))))
        assertEquals(false, file.exists())
        // A good one: kept, matched at once, written.
        assertEquals(null, s.verify(time))
        assertEquals(SaveOutcome.Kept(2, null), s.keep(time))
        assertEquals("qué hora es", s.learned.phrases.match("me dices la horita"))
        waitFor { file.exists() && LearnedRules.read(file.readText()).rules.rules.isNotEmpty() }
        // A category change: saved at once, and the toast says where.
        val saved = CountDownLatch(1)
        var where: LearnedControls.Saved? = null
        s.setCategory("lucia.flashlight_on", Categories.CAMARA) { where = it; saved.countDown() }
        assertTrue(saved.await(5, TimeUnit.SECONDS))
        assertEquals(LearnedControls.Saved.PRIVATE, where)
        val bad = CountDownLatch(1)
        s.setCategory("lucia.flashlight_on", "cohetes") { where = it; bad.countDown() }
        assertTrue(bad.await(5, TimeUnit.SECONDS))
        assertEquals(LearnedControls.Saved.FAILED, where)
        // A new start reads both back.
        val again = store()
        waitFor { again.learned.rules.isNotEmpty() }
        assertEquals(Categories.CAMARA, again.learned.category("lucia.flashlight_on"))
        assertEquals(listOf("me dices la horita", "dime la hora porfa"), again.learned.rules.single().variants)
        // Taking a phrase out is saved too.
        again.remove("lucia.time_now", "Dime la hora porfa")
        waitFor { LearnedRules.read(file.readText()).rules.rules.single().variants == listOf("me dices la horita") }
    }

    @Test fun expandingKeepsTheTemplateMarkers() {
        val (system, user) = DatasetPrompt.prompt(listOf(DatasetAsk("lucia.call", "llama a {contacto}", "Llamar")), es = 2, en = 1)
        assertTrue("{contacto}" in system && "llama a {contacto}" in user)
        val content = JSONObject().put("variants", JSONArray()
            .put(JSONObject().put("intent", "lucia.call").put("text", "telefonea a {contacto}").put("lang", "es"))
            .put(JSONObject().put("intent", "lucia.call").put("text", "call {contacto}").put("lang", "en"))
            .put(JSONObject().put("intent", "lucia.time_now").put("text", "qué hora es pues").put("lang", "es"))).toString()
        val found = DatasetPrompt.variantsIn(content, setOf("lucia.call"))              // only what was asked
        assertEquals(listOf("telefonea a {contacto}", "call {contacto}"), found.map { it.text })
        val dataset = IntentDataset.of(found).dataset
        assertEquals("llama a José", dataset.match("Telefonea a José"))
    }
}
