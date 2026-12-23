package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.ui.Connectivity
import com.zirakusa.gatewayhub.ui.LoadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure rules of «Estados y errores» in Arka: which state a load is in and when it is online. */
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

    @Test fun onlineNeedsInternetAndNoBlock() {
        assertTrue(Connectivity.online(hasInternet = true))
        assertFalse(Connectivity.online(hasInternet = false))
        assertFalse(Connectivity.online(hasInternet = true, blocked = true))
    }

}
