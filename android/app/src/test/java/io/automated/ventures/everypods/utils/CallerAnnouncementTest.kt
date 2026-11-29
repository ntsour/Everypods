package io.automated.ventures.everypods.utils

import android.app.Notification
import io.automated.ventures.everypods.utils.CallerAnnouncement.CallInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallerAnnouncementTest {

    private fun info(
        callType: Int? = null,
        category: String? = null,
        fullScreen: Boolean = false,
        answer: Boolean = false,
        person: CharSequence? = null,
        title: CharSequence? = null,
        conversation: CharSequence? = null,
    ) = CallInfo(callType, category, fullScreen, answer, person, title, conversation)

    @Test
    fun `call type incoming is incoming`() {
        assertTrue(CallerAnnouncement.isIncomingCall(info(callType = Notification.CallStyle.CALL_TYPE_INCOMING)))
    }

    @Test
    fun `call type ongoing and screening are not incoming`() {
        assertFalse(CallerAnnouncement.isIncomingCall(info(callType = Notification.CallStyle.CALL_TYPE_ONGOING)))
        assertFalse(CallerAnnouncement.isIncomingCall(info(callType = Notification.CallStyle.CALL_TYPE_SCREENING)))
    }

    @Test
    fun `call type wins over category fallback`() {
        assertFalse(
            CallerAnnouncement.isIncomingCall(
                info(callType = Notification.CallStyle.CALL_TYPE_ONGOING, category = Notification.CATEGORY_CALL, fullScreen = true)
            )
        )
    }

    @Test
    fun `category call needs full screen or answer intent`() {
        assertTrue(CallerAnnouncement.isIncomingCall(info(category = Notification.CATEGORY_CALL, fullScreen = true)))
        assertTrue(CallerAnnouncement.isIncomingCall(info(category = Notification.CATEGORY_CALL, answer = true)))
        assertFalse(CallerAnnouncement.isIncomingCall(info(category = Notification.CATEGORY_CALL)))
        assertFalse(CallerAnnouncement.isIncomingCall(info(category = Notification.CATEGORY_MESSAGE, fullScreen = true)))
        assertFalse(CallerAnnouncement.isIncomingCall(info(fullScreen = true, answer = true)))
    }

    @Test
    fun `caller extraction priority`() {
        assertEquals("Ann", CallerAnnouncement.extractCaller(info(person = " Ann ", title = "T", conversation = "C")))
        assertEquals("T", CallerAnnouncement.extractCaller(info(person = "  ", title = "T", conversation = "C")))
        assertEquals("C", CallerAnnouncement.extractCaller(info(title = "", conversation = "C")))
    }

    @Test
    fun `blank caller is null`() {
        assertNull(CallerAnnouncement.extractCaller(info()))
        assertNull(CallerAnnouncement.extractCaller(info(person = " ", title = "\n", conversation = "")))
    }

    @Test
    fun `phone numbers are spoken digit by digit`() {
        assertEquals("+1 5 5 5 0 1 0 0 1 2 3", CallerAnnouncement.formatForSpeech("+1 (555) 010-0123"))
        assertEquals("2 1 0 1 2 3 4 5 6 7", CallerAnnouncement.formatForSpeech("210.123.4567"))
    }

    @Test
    fun `names and short numbers are unchanged`() {
        assertEquals("John Smith", CallerAnnouncement.formatForSpeech("John Smith"))
        assertEquals("Room 101", CallerAnnouncement.formatForSpeech("Room 101"))
        assertEquals("12", CallerAnnouncement.formatForSpeech("12"))
        assertFalse(CallerAnnouncement.looksLikePhoneNumber("+-()"))
    }

    @Test
    fun `phone app detection`() {
        assertTrue(CallerAnnouncement.isPhoneApp("com.google.android.dialer", null))
        assertTrue(CallerAnnouncement.isPhoneApp("com.vendor.dialer", "com.vendor.dialer"))
        assertFalse(CallerAnnouncement.isPhoneApp("com.whatsapp", "com.google.android.dialer"))
    }
}
