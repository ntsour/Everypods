package io.automated.ventures.everypods.utils

import io.automated.ventures.everypods.utils.LeftAfterHold.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class LeftAfterHoldTest {
    @Test fun `pop-up waits for a connect that is still running`() {
        assertEquals(Step.WAIT, LeftAfterHold.next(5_000, null, connecting = true, told = false))
        assertEquals(Step.TELL, LeftAfterHold.next(5_000, null, connecting = false, told = false))
        assertEquals(Step.TELL, LeftAfterHold.next(12_000, null, connecting = true, told = false))
    }

    @Test fun `playback goes on once they stay, also while the pop-up shows`() {
        assertEquals(Step.WAIT, LeftAfterHold.next(7_000, 250, connecting = false, told = false))
        assertEquals(Step.RESUME, LeftAfterHold.next(8_000, 1_000, connecting = false, told = false))
        assertEquals(Step.RESUME, LeftAfterHold.next(14_000, 1_000, connecting = false, told = true))
    }

    @Test fun `pop-up shows once and the watch ends`() {
        assertEquals(Step.WAIT, LeftAfterHold.next(13_000, null, connecting = false, told = true))
        assertEquals(Step.STOP, LeftAfterHold.next(20_000, null, connecting = false, told = true))
    }
}
