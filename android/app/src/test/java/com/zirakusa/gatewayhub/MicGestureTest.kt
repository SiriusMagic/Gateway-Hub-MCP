package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.MicGesture
import com.zirakusa.gatewayhub.assistant.MicGesture.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class MicGestureTest {
    private val gesture = MicGesture(holdMs = 350)

    @Test fun holdingStartsAndLiftingAfterTheHoldSends() {
        assertEquals(Action.START, gesture.down(0, listening = false))
        assertEquals(Action.FINISH, gesture.up(1_000))
    }

    @Test fun aQuickTapStartsAndKeepsListeningUntilTheNextTap() {
        assertEquals(Action.START, gesture.down(0, listening = false))
        assertEquals(Action.NONE, gesture.up(120))                   // quick lift: latched
        assertEquals(Action.FINISH, gesture.down(5_000, listening = true))  // second tap sends
        assertEquals(Action.NONE, gesture.up(5_100))                 // its lift does nothing
    }

    @Test fun aTapWhileListeningSendsEvenIfNotStartedByTheTap() {
        assertEquals(Action.FINISH, gesture.down(0, listening = true))
        assertEquals(Action.NONE, gesture.up(80))
    }

    @Test fun afterASilenceCutANewPressStartsAgain() {
        assertEquals(Action.START, gesture.down(0, listening = false))
        assertEquals(Action.NONE, gesture.up(100))                   // latched
        // Silence cut Arka's listening meanwhile: the next press starts a new recording.
        assertEquals(Action.START, gesture.down(9_000, listening = false))
        assertEquals(Action.FINISH, gesture.up(9_800))
    }

    @Test fun liftingWithoutAPressDoesNothing() {
        assertEquals(Action.NONE, gesture.up(10))
    }

    @Test fun holdThresholdIsExact() {
        assertEquals(Action.START, gesture.down(0, listening = false))
        assertEquals(Action.FINISH, gesture.up(350))
    }
}
