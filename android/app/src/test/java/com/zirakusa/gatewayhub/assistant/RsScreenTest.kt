package com.zirakusa.gatewayhub.assistant

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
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
        assertEquals(null, all.first().app)                                                     // Lucía's own first
        assertEquals(Examples.rules.size, all.sumOf { it.rules.size })                           // every rule once
        val music = rsGroups("cancion")                                                          // accents ignored
        assertTrue(music.all { g -> g.rules.all { "cancion" in Words.normalize(it.rule.phrase + " " + (it.rule.label ?: it.rule.tool.orEmpty())) } })
        assertTrue(music.any { it.app?.id == "stone" })
        assertTrue(rsGroups("zzz nada").isEmpty())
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
        compose.setContent { HubTheme { RsScreen(Interpreter.FEELINGS) { opened += it.id; it.id == "stone" } } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Stone"))
        compose.onAllNodesWithText("Abrir")[0].performClick()                                   // Lucía's own card has none: the first is Stone
        assertEquals(listOf("stone"), opened)
        compose.onNodeWithText("No se pudo abrir esta app.").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/screenshots/rs-abrir.png")
    }

    private class Data(override val dataset: IntentDataset) : DatasetControls {
        override val where = "Descargas/model/"
        override val expanding: String? = null
        override val note: DatasetNote? = DatasetNote.Added(4, 1)
        override val hasKey = true
        override fun expand(group: String, asks: List<DatasetAsk>) { expanded += group }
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
        compose.onNodeWithText("English").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("what time is it"))
        compose.onNodeWithText("what time is it").assertExists()
        compose.onNodeWithText("dime la hora porfa").assertDoesNotExist()                     // Spanish filtered out
        compose.onRoot().captureRoboImage("build/screenshots/rs-dataset-english.png")
        compose.onAllNodesWithText("Ampliar con IA")[0].performClick()
        assertEquals(listOf("lucia"), data.expanded)
        compose.onAllNodesWithContentDescription("Quitar frase")[0].performClick()
        assertEquals("set a timer for 5 minutes", data.removed.single().text)          // the first rule shown with one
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
