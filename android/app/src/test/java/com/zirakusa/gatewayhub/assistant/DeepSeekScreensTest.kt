package com.zirakusa.gatewayhub.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.ui.HubTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** «Regenerar con DeepSeek» in the chat, «No reconocidas» in RS and the DeepSeek key in Ajustes › Modelos y API. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class DeepSeekScreensTest {
    @get:Rule val compose = createComposeRule()

    private val time = RecoveredIntent("me dices la horita", "lucia.time_now", "lucia", "qué hora es",
        listOf("dime la hora porfa", "qué horas son ya"), 0.92)

    private inner class Recoveries(var key: Boolean = true) : RecoveryControls {
        val results = mutableStateMapOf<String, Recovery>()
        val asked = mutableListOf<List<String>>()
        val saved = mutableListOf<String>()
        override val hasKey get() = key
        override var analyzing by mutableStateOf(false)
        override var lastSaved by mutableStateOf<Recovery.Saved?>(null)
        var answer: (String) -> Recovery = { Recovery.Failed(RecoveryFailure.NO_MATCH) }
        override fun of(said: String) = results[IntentDataset.key(said)]
        override fun recover(said: List<String>) { asked += said; said.forEach { results[IntentDataset.key(it)] = answer(it) } }
        override fun save(said: String) {
            saved += said
            val found = (results[IntentDataset.key(said)] as? Recovery.Found)?.intent ?: return
            results[IntentDataset.key(said)] = Recovery.Saved(found, 3, "Descargas/model/").also { lastSaved = it }
        }
        val approved = mutableListOf<Triple<String, String, List<String>>>()
        override fun approve(said: String, intent: String, variants: List<String>) {
            approved += Triple(said, intent, variants)
            val found = (results[IntentDataset.key(said)]?.let(::proposal) ?: time.copy(said = said, intentId = intent)).copy(variants = variants)
            results[IntentDataset.key(said)] = Recovery.Saved(found, variants.size + 1, "Descargas/model/", human = true).also { lastSaved = it }
        }
        val savedValid = mutableListOf<String>()
        override fun saveValid(said: String) {
            savedValid += said
            val r = results[IntentDataset.key(said)]
            val found = (r as? Recovery.Found)?.intent ?: (r as Recovery.Failed).intent!!
            results[IntentDataset.key(said)] = Recovery.Saved(found, 2, "Descargas/model/").also { lastSaved = it }
        }
    }

    private class Log : MissedLog {
        val log = MissedIntents()
        override var items by mutableStateOf(emptyList<Missed>())
        override fun add(said: String, reason: MissReason) { log.add(said, 1_764_000_000_000, reason); items = log.items }
        override fun remove(said: String) { log.remove(said); items = log.items }
    }

    @Test fun regenerateWithDeepSeekShowsTheIntentAndSavesItInTheRules() {
        val state = AssistantState(Brain(FakeHands()))
        val recovery = Recoveries().apply { answer = { Recovery.Found(time.copy(said = it)) } }
        state.recovery = recovery
        state.missed = Log()
        state.send("me dices la horita", byVoice = false)
        compose.setContent { HubTheme { AssistantScreen(state) } }
        compose.onNodeWithContentDescription("Acciones de la respuesta").performClick()
        compose.onNodeWithText("Regenerar con DeepSeek").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-deepseek-popover.png")
        compose.onNodeWithText("Regenerar con DeepSeek").performClick()
        assertEquals(listOf(listOf("me dices la horita")), recovery.asked)
        compose.onNodeWithText("lucia.time_now · Mocos").assertExists()
        compose.onNodeWithText("Equivale a «qué hora es»").assertExists()
        compose.onNodeWithText("Confianza: 92 %").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-deepseek-result.png")
        compose.onNodeWithText("Guardar en reglas").performClick()
        assertEquals(listOf("me dices la horita"), recovery.saved)
        compose.onNodeWithText("Guardada en las reglas (3 frases) en Descargas/model/learned_intents.lucia").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-deepseek-saved.png")
    }

    /** A variant that collides: «Guardar» in the card's header keeps the intent with the phrases that pass. */
    @Test fun theHeaderSavesTheIntentEvenWhenAVariantCollides() {
        val state = AssistantState(Brain(FakeHands()))
        val recovery = Recoveries().apply {
            answer = { said -> Recovery.Failed(RecoveryFailure.COLLISION, time.copy(said = said, variants = listOf("dime la hora porfa", "abre la cámara")),
                detail = "abre la cámara") }
        }
        state.recovery = recovery
        state.send("me dices la horita", byVoice = false)
        compose.setContent { HubTheme { AssistantScreen(state) } }
        compose.onNodeWithContentDescription("Acciones de la respuesta").performClick()
        compose.onNodeWithText("Regenerar con DeepSeek").performClick()
        compose.onNodeWithText("«abre la cámara» ya pertenece a otra acción. No se guardó nada.").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-deepseek-save-anyway.png")
        compose.onNodeWithContentDescription("Guardar la intención (sin las frases que fallan)").performClick()
        assertEquals(listOf("me dices la horita"), recovery.savedValid)
        compose.onNodeWithText("Guardada en las reglas (2 frases) en Descargas/model/learned_intents.lucia").assertExists()
        compose.onNodeWithContentDescription("Guardar la intención (sin las frases que fallan)").assertDoesNotExist()
    }

    @Test fun withoutAKeyTheChatSaysWhereToAddIt() {
        val state = AssistantState(Brain(FakeHands()))
        state.recovery = Recoveries(key = false).apply { answer = { Recovery.Failed(RecoveryFailure.NO_KEY) } }
        state.send("tralalá la tetera verde", byVoice = false)
        compose.setContent { HubTheme { AssistantScreen(state) } }
        compose.onNodeWithContentDescription("Acciones del mensaje").performClick()       // also on the person's words
        compose.onNodeWithText("Regenerar con DeepSeek").performClick()
        compose.onNodeWithText("Falta la clave de DeepSeek. Añádela en Ajustes › Modelos y API.").assertExists()
        assertEquals(1, state.turns.size)                                                  // the chat itself is untouched
    }

    @Test fun whenDeepSeekCantTheLocalModelAnswersAndTheReasonIsShown() {
        val state = AssistantState(Brain(FakeHands()))
        val recovery = Recoveries().apply {
            answer = { said ->
                if ("cohetes" in said) Recovery.Failed(RecoveryFailure.BALANCE, noLocal = true)
                else if ("tetera" in said) Recovery.Failed(RecoveryFailure.NO_MATCH, reason = "Ruido de micrófono")
                else Recovery.Found(time.copy(said = said, by = Classifier("qwen2.5-0.5b", RecoveryFailure.BALANCE)))
            }
        }
        state.recovery = recovery
        state.send("me dices la horita", byVoice = false)
        compose.setContent { HubTheme { AssistantScreen(state) } }
        compose.onNodeWithContentDescription("Acciones de la respuesta").performClick()
        compose.onNodeWithText("Regenerar con DeepSeek").performClick()
        compose.onNodeWithText("Modelo local qwen2.5-0.5b · intención encontrada").assertExists()
        compose.onNodeWithText("DeepSeek sin saldo o sin tokens: respondió el modelo local «qwen2.5-0.5b».", substring = true).assertExists()
        compose.onNodeWithText("Guardar en reglas").assertExists()                         // still saved in Descargas/model/
        compose.onRoot().captureRoboImage("build/screenshots/chat-local-fallback.png")
        state.send("lanza los cohetes", byVoice = false)
        compose.onAllNodesWithContentDescription("Acciones de la respuesta").onLast().performClick()
        compose.onNodeWithText("Regenerar con DeepSeek").performClick()
        compose.onNodeWithText("Descarga un modelo local", substring = true).assertExists()
        compose.onNodeWithText("Usar modelo local").performClick()
        assertEquals(AssistantPage.SETTINGS, state.page)                                   // Configuración › Modelos y Voz, to download or choose one
        assertEquals(SettingsSection.MODELS, state.settingsSection)
        compose.runOnIdle { state.page = AssistantPage.CHAT }
        state.send("tralalá la tetera", byVoice = false)
        compose.onAllNodesWithContentDescription("Acciones de la respuesta").onLast().performClick()
        compose.onNodeWithText("Regenerar con DeepSeek").performClick()
        compose.onNodeWithText("Motivo: Ruido de micrófono").assertExists()
    }

    @Test fun notRecognizedInIntentRecognition() {
        val log = Log().apply {
            add("ponme algo pa' bailar", MissReason.MODEL_NO_ORDER)
            add("me dices la horita", MissReason.NO_MATCH)
            add("Me dices la horita", MissReason.NO_MATCH)
            add("lanza los cohetes", MissReason.MODEL_ERROR)
        }
        val recovery = Recoveries().apply {
            answer = { said -> if (IntentDataset.key(said) == "me dices la horita") Recovery.Found(time.copy(said = said)) else Recovery.Failed(RecoveryFailure.NO_MATCH) }
        }
        compose.setContent { HubTheme { RsScreen(Interpreter.FEELINGS, missed = log, recovery = recovery) { true } } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("No reconocidas / Pendientes"))
        compose.onNodeWithText("No reconocidas / Pendientes").performClick()                // its own page from the grouped list
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("2 veces", substring = true))
        compose.onNodeWithText("2 veces", substring = true).assertExists()                 // no duplicates, counted
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Analizar todo con DeepSeek"))
        compose.onRoot().captureRoboImage("build/screenshots/rs-no-reconocidas.png")
        compose.onNodeWithText("Analizar todo con DeepSeek").performClick()
        assertEquals(listOf(listOf("lanza los cohetes", "Me dices la horita", "ponme algo pa' bailar")), recovery.asked)
        // «Refuerzo humano»: the proposal's chips are confirmed with a tap and «Aprobar y guardar» keeps them.
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Aprobar y guardar"))
        compose.onNodeWithText("Guardar en reglas").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/screenshots/rs-no-reconocidas-deepseek.png")
        compose.onNodeWithText("✓ qué horas son ya").performClick()                      // left out by the person
        compose.onNodeWithText("qué horas son ya").assertExists()
        compose.onNodeWithText("Aprobar y guardar").performClick()
        assertEquals(listOf(Triple("Me dices la horita", "lucia.time_now", listOf("dime la hora porfa"))), recovery.approved)
        compose.onAllNodesWithText("Regla aprendida por refuerzo humano").onFirst().assertExists()
        compose.onAllNodesWithText("Eliminar")[0].performClick()
        assertEquals(listOf("Me dices la horita", "ponme algo pa' bailar"), log.items.map { it.said })
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("ninguna acción", substring = true))   // its card's buttons on screen
        compose.onAllNodesWithText("Enviar a DeepSeek").onLast().performScrollTo().performClick()
        assertEquals(listOf("ponme algo pa' bailar"), recovery.asked.last())
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("ninguna acción", substring = true))
    }

    /** Tapping a card opens the chooser in Spanish; the chosen tool is learned without asking DeepSeek. */
    @Test fun aTapOnAPendingCardAssignsATool() {
        val log = Log().apply { add("apagar la pantalla", MissReason.NO_MATCH) }
        val recovery = Recoveries()
        compose.setContent { HubTheme { MissedCard(log.items.single(), log, recovery) } }
        compose.onNodeWithText("«apagar la pantalla»").performClick()
        compose.onNodeWithText("¿Qué hace «apagar la pantalla»?").assertExists()
        compose.onAllNodesWithText("Sistema").onFirst().assertExists()                  // the app chip and its heading
        compose.onAllNodesWithText("Calculadora").onFirst().performScrollTo().performClick()                              // only that app's tools
        compose.onNodeWithText("Apaga la pantalla").assertDoesNotExist()
        compose.onAllNodesWithText("Sistema").onFirst().performScrollTo().performClick()
        compose.onRoot().captureRoboImage("build/screenshots/rs-no-reconocidas-asignar.png")
        compose.onNodeWithText("Apaga la pantalla").performScrollTo().performClick()
        assertEquals(listOf(Triple("apagar la pantalla", "lucia.screen_off", emptyList<String>())), recovery.approved)
        assertTrue(recovery.asked.isEmpty())                                               // no tokens spent
        compose.onNodeWithText("Regla aprendida por refuerzo humano").assertExists()
    }

    private class Data : DatasetControls {
        override val dataset = IntentDataset.EMPTY
        override val where = "Descargas/model/"
        override val expanding: String? = null
        override val note: DatasetNote? = null
        override var hasKey by mutableStateOf(false)
        val keys = mutableListOf<String>()
        override fun expand(group: String, asks: List<DatasetAsk>) = Unit
        override fun expandAll(groups: List<Pair<String, List<DatasetAsk>>>) = Unit
        override fun import(uri: android.net.Uri) = Unit
        override fun remove(phrase: DatasetPhrase) = Unit
        override fun saveKey(key: String) = (key.length >= 16).also { if (it) { keys += key; hasKey = true } }
        override fun forgetKey() { hasKey = false }
    }

    @Test fun theDeepSeekKeyIsAMaskedFieldInSettings() {
        val state = AssistantState(Brain(FakeHands()))
        val data = Data()
        state.dataset = data
        state.openSettings(SettingsSection.API)                                      // Configuración › API externa y límites
        compose.setContent { HubTheme { SettingsScreen(state, AssistantActions()) } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Modelos y API"))
        compose.onNodeWithText("Clave de API de DeepSeek: Sin clave").assertExists()
        compose.onNodeWithText("Clave (sk-…)").performTextInput("corta")
        compose.onNodeWithText("Guardar").performScrollTo().performClick()
        compose.onNodeWithText("Eso no parece una clave de API.").assertExists()
        compose.onNodeWithText("Clave (sk-…)").performTextInput("sk-0123456789abcdef")
        compose.onNodeWithText("Guardar").performScrollTo().performClick()
        assertEquals(listOf("cortask-0123456789abcdef"), data.keys)
        compose.onNodeWithText("Clave de API de DeepSeek: Guardada y cifrada con el Keystore ••••••••").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/settings-deepseek-key.png")
        compose.onNodeWithText("Borrar clave").performScrollTo().performClick()
        assertTrue(!data.hasKey)
    }
}
