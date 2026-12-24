package io.automated.ventures.everypods.utils

import io.automated.ventures.everypods.utils.OwnMicMute.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnMicMuteTest {
    private val mute = OwnMicMute()

    @Test fun `a call that ends muted by EveryPods is unmuted once`() {
        mute.onSet(muted = true, alreadyMuted = false)
        assertEquals(Decision.UNMUTE, mute.onCallEnded(stillInCall = false, micMuted = true))
        assertEquals(Decision.NOTHING, mute.onCallEnded(stillInCall = false, micMuted = true))
    }

    @Test fun `never unmutes while a call is still going on`() {
        mute.onSet(muted = true, alreadyMuted = false)
        assertEquals(Decision.WAIT, mute.onCallEnded(stillInCall = true, micMuted = true))
        assertTrue(mute.isOwned())
        assertEquals(Decision.UNMUTE, mute.onCallEnded(stillInCall = false, micMuted = true))
    }

    @Test fun `a mute set by something else is left alone`() {
        assertEquals(Decision.NOTHING, mute.onCallEnded(stillInCall = false, micMuted = true))
        mute.onSet(muted = true, alreadyMuted = true)
        assertEquals(Decision.NOTHING, mute.onCallEnded(stillInCall = false, micMuted = true))
    }

    @Test fun `muting again keeps the ownership`() {
        mute.onSet(muted = true, alreadyMuted = false)
        mute.onSet(muted = true, alreadyMuted = true)
        assertEquals(Decision.UNMUTE, mute.onCallEnded(stillInCall = false, micMuted = true))
    }

    @Test fun `nothing to do after the user unmuted`() {
        mute.onSet(muted = true, alreadyMuted = false)
        mute.onSet(muted = false, alreadyMuted = true)
        assertFalse(mute.isOwned())
        assertEquals(Decision.NOTHING, mute.onCallEnded(stillInCall = false, micMuted = false))
    }

    @Test fun `gives the ownership up when the system already unmuted`() {
        mute.onSet(muted = true, alreadyMuted = false)
        assertEquals(Decision.NOTHING, mute.onCallEnded(stillInCall = false, micMuted = false))
        assertEquals(Decision.NOTHING, mute.onCallEnded(stillInCall = false, micMuted = true))
    }
}
