package io.automated.ventures.everypods.bluetooth

import io.automated.ventures.everypods.bluetooth.ProximityTargeting.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ProximityTargetingTest {
    // Bluetooth Core Specification, Vol 3, Part H, Appendix D.7: IRK
    // ec0234a3 57c8ad05 341010a6 0a397d9b, prand 708194, hash 0dfbaa. Keys are stored
    // least significant byte first, as the AirPods send them.
    private val key = "9b7d390aa610103405adc857a33402ec".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val identity = AirPodsIdentity.fromStoredKey(Base64.getEncoder().encodeToString(key))!!

    @Test
    fun recognizesAnAddressMadeWithOurKey() = assertTrue(identity.matches("70:81:94:0D:FB:AA"))

    @Test
    fun rejectsOtherAddresses() {
        assertFalse(identity.matches("70:81:94:0D:FB:AB"))
        assertFalse(identity.matches("71:81:94:0D:FB:AA"))
        assertFalse(identity.matches("unknown"))
    }

    @Test
    fun anUnusableKeyIsNoIdentity() {
        assertNull(AirPodsIdentity.fromStoredKey(null))
        assertNull(AirPodsIdentity.fromStoredKey("not base64!"))
        assertNull(AirPodsIdentity.fromStoredKey(Base64.getEncoder().encodeToString(ByteArray(8))))
        assertNotNull(AirPodsIdentity.fromStoredKey(Base64.getEncoder().encodeToString(ByteArray(16))))
    }

    @Test
    fun followsTheStrongestOfOurSignals() =
        assertEquals("b", ProximityTargeting.chooseOwn(listOf(Candidate("a", 40, 1_000), Candidate("b", 60, 1_000)), null, 1_000))

    @Test
    fun staysOnTheCurrentSignalWhileItIsHeard() =
        assertEquals("a", ProximityTargeting.chooseOwn(listOf(Candidate("a", 40, 1_000), Candidate("b", 60, 5_000)), "a", 5_000))

    @Test
    fun movesToTheNewAddressWhenTheOldOneGoesQuiet() =
        assertEquals("b", ProximityTargeting.chooseOwn(listOf(Candidate("a", 90, 1_000), Candidate("b", 30, 9_000)), "a", 9_000))

    @Test
    fun keepsTheLatestSignalWhenAllAreQuiet() =
        assertEquals("b", ProximityTargeting.chooseOwn(listOf(Candidate("a", 90, 1_000), Candidate("b", 30, 2_000)), "a", 20_000))

    @Test
    fun hasNoTargetWithoutOurSignal() = assertNull(ProximityTargeting.chooseOwn(emptyList(), "a", 1_000))
}
