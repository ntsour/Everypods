package io.automated.ventures.everypods.utils.peer

import io.automated.ventures.everypods.utils.peer.PeerBondMemory.Change
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerBondMemoryTest {
    private val values = mutableMapOf<String, String>()
    private fun memory() = PeerBondMemory(object : PeerBondMemory.Store {
        override fun get(key: String) = values[key]
        override fun put(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
    })

    @Test fun `a lost pairing is reported once, with its name, also after a restart`() {
        assertEquals(Change.NONE, memory().bonded("aa", "Tablet"))
        assertEquals(Change.LOST, memory().notBonded("AA", linkedBefore = false))
        assertEquals("Tablet", memory().name("aa"))
        assertTrue(memory().isLost("aa"))
        assertEquals(Change.NONE, memory().notBonded("aa", linkedBefore = true))
    }

    @Test fun `pairing again ends the loss and a second loss is reported again`() {
        memory().bonded("aa", "Tablet"); memory().notBonded("aa", false)
        assertEquals(Change.RESTORED, memory().bonded("aa", null))
        assertEquals("a missing name keeps the known one", "Tablet", memory().name("aa"))
        assertFalse(memory().isLost("aa"))
        assertEquals(Change.LOST, memory().notBonded("aa", false))
    }

    @Test fun `a device that was never paired is not a loss, one that linked before is`() {
        assertEquals(Change.NONE, memory().notBonded("aa", linkedBefore = false))
        assertEquals(Change.LOST, memory().notBonded("aa", linkedBefore = true))
        assertNull(memory().name("aa"))
    }

    @Test fun `a pairing without a name still counts, and removing the peer forgets it`() {
        memory().bonded("aa", null)
        assertEquals(Change.LOST, memory().notBonded("aa", false))
        memory().forget("AA")
        assertTrue(values.isEmpty())
    }
}
