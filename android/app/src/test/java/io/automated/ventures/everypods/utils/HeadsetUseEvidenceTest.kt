package io.automated.ventures.everypods.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadsetUseEvidenceTest {
    @Test fun `playing or worn and connected is use, idle in the case and disconnected are not`() {
        listOf("Music", "Call", "Ringing", "Hanging Up").forEach {
            assertTrue(it, HeadsetUseEvidence.mayBeInUse(it, worn = false))
        }
        listOf("Idle", "Music", "Unknown", "Unknown (12)").forEach {
            assertTrue(it, HeadsetUseEvidence.mayBeInUse(it, worn = true))
        }
        assertFalse(HeadsetUseEvidence.mayBeInUse("Idle", worn = false))
        assertFalse(HeadsetUseEvidence.mayBeInUse("Disconnected", worn = true))
    }

    @Test fun `evidence lasts a minute and a newer advert replaces it`() {
        val evidence = HeadsetUseEvidence()
        assertFalse(evidence.mayBeInUse(1_000))
        evidence.observe("Idle", worn = true, observedAtMs = 1_000, linkedHere = false)
        assertTrue(evidence.mayBeInUse(1_000 + HeadsetUseEvidence.MAX_AGE_MS))
        assertFalse(evidence.mayBeInUse(1_001 + HeadsetUseEvidence.MAX_AGE_MS))
        evidence.observe("Disconnected", worn = true, observedAtMs = 2_000, linkedHere = false)
        assertFalse(evidence.mayBeInUse(2_000))
        evidence.observe("Music", worn = true, observedAtMs = 1_500, linkedHere = false)
        assertFalse("an older advert is ignored", evidence.mayBeInUse(2_000))
    }

    @Test fun `this phone's own link is not another device`() {
        val evidence = HeadsetUseEvidence()
        evidence.observe("Music", worn = true, observedAtMs = 1_000, linkedHere = true)
        assertFalse(evidence.mayBeInUse(1_000))
        evidence.observe("Music", worn = true, observedAtMs = 2_000, linkedHere = false)
        evidence.clear()
        assertFalse(evidence.mayBeInUse(2_000))
    }
}
