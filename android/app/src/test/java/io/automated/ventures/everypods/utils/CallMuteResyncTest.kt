package io.automated.ventures.everypods.utils

import io.automated.ventures.everypods.utils.CallMuteResync.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

class CallMuteResyncTest {
    private fun decide(
        commanded: Boolean = true,
        latest: Boolean = true,
        app: Boolean? = false,
        os: Boolean = true,
        attempt: Int = 0,
    ) = CallMuteResync.decide(commanded, latest, app, os, attempt, 2)

    @Test
    fun newerToggleOwnsTheState() {
        assertEquals(Decision.DONE, decide(latest = false))
    }

    @Test
    fun osMuteChangedElsewhereIsNotFought() {
        assertEquals(Decision.DONE, decide(os = false))
    }

    @Test
    fun unknownAppStateIsDone() {
        assertEquals(Decision.DONE, decide(app = null))
    }

    @Test
    fun matchingAppStateIsDone() {
        assertEquals(Decision.DONE, decide(app = true))
    }

    @Test
    fun mismatchResendsUntilMaxAttempts() {
        assertEquals(Decision.RESEND, decide(attempt = 0))
        assertEquals(Decision.RESEND, decide(attempt = 1))
        assertEquals(Decision.GIVE_UP, decide(attempt = 2))
    }

    @Test
    fun worksForUnmuteCommand() {
        assertEquals(Decision.RESEND, decide(commanded = false, app = true, os = false))
    }
}
