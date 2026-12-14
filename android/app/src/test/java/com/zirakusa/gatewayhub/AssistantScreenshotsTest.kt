package com.zirakusa.gatewayhub

import android.content.Context
import android.content.ClipboardManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.assistant.AssistantActions
import com.zirakusa.gatewayhub.assistant.AssistantPage
import com.zirakusa.gatewayhub.assistant.SettingsSection
import com.zirakusa.gatewayhub.assistant.AssistantScreen
import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.ui.HubTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The assistant before the first order, with the light running through the brain, and after a few orders. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class AssistantScreenshotsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun assistant() {
        val hands = FakeHands()
        val state = AssistantState(Brain(hands))
        compose.setContent { HubTheme { AssistantScreen(state) } }
        compose.onNodeWithText("Reproduce música").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/assistant-empty.png")
        compose.onNodeWithText("Reproduce música").performClick()                      // an example sends itself
        assertEquals(listOf("music *"), hands.done)
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(700)
        compose.onRoot().captureRoboImage("build/screenshots/assistant-running.png")
        compose.mainClock.autoAdvance = true
        state.send("qué tiempo hace", byVoice = true)
        state.send("abre spotify", byVoice = false)
        state.send("pon una alarma a las 7 y media", byVoice = true)
        compose.waitForIdle()
        compose.onNodeWithText("Alarma a las 7:30.").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/assistant-turns.png")
        // The whole brain lives in her settings («Node»): Lucía → Notas → Conteo, with «Hecho» marked apart.
        state.send("vamos a contar", byVoice = true); state.endTally()
        state.openSettings(com.zirakusa.gatewayhub.assistant.SettingsSection.INTENTS)
        compose.onNodeWithText("Node").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Hecho").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/assistant-map.png")
    }

    /**
     * Ajustes follow the chosen name (title, «Oye …» switch), the icon card says it changes the launcher icon, the voice card
     * shows the shared folder (private folder warning until one is chosen) and keeps model actions in one dropdown menu.
     */
    @Test fun settingsFollowTheNameAndKeepModelActionsInOneMenu() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        org.robolectric.shadows.ShadowBuild.setSupported64BitAbis(arrayOf("arm64-v8a"))
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main)
        val prefs = context.getSharedPreferences("settings-test", Context.MODE_PRIVATE)
        val folder = com.zirakusa.gatewayhub.assistant.local.ModelFolderAccess(context, prefs, scope, { true }) { _, _ -> }
        val models = com.zirakusa.gatewayhub.assistant.SpeechModels(context, scope, folder)
        val state = AssistantState(Brain(FakeHands()))
        state.speechModels = models
        state.name = com.zirakusa.gatewayhub.assistant.WakeName.MOCOS
        state.openSettings()
        compose.setContent { HubTheme { AssistantScreen(state) } }
        // Configuración: the featured card, one grouped list and the pill search at the bottom.
        compose.onAllNodesWithText("Configuración").onFirst().assertExists()
        listOf("Personalizar asistente", "General", "Modelos y Voz", "Reconocimiento de intenciones y Harness", "API externa y límites",
            "Almacenamiento y permisos SAF", "Seguridad y apps conectadas", "Buscar en Configuración").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onRoot().captureRoboImage("build/screenshots/settings-top.png")
        compose.onNodeWithText("Personalizar asistente").performClick()
        compose.onNodeWithText("Escuchar «Mocos»").assertDoesNotExist()                 // no «Oye Mocos» in the background
        compose.onNodeWithText("Se llama Mocos: di «Mocos» y luego la orden.").assertExists()   // one name only, no picker
        compose.onRoot().captureRoboImage("build/screenshots/settings-assistant.png")
        compose.onNodeWithContentDescription("Atrás").performClick()
        compose.onNodeWithText("General").performClick()
        compose.onNodeWithText("Icono de Arka en el lanzador").assertExists()
        compose.onNodeWithContentDescription("Atrás").performClick()
        // «Buscar en Configuración» finds a setting and opens its page.
        compose.onNodeWithContentDescription("Buscar en Configuración").performTextInput("rellen")
        compose.onNodeWithText("Rellenado").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/settings-search.png")
        compose.onNodeWithText("Rellenado").performClick()
        assertEquals(com.zirakusa.gatewayhub.assistant.SettingsSection.API, state.settingsSection)
        compose.onNodeWithContentDescription("Estado de Arka").performClick()
        compose.onNodeWithText("Motor de intenciones").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/settings-info.png")
        compose.onNodeWithText("Cerrar").performClick()
        compose.onNodeWithContentDescription("Atrás").performClick()
        compose.onNodeWithText("Modelos y Voz").performClick()
        compose.onNodeWithText(context.getString(R.string.shared_folder_internal)).performScrollTo().assertExists()
        compose.onNodeWithText(context.getString(R.string.shared_folder_label)).assertExists()
        compose.onNodeWithText("Elegir carpeta").assertExists()
        compose.onNodeWithText("Whisper Turbo Q5").assertExists()
        compose.onNodeWithText("~574 MB • Recomendado").assertExists()
        compose.onNodeWithText("Vosk").assertDoesNotExist()
        compose.onNodeWithText("Eliminar Whisper Turbo Q5").assertDoesNotExist()      // no loose actions under the chips
        compose.onNodeWithText("Gestionar modelos").performScrollTo()
        compose.onRoot().captureRoboImage("build/screenshots/settings-voice.png")
        compose.onNodeWithText("Gestionar modelos").performClick()
        if (models.supported) {
            compose.onNodeWithText("Importar modelo (.bin)").assertExists()
            compose.onNodeWithText("Añadir desde Hugging Face").assertExists()
            compose.onNodeWithText("Descargar Whisper Turbo Q5").assertExists()
            compose.onNodeWithText("574 MB").assertExists()
        }
        compose.onRoot().captureRoboImage("build/screenshots/settings-voice-menu.png")
        if (models.supported) {
            // Downloading asks first, with the size; a heavy level also warns when the phone has little memory.
            compose.onNodeWithText("Descargar Whisper Turbo Q5").performClick()
            compose.onNodeWithText("¿Descargar Whisper Turbo Q5?").assertExists()
            compose.onNodeWithText("Son 574 MB", substring = true).assertExists()
            compose.onNodeWithText("Cancelar").performClick()
            compose.onNodeWithText("Whisper Large-v3 Q5").performClick()
            compose.onNodeWithText("¿Descargar Whisper Large-v3 Q5?").assertExists()
            compose.onNodeWithText("poca memoria", substring = true).assertExists()   // Robolectric reports no RAM
            compose.onRoot().captureRoboImage("build/screenshots/settings-voice-ram.png")
            compose.onNodeWithText("Cancelar").performClick()
        }
    }

    @Test fun copyAnOrderByHoldingItAndCopyAReplyFromItsActions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val state = AssistantState(Brain(FakeHands()))
        state.send("calcula dos más dos", byVoice = false)
        compose.setContent { HubTheme { AssistantScreen(state) } }
        compose.onNodeWithText("calcula dos más dos").performTouchInput { longClick() }
        compose.onNodeWithText("Copiar").performClick()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        assertEquals("calcula dos más dos", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        compose.onNodeWithContentDescription("Acciones de la respuesta").performClick()
        compose.onNodeWithText("Copiar").performClick()
        val expected = com.zirakusa.gatewayhub.assistant.Talk.text(requireNotNull(state.last).reply, context.resources)
        assertEquals(expected, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        compose.onNodeWithContentDescription("Más opciones").performClick()
        compose.onNodeWithText("Guardar chat").assertExists()
    }

    /**
     * Each message has its popover (holding it or its «⋯»): the person's words offer Copiar, Reenviar / Reintentar and
     * Editar; her answer offers Copiar, Regenerar, Leer en voz alta and Ver origen / regla. The top bar keeps just
     * «Acciones rápidas» (Nuevo chat, Regenerar último turno) and «Más opciones». Choosing closes the popover.
     */
    @Test fun messagePopoversAndTheQuickActionsInTheTopBar() {
        val state = AssistantState(Brain(FakeHands()))
        val read = mutableListOf<com.zirakusa.gatewayhub.assistant.Reply>()
        state.readAloud = { read += it }
        state.send("qué hora es", byVoice = false)
        compose.setContent { HubTheme { AssistantScreen(state) } }
        compose.onNodeWithContentDescription("Acciones del mensaje").performClick()
        listOf("Copiar", "Reenviar / Reintentar", "Editar").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onRoot().captureRoboImage("build/screenshots/chat-user-popover.png")
        compose.onNodeWithText("Editar").performClick()
        compose.onNodeWithText("Reenviar / Reintentar").assertDoesNotExist()           // chosen: closed
        assertEquals("qué hora es", state.typed)

        compose.onNodeWithContentDescription("Acciones de la respuesta").performClick()
        listOf("Copiar", "Regenerar", "Leer en voz alta", "Ver origen / regla").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onRoot().captureRoboImage("build/screenshots/chat-reply-popover.png")
        compose.onNodeWithText("Leer en voz alta").performClick()
        assertEquals(listOf(requireNotNull(state.last).reply), read)
        compose.onNodeWithContentDescription("Acciones de la respuesta").performClick()
        compose.onNodeWithText("Ver origen / regla").performClick()
        compose.onNodeWithText("Regla de Mocos").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-origin.png")
        compose.onNodeWithText("Regla de Mocos").performTouchInput { longClick() }   // still open until a tap outside
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithText("Regla de Mocos").assertDoesNotExist()

        compose.onNodeWithContentDescription("Acciones rápidas").performClick()
        compose.onNodeWithText("Regenerar último turno").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-quick-popover.png")
        compose.onAllNodesWithText("Nuevo chat").filterToOne(androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isPopup())).performClick()
        compose.waitForIdle()
        assertEquals(0, state.turns.size)
        compose.onNodeWithText("Reproduce música").assertExists()                     // «Prueba con:» chips again
    }

    @Test fun mcpOpensFromSettingsWithoutConnectingAndKeepsTheConversation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val state = AssistantState(Brain(FakeHands()))
        var externalRequests = 0
        compose.setContent {
            HubTheme { AssistantScreen(state, AssistantActions(manageHub = { externalRequests++ })) }
        }
        compose.onNodeWithText("Reproduce música").performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.assistant_menu)).performClick()
        compose.onNodeWithContentDescription("Configuración").performClick()                  // the gear at the bottom
        // One way in each: the apps and the ports live only inside «Seguridad y apps conectadas».
        compose.onNodeWithText(context.getString(R.string.drawer_apps)).assertDoesNotExist()
        compose.onNodeWithText("Puertos y accesos").assertDoesNotExist()
        compose.onNodeWithText("Carpeta de modelos").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/screenshots/settings-home.png")
        compose.onNodeWithText(context.getString(R.string.cfg_security)).performScrollTo().performClick()
        compose.onNodeWithText("Apps del ecosistema (IPC)").performClick()
        compose.onNodeWithText(context.getString(R.string.scanner_none_title)).assertExists()
        assertEquals(0, externalRequests)

        compose.onNodeWithText(context.getString(R.string.phone_mcp_connect_external)).performClick()
        assertEquals(1, externalRequests)
        compose.onNodeWithContentDescription("Atrás").performClick()                         // ← to Seguridad y apps conectadas
        assertEquals(AssistantPage.SETTINGS, state.page); assertEquals(SettingsSection.SECURITY, state.settingsSection)
        // Seguridad › Puertos y accesos.
        compose.onNodeWithText("Puertos y accesos").performScrollTo().performClick()
        assertEquals(SettingsSection.PORTS, state.settingsSection)
        compose.onNodeWithText("Puertos abiertos").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/settings-ports.png")
        compose.onNodeWithContentDescription("Atrás").performClick()
        compose.onNodeWithContentDescription("Atrás").performClick()                         // back to the chat, same conversation
        compose.onNodeWithText("Reproduce música").assertExists()
        assertEquals(1, state.turns.size)
    }

    /** «Vamos a contar» turns the screen into the count; − and + fix a line; the total is big enough to read from afar. */
    @Test fun counting() {
        val state = AssistantState(Brain(FakeHands()))
        compose.setContent { HubTheme { AssistantScreen(state) } }
        compose.onNodeWithText("Vamos a contar").performScrollTo().performClick()   // the suggestion grid runs below the fold
        compose.onNodeWithText("Guardar en Notas").assertExists()
        listOf("toma corriente toma corriente toma corriente", "tomacorriente", "interruptor simple", "cinco focos", "interruptor de tres vías")
            .forEach { state.hearTally(it) }
        state.tallyListening = true
        compose.waitForIdle()
        compose.onNodeWithText("11").assertExists()
        compose.onNodeWithContentDescription("Quitar uno a Foco").performClick()
        compose.onNodeWithText("10").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/assistant-count.png")
    }
}
