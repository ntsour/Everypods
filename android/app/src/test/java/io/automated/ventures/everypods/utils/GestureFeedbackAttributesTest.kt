package io.automated.ventures.everypods.utils

import android.media.AudioAttributes
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GestureFeedbackAttributesTest {
    @Test
    fun `tones are not forced onto the phone speaker`() {
        val attributes = GestureFeedback.toneAttributes()

        assertEquals(0, attributes.flags and AudioAttributes.FLAG_AUDIBILITY_ENFORCED)
        assertEquals(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY, attributes.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SONIFICATION, attributes.contentType)
    }
}
