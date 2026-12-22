package com.zirakusa.gatewayhub.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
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
        // Arka's pages: the side menu shows Chat, Modelos, Benchmark, Memoria, Tareas, Habilidades and Servidores MCP;
        // the rest open from Configuración, ← back there.
        assertEquals(listOf(AssistantPage.CHAT, AssistantPage.MODELS, AssistantPage.BENCH, AssistantPage.MEMORY, AssistantPage.TASKS,
            AssistantPage.SKILLS, AssistantPage.SERVERS, AssistantPage.RS, AssistantPage.MCP, AssistantPage.GOSBI, AssistantPage.SETTINGS),
            AssistantPage.entries.toList())
        assertEquals(setOf(AssistantPage.RS, AssistantPage.MCP, AssistantPage.GOSBI), FROM_SETTINGS)
        // One way in each: the rules from Reconocimiento de intenciones y Harness, the apps and Gosbi from Seguridad.
        assertEquals(SettingsSection.INTENTS, AssistantPage.RS.parent); assertEquals(SettingsSection.SECURITY, AssistantPage.MCP.parent)
        assertEquals(SettingsSection.SECURITY, AssistantPage.GOSBI.parent)
        // «Con variables»: only the rules with a {variable}; the variables are marked for the gold highlight.
        val variables = rsGroups("", filter = RsFilter(variables = true)).flatMap { it.rules }
        assertTrue(variables.isNotEmpty() && variables.all { '{' in it.shown })
        assertTrue(variables.any { it.intent == "lucia.call" })
        assertEquals(listOf("llama a " to false, "{contacto}" to true), templateParts("llama a {contacto}"))
        assertEquals(listOf("pon " to false, "{a}" to true, " y " to false, "{b}" to true), templateParts("pon {a} y {b}"))
        assertEquals(listOf("hora" to false), templateParts("hora"))
        assertEquals(RsTotals(Examples.rules.size, 0, 0), RsTotals.of(IntentDataset.EMPTY, LearnedRules.EMPTY, null))
        assertEquals(0.5f, DatasetProgress(2, 4).fraction); assertEquals(0f, DatasetProgress(0, 0).fraction)
    }

    /** Compact: the hero with the totals and the switch, every category in one grouped list, the ⓘ and the pill search. */
    @Test fun rsPage() {
        var learn by androidx.compose.runtime.mutableStateOf(true)
        var menus = 0
        val nav = RsNav()
        compose.setContent { HubTheme { RsScreen(Interpreter.FEELINGS, learn = learn, setLearn = { learn = it }, nav = nav, openMenu = { menus++ }) } }
        compose.onNodeWithText("Reconocimiento de intenciones").assertExists()
        compose.onNodeWithText("Reglas base").assertExists()
        compose.onNodeWithText(Examples.rules.size.toString()).assertExists()
        compose.onNodeWithText("Intérprete del modelo ahora: Reconocimiento de intenciones").assertExists()
        val music = rsGroups("").first { it.category == Categories.MUSICA }
        compose.onNodeWithText("Música (Stone)").assertExists()
        compose.onAllNodesWithText("${music.rules.size} · 0").onFirst().assertExists()
        compose.onNodeWithText("Vídeo (Stone Video)").assertExists()
        compose.onNodeWithText("Buscar frase o intención…").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/rs.png")
        compose.onNodeWithText("Aprender intenciones nuevas").performClick()
        assertEquals(false, learn)
        compose.onNodeWithContentDescription("Abrir menú").performClick()
        assertEquals(1, menus)
        compose.onNodeWithContentDescription("Estado del motor").performClick()
        compose.onNodeWithText("Solo reglas").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/rs-info.png")
        compose.onNodeWithText("Cerrar").performClick()
        // A row opens its own page; ← comes back.
        compose.onNodeWithText("Música (Stone)").performClick()
        assertEquals(Categories.MUSICA, nav.category)
        compose.onNodeWithText("Con variables").assertExists()
        compose.onNodeWithContentDescription("Atrás").performClick()
        assertEquals(null, nav.category)
        // The pill filters every category as one types.
        compose.onNodeWithContentDescription("Buscar frase o intención…").performTextInput("linterna")
        compose.onNodeWithText("enciende la linterna").assertExists()
        compose.onNodeWithText("Reglas base").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/screenshots/rs-search.png")
    }

    @Test fun rsOpensEachApp() {
        val opened = mutableListOf<String>()
        compose.setContent { HubTheme { RsScreen(Interpreter.FEELINGS, nav = RsNav(Categories.CAMARA)) { opened += it.id; it.id == "camara" } } }
        compose.onNodeWithText("Abrir").performClick()
        assertEquals(listOf("camara"), opened)
        compose.onNodeWithText("No se pudo abrir esta app.").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/screenshots/rs-abrir.png")
    }

    private class Data(override val dataset: IntentDataset) : DatasetControls {
        override val where = "Descargas/model/"
        override var expanding by androidx.compose.runtime.mutableStateOf<String?>(null)
        override val note: DatasetNote? = DatasetNote.Added(4, 1)
        override val hasKey = true
        override fun expand(group: String, asks: List<DatasetAsk>) { expanded += group }
        override fun expandAll(groups: List<Pair<String, List<DatasetAsk>>>) { all += groups }
        val all = mutableListOf<Pair<String, List<DatasetAsk>>>()
        override fun import(uri: android.net.Uri) = Unit
        override fun remove(phrase: DatasetPhrase) { removed += phrase }
        override var progress by androidx.compose.runtime.mutableStateOf<DatasetProgress?>(null)
        var cancelled = 0
        override fun cancel() { cancelled++ }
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
        val nav = RsNav()
        compose.setContent { HubTheme { RsScreen(Interpreter.FEELINGS, data, nav = nav) { true } } }
        compose.onNodeWithText("Guardado en Descargas/model/intents_dataset.lucia").assertExists()
        compose.onNodeWithText("Añadidas 4 frases", substring = true).assertExists()        // the last result
        compose.onNodeWithText("4").assertExists()                                                // the hero: variants
        compose.onRoot().captureRoboImage("build/screenshots/rs-dataset.png")
        compose.onNodeWithText("Ampliar todas las categorías").performClick()
        assertTrue(data.all.any { (key, asks) -> key == Categories.SISTEMA && asks.any { it.intent == "lucia.time_now" } })
        assertTrue(data.all.flatMap { it.second }.any { it.intent == "lucia.call" && it.phrase == "llama a {contacto}" })
        // While it runs: the batch, a bar and «Cancelar».
        data.expanding = ALL; data.progress = DatasetProgress(1, 9)
        compose.onNodeWithText("Ampliando: lote 2 de 9").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/rs-dataset-progress.png")
        compose.onNodeWithText("Cancelar").performClick()
        assertEquals(1, data.cancelled)
        data.expanding = null; data.progress = null
        // Sistema's page: «Ampliar con IA», the chips, and each intent with its variants behind a counter.
        compose.onNodeWithText("Sistema").performClick()
        compose.onNodeWithText("EN").performClick()
        compose.onNodeWithText("what time is it").assertExists()                                  // a language chip opens the variants
        compose.onNodeWithText("dime la hora porfa").assertDoesNotExist()                         // Spanish filtered out
        compose.onRoot().captureRoboImage("build/screenshots/rs-dataset-english.png")
        compose.onNodeWithText("Ampliar con IA").performClick()
        assertEquals(listOf(Categories.SISTEMA), data.expanded)
        compose.onAllNodesWithContentDescription("Quitar frase")[0].performClick()
        assertEquals("what time is it", data.removed.single().text)
        compose.onNodeWithText("Todas").performClick()
        compose.onAllNodesWithContentDescription("Variantes: 2")[0].performClick()                // «qué hora es»: 2 variants
        compose.onNodeWithText("dime la hora porfa").assertExists()
        val sistema = rsGroups("", data.dataset, RsFilter(category = Categories.SISTEMA)).single().rules.filter { it.intent != null }
        val time = sistema.indexOfFirst { it.intent == "lucia.time_now" }
        compose.onAllNodesWithContentDescription("Opciones de la intención")[time].performClick()
        compose.onNodeWithText("Regenerar variantes").performClick()
        assertEquals("lucia.time_now", data.expanded.last())
        compose.onAllNodesWithContentDescription("Opciones de la intención")[time].performClick()
        compose.onNodeWithText("Eliminar variantes").performClick()
        compose.onRoot().captureRoboImage("build/screenshots/rs-delete-variants.png")
        compose.onNodeWithText("Eliminar").performClick()
        assertEquals(setOf("what time is it", "dime la hora porfa"), data.removed.drop(1).map { it.text }.toSet())   // both, at once
        compose.onNodeWithText("Con variables").performClick()
        compose.onNodeWithText("qué hora es").assertDoesNotExist()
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
        val nav = RsNav(Categories.SISTEMA)
        compose.setContent { HubTheme { RsScreen(Interpreter.FEELINGS, learned = learned, nav = nav) { true } } }
        val all = rsGroups("", learned = learned.learned)
        fun count(c: String) = all.first { it.category == c }.rules.size
        // Move Sistema's first rule to Cámara from its ⋮: saved at once, with a toast, and the counts follow.
        compose.onAllNodesWithContentDescription("Opciones de la intención")[0].performClick()
        compose.onNodeWithText("Reasignar categoría").performClick()
        listOf("Sistema", "Cámara", "Música", "Vídeo").forEach { compose.onAllNodesWithText(it).onLast().assertExists() }
        compose.onRoot().captureRoboImage("build/screenshots/rs-reassign.png")
        compose.onNodeWithText("Cámara").performClick()
        compose.waitForIdle()
        assertEquals("Categoría guardada en Descargas/model/learned_intents.lucia", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        val moved = all.first { it.category == Categories.SISTEMA }.rules.first { it.intent != null }.intent!!
        assertEquals(Categories.CAMARA, learned.learned.category(moved))
        nav.category = null
        compose.onAllNodesWithText("${count(Categories.SISTEMA) - 1} · 0").onFirst().assertExists()
        // Moved: marked as such in Cámara, and the menu offers going back to its default.
        compose.onNodeWithText("Cámara").performClick()
        compose.onNodeWithText("Cámara · cambiada", substring = true).assertExists()
        val index = rsGroups("", filter = RsFilter(category = Categories.CAMARA), learned = learned.learned).single().rules
            .filter { it.intent != null }.indexOfFirst { it.intent == moved }
        compose.onAllNodesWithContentDescription("Opciones de la intención")[index].performClick()
        compose.onNodeWithText("Reasignar categoría").performClick()
        compose.onNodeWithText("Restablecer (Sistema)").performClick()
        compose.waitForIdle()
        assertEquals(Categories.SISTEMA, learned.learned.category(moved))
        assertTrue(learned.learned.overrides.isEmpty())
        // Saved phrases show under their rule (Teléfono), found by the search too.
        nav.category = null
        compose.onNodeWithContentDescription("Buscar frase o intención…").performTextInput("telefonea")
        compose.onNodeWithText("telefonea a {contacto}").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/rs-camara.png")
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
