package io.automated.ventures.everypods.utils

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ConcurrentCopyTest {
    /** The last element is removed right after its size was read. */
    private class JustEmptied : java.util.AbstractCollection<String>() {
        override val size = 1
        override fun iterator() = mutableListOf<String>().iterator()
    }

    @Test fun `survives the last element being removed during the copy`() {
        assertThrows(NoSuchElementException::class.java) { (JustEmptied() as Collection<String>).toList() }
        assertEquals(emptyList<String>(), JustEmptied().concurrentCopy())
    }

    @Test fun `the copy does not follow later changes`() {
        val map = ConcurrentHashMap(mapOf("a" to 1))
        val set = CopyOnWriteArraySet(listOf("x", "y"))
        val values = map.values.concurrentCopy()
        val items = set.concurrentCopy()
        map.clear()
        set.clear()
        assertEquals(listOf(1), values)
        assertEquals(listOf("x", "y"), items)
    }
}
