package com.zirakusa.gatewayhub

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.ui.EmptyState
import com.zirakusa.gatewayhub.ui.FieldError
import com.zirakusa.gatewayhub.ui.HubTheme
import com.zirakusa.gatewayhub.ui.OfflineBanner
import com.zirakusa.gatewayhub.ui.SkeletonList
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** «Estados y errores» as the owner sees them in Arka; images in build/screenshots/estado-*.png. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class StatesScreenTest {
    @get:Rule val compose = createComposeRule()
    private fun show(content: @Composable () -> Unit) = compose.setContent { HubTheme { content() } }

    @Test fun emptySaysWhatToDoAndItsButtonWorks() {
        var added = 0
        show { EmptyState(Icons.Outlined.Inbox, "Nada aquí", "Toca «Actualizar».", actionLabel = "Actualizar") { added++ } }
        compose.onNodeWithText("Nada aquí").assertIsDisplayed()
        compose.onNodeWithText("Actualizar").performClick()
        assertEquals(1, added)
    }

    @Test fun theSharedPiecesShowWhatTheySay() {
        compose.mainClock.autoAdvance = false
        show { Column {
            OfflineBanner(offline = true)
            SkeletonList(rows = 2)
            FieldError("Escribe un nombre")
        } }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Sin conexión", substring = true).assertExists()
        compose.onNodeWithContentDescription("Cargando").assertExists()
        compose.onNodeWithText("Escribe un nombre").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/estado-piezas.png")
    }
}
