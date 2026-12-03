package com.zirakusa.gatewayhub.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasScrollAction
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.ui.HubTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** «RS» (Reconocimiento de intenciones) in the side menu next to MCP, and «Sentimientos» as one more app in MCP. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class RsScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun groupsAndSearch() {
        val all = rsGroups("")
        assertEquals(listOf(Categories.SISTEMA, Categories.CAMARA, Categories.MUSICA, Categories.VIDEO), all.take(4).map { it.category })
        assertEquals(null, all.first().app)                                                     // Sistema: no app to open
        assertEquals(Examples.rules.size, all.sumOf { it.rules.size })                           // every rule once
        // «Abre la cámara» is Cámara, not Sistema; Stone's rules are Música.
        assertTrue(all.first { it.category == Categories.CAMARA }.rules.any { it.intent == "lucia.open_app" })
        assertTrue(all.first { it.category == Categories.SISTEMA }.rules.none { it.intent == "lucia.open_app" })
        assertTrue(all.first { it.category == Categories.MUSICA }.rules.any { it.intent == "equalizer_set_enabled" })
        val music = rsGroups("cancion")                                                          // accents ignored
        assertTrue(music.all { g -> g.rules.all { "cancion" in Words.normalize(it.rule.phrase + " " + (it.rule.label ?: it.rule.tool.orEmpty())) } })
        assertTrue(music.any { it.category == Categories.MUSICA })
        assertTrue(rsGroups("zzz nada").isEmpty())
        // The templates are what is shown and searched.
        assertEquals("llama a {contacto}", rsGroups("{contacto}").flatMap { it.rules }.first { it.intent == "lucia.call" }.shown)
        // By category, and a moved rule goes with its new one.
        val moved = LearnedRules.EMPTY.withCategory("lucia.flashlight_on", Categories.CAMARA, 1)!!
        val camara = rsGroups("", filter = RsFilter(category = Categories.CAMARA), learned = moved)
        assertEquals(listOf(Categories.CAMARA), camara.map { it.category })
        assertTrue(camara.single().rules.single { it.intent == "lucia.flashlight_on" }.overridden)
        assertTrue(rsGroups("", filter = RsFilter(category = Categories.SISTEMA), learned = moved).single().rules.none { it.intent == "lucia.flashlight_on" })
        // The side menu: MCP stays as it was, RS right after it.
        val pages = AssistantPage.entries
        assertEquals(pages.indexOf(AssistantPage.MCP) + 1, pages.indexOf(AssistantPage.RS))
    }

    @Test fun rsPage() {
        compose.setContent { HubTheme { RsScreen(Interpreter.FEELINGS) } }
        compose.onNodeWithText("Reconocimiento de intenciones").assertExists()
        compose.onNodeWithText("Intérprete del modelo ahora: Reconocimiento de intenciones").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/rs.png")
    }

    @Test fun rsOpensEachApp() {
        val opened = mutableListOf<String>()
        compose.setContent { HubTheme { RsScreen(Interpreter.FEELINGS) { opened += it.id; it.id == "camara" } } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Cámara"))
        compose.onAllNodesWithText("Abrir")[0].performClick()                                   // Sistema has none: the first is Cámara
        assertEquals(listOf("camara"), opened)
        compose.onNodeWithText("No se pudo abrir esta app.").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/screenshots/rs-abrir.png")
    }

    private class Data(override val dataset: IntentDataset) : DatasetControls {
        override val where = "Descargas/model/"
        override val expanding: String? = null
        override val note: DatasetNote? = DatasetNote.Added(4, 1)
        override val hasKey = true
        override fun expand(group: String, asks: List<DatasetAsk>) { expanded += group }
        override fun expandAll(groups: List<Pair<String, List<DatasetAsk>>>) { all += groups }
        val all = mutableListOf<Pair<String, List<DatasetAsk>>>()
        override fun import(uri: android.net.Uri) = Unit
        override fun remove(phrase: DatasetPhrase) { removed += phrase }
        override fun saveKey(key: String) = true
        override fun forgetKey() = Unit
        val expanded = mutableListOf<String>()
        val removed = mutableListOf<DatasetPhrase>()
    }

    /** The dataset card, the quick filters and each phrase with its action; the cards' buttons stay reachable. */
    @Test fun rsWithTheDatasetAndFilters() {
        val today = java.time.LocalDate.of(2026, 12, 2)
        val data = Data(IntentDataset.of(listOf(
            DatasetPhrase("lucia.time_now", "what time is it", "en", true),
            DatasetPhrase("lucia.time_now", "dime la hora porfa", "es", true),
            DatasetPhrase("lucia.timer_set", "set a timer for 5 minutes", "en", true),
            DatasetPhrase("equalizer_set_enabled", "turn on the equalizer", "en", true),
        ), today).dataset)
        compose.setContent { HubTheme { RsScreen(Interpreter.FEELINGS, data) { true } } }
        compose.onNodeWithText("Ampliar reglas con IA").assertExists()
        compose.onNodeWithText("Guardado en Descargas/model/intents_dataset.lucia").assertExists()
        compose.onNodeWithText("4 frases ampliadas").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/rs-dataset.png")
        compose.onNodeWithText("Ampliar todas las categorías").performClick()
        assertTrue(data.all.any { (key, asks) -> key == Categories.SISTEMA && asks.any { it.intent == "lucia.time_now" } })
        assertTrue(data.all.flatMap { it.second }.any { it.intent == "lucia.call" && it.phrase == "llama a {contacto}" })
        compose.onNodeWithText("EN").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("what time is it"))
        compose.onNodeWithText("what time is it").assertExists()
        compose.onNodeWithText("dime la hora porfa").assertDoesNotExist()                     // Spanish filtered out
        compose.onRoot().captureRoboImage("build/screenshots/rs-dataset-english.png")
        compose.onAllNodesWithText("Ampliar con IA")[0].performClick()
        assertEquals(listOf(Categories.SISTEMA), data.expanded)
        compose.onAllNodesWithContentDescription("Ampliar esta regla con IA")[0].performClick()   // one rule alone
        assertEquals("lucia.time_now", data.expanded.last())
        compose.onAllNodesWithContentDescription("Quitar frase")[0].performClick()
        assertEquals("what time is it", data.removed.single().text)                    // the first rule shown with one
    }

    private class Learned : LearnedControls {
        override var learned by androidx.compose.runtime.mutableStateOf(LearnedRules.EMPTY)
        override val where = "Descargas/model/"
        val removed = mutableListOf<String>()
        override fun setCategory(intent: String, category: String?, done: (LearnedControls.Saved) -> Unit) {
            learned = learned.withCategory(intent, category, 1) ?: return done(LearnedControls.Saved.FAILED)
            done(LearnedControls.Saved.SHARED)
        }
        override fun remove(intent: String, text: String) { removed += text; learned = learned.minus(intent, text) }
    }

    /** Category chips with their counts, the quick selector per rule (saved at once, with a toast) and the saved phrases. */
    @Test fun rsByCategory() {
        val learned = Learned()
        learned.learned = (LearnedRules.EMPTY.add("lucia.call", null, listOf("telefonea a {contacto}"), "es", 1, IntentDataset.EMPTY,
            java.time.LocalDate.of(2026, 12, 3)) as LearnedRules.Outcome.Added).rules
        compose.setContent { HubTheme { RsScreen(Interpreter.FEELINGS, learned = learned) { true } } }
        val all = rsGroups("", learned = learned.learned)
        fun count(c: String) = all.first { it.category == c }.rules.size
        compose.onNodeWithText("Todas (${Examples.rules.size})").assertExists()
        compose.onNodeWithText("Sistema (${count(Categories.SISTEMA)})").assertExists()
        compose.onNodeWithText("Vídeo (${count(Categories.VIDEO)})").assertExists()
        compose.onNodeWithText("Cámara (${count(Categories.CAMARA)})").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("«abre la cámara»"))
        compose.onRoot().captureRoboImage("build/screenshots/rs-camara.png")
        // Move Sistema's first rule to Cámara: saved, toast, and the counts follow at once.
        compose.onNodeWithText("Sistema (${count(Categories.SISTEMA)})").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("«enciende la linterna»"))
        compose.onAllNodesWithText("Sistema ▾")[0].performClick()
        listOf("Cámara", "Música", "Vídeo").forEach { compose.onNodeWithText(it).assertExists() }   // the menu's four
        compose.onAllNodesWithText("Sistema").assertCountEquals(2)                                // the card's title and the menu
        compose.onAllNodesWithText("Cámara")[0].performClick()
        compose.waitForIdle()
        assertEquals("Categoría guardada en Descargas/model/learned_intents.lucia", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        val moved = all.first { it.category == Categories.SISTEMA }.rules.first().intent!!
        assertEquals(Categories.CAMARA, learned.learned.category(moved))
        compose.onNodeWithText("Sistema (${count(Categories.SISTEMA) - 1})").assertExists()
        compose.onNodeWithText("Cámara (${count(Categories.CAMARA) + 1})").assertExists()
        // Moved: marked as such, and the menu offers going back to its default.
        compose.onNodeWithText("Todas (${Examples.rules.size})").performClick()
        compose.onNodeWithText("Cámara (${count(Categories.CAMARA) + 1})").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Cámara · cambiada ▾"))
        compose.onNodeWithText("Cámara · cambiada ▾").performClick()
        compose.onNodeWithText("Restablecer (Sistema)").performClick()
        compose.waitForIdle()
        assertEquals(Categories.SISTEMA, learned.learned.category(moved))
        assertTrue(learned.learned.overrides.isEmpty())
        // Saved phrases show under their rule (Teléfono), with the template and a way to take them out.
        compose.onNodeWithText("Todas (${Examples.rules.size})").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Buscar una frase o lo que hace"))
        compose.onNodeWithText("Buscar una frase o lo que hace").performTextInput("telefonea")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("telefonea a {contacto}"))
        compose.onNodeWithText("«llama a {contacto}»").assertExists()                      // the rule as its template
        compose.onNodeWithContentDescription("Guardada en reglas").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/rs-guardadas.png")
        compose.onNodeWithContentDescription("Quitar frase").performClick()
        assertEquals(listOf("telefonea a {contacto}"), learned.removed)
    }

    @Test fun intentRecognitionAppearsInMcp() {
        var opened = 0
        compose.setContent { HubTheme { PhoneMcpScreen(AssistantState(Brain(com.zirakusa.gatewayhub.FakeHands())), {}) { opened++ } } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("${Examples.rules.size} reglas de intención"))
        compose.onNodeWithText("Reconocimiento de intenciones").assertExists()
        compose.onNodeWithText("Abrir").performClick(); assertEquals(1, opened)                // «Abrir» → RS
        compose.onNodeWithText("Herramientas").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Integración pendiente", substring = true))
        compose.onNodeWithText("Integración pendiente", substring = true).assertExists()       // no tools made up
        compose.onRoot().captureRoboImage("build/screenshots/mcp-sentimientos.png")
    }
}
