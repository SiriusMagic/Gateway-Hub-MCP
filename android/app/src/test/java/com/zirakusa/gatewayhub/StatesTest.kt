package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.GosbiCommand
import com.zirakusa.gatewayhub.data.FieldChecks
import com.zirakusa.gatewayhub.ui.Connectivity
import com.zirakusa.gatewayhub.ui.LoadState
import com.zirakusa.gatewayhub.ui.hubLoad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure rules of «Estados y errores» in Arka: which state a load is in, when it is online and the fields' checks. */
class StatesTest {
    @Test fun anEmptyListIsEmptyAFullOneIsReadyAndNullIsStillLoading() {
        assertEquals(LoadState.Empty, LoadState.of(emptyList<String>()))
        assertEquals(LoadState.Ready(listOf("a")), LoadState.of(listOf("a")))
        assertEquals(LoadState.Loading, LoadState.pending<String>(null))
        assertEquals(LoadState.Empty, LoadState.pending(emptyList<String>()))
        assertEquals(LoadState.Ready(listOf(1)), LoadState.pending(listOf(1)))
    }

    @Test fun aFailedLoadKeepsItsReasonForThePerson() {
        assertEquals(LoadState.Failed("Sin red"), LoadState.of(Result.failure<List<Int>>(IllegalStateException("x"))) { "Sin red" })
        assertEquals(LoadState.Failed(null), LoadState.of(Result.failure<List<Int>>(IllegalStateException())))
        assertEquals(LoadState.Empty, LoadState.of(Result.success(emptyList<Int>())))
    }

    @Test fun theHubTabsWaitThenSayWhyTheyFailed() {
        assertEquals(LoadState.Loading, hubLoad(null, loading = true, error = null))
        assertEquals(LoadState.Failed("Conéctate de nuevo."), hubLoad(null, loading = false, error = "Conéctate de nuevo."))
        assertEquals(LoadState.Failed(null), hubLoad(null, loading = false, error = null))
    }

    @Test fun onlineNeedsInternetAndNoBlock() {
        assertTrue(Connectivity.online(hasInternet = true))
        assertFalse(Connectivity.online(hasInternet = false))
        assertFalse(Connectivity.online(hasInternet = true, blocked = true))
    }

    @Test fun aNewLinkNeedsANameAndAnApp() {
        assertEquals(FieldChecks.Problem.NAME_EMPTY, FieldChecks.agentName(""))
        assertEquals(FieldChecks.Problem.NAME_EMPTY, FieldChecks.agentName("   "))
        assertNull(FieldChecks.agentName("Claude"))
        assertEquals(FieldChecks.Problem.NO_APPS, FieldChecks.agentApps(emptySet()))
        assertNull(FieldChecks.agentApps(listOf("notes_")))
    }

    @Test fun theLoginPasteSaysWhatIsWrongBeforeGoingToTheHub() {
        val default = "https://hub.example"
        val owner = "hub_" + "a".repeat(30)
        assertNull(FieldChecks.access("", default))
        assertNull(FieldChecks.access(owner, default))
        assertNull(FieldChecks.access("https://hub.example#$owner", default))
        // An agent's link, a Stone token or an http:// address: said under the field, in Spanish.
        assertTrue(FieldChecks.access("gw_" + "b".repeat(30), default)!!.contains("agente"))
        assertTrue(FieldChecks.access("stn_" + "c".repeat(12), default)!!.contains("Stone"))
        assertNotNull(FieldChecks.access("http://hub.example#$owner", default))
        assertNotNull(FieldChecks.access("corto", default))
    }

    @Test fun aGosbiCommandIsAnActionAndKeyValuePairs() {
        assertTrue(GosbiCommand.valid(""))
        assertTrue(GosbiCommand.valid("toggle"))
        assertTrue(GosbiCommand.valid("play query=bohemian rhapsody"))
        assertTrue(GosbiCommand.valid("play song_id=local:/some/uri"))
        assertTrue(GosbiCommand.valid("  next  "))
        // A word after the action without «=» used to be dropped without a word.
        assertFalse(GosbiCommand.valid("play bohemian rhapsody"))
        assertFalse(GosbiCommand.valid("play query="))
        assertFalse(GosbiCommand.valid("pla-y"))
    }
}
