package io.automated.ventures.everypods.utils

import android.content.Context
import android.content.SharedPreferences
import io.mockk.*
import io.automated.ventures.everypods.data.Battery
import io.automated.ventures.everypods.data.BatteryComponent
import io.automated.ventures.everypods.data.BatteryStatus
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BatteryAlertWatcherTest {

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        prefs = AnnouncementPrefs.prefs(context)

        BatteryAlertWatcher.resetState()

        mockkObject(TtsEngine)
        mockkObject(ElevenLabsEngine)
        mockkObject(AnnouncementCoordinator)
        mockkObject(AnnouncementAudioRoute)

        every { AnnouncementAudioRoute.canAnnounceToAirPods(any()) } returns true
        every { TtsEngine.speak(any(), any(), any()) } just Runs
        every { ElevenLabsEngine.speak(any(), any(), any(), any(), any(), any(), any()) } just Runs
        every { AnnouncementCoordinator.announceSpeech(any(), any(), any()) } just Runs
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun setSystemTtsEngine() {
        prefs.edit()
            .putString(AnnouncementPrefs.KEY_TTS_ENGINE, AnnouncementPrefs.TTS_ENGINE_SYSTEM)
            .remove(AnnouncementPrefs.KEY_ELEVENLABS_API_KEY)
            .apply()
    }

    private fun setElevenLabsTtsEngine(apiKey: String = "test-api-key") {
        prefs.edit()
            .putString(AnnouncementPrefs.KEY_TTS_ENGINE, AnnouncementPrefs.TTS_ENGINE_ELEVENLABS)
            .putString(AnnouncementPrefs.KEY_ELEVENLABS_API_KEY, apiKey)
            .putString(AnnouncementPrefs.KEY_ELEVENLABS_VOICE_ID, "test-voice-id")
            .apply()
    }

    private fun setBatteryAlertsEnabled(enabled: Boolean = true, threshold: Int = 40) {
        SmartFeaturesPrefs.prefs(context).edit()
            .putBoolean(SmartFeaturesPrefs.KEY_BATTERY_ALERTS_ENABLED, enabled)
            .putInt(SmartFeaturesPrefs.KEY_BATTERY_ALERT_THRESHOLD, threshold)
            .apply()
    }

    @Test
    fun `battery alerts use the shared safety-priority coordinator`() {
        setSystemTtsEngine()
        setBatteryAlertsEnabled(threshold = 50)

        val battery = Battery(BatteryComponent.LEFT, 30, BatteryStatus.NOT_CHARGING)

        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(battery), anyBudInEar = true)

        verify { AnnouncementCoordinator.announceSpeech(any(), any(), AnnouncementCoordinator.Priority.SAFETY) }
    }

    @Test
    fun `battery alerts use the coordinator regardless of voice engine`() {
        setElevenLabsTtsEngine()
        setBatteryAlertsEnabled(threshold = 50)

        val battery = Battery(BatteryComponent.LEFT, 30, BatteryStatus.NOT_CHARGING)

        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(battery), anyBudInEar = true)

        verify { AnnouncementCoordinator.announceSpeech(any(), any(), AnnouncementCoordinator.Priority.SAFETY) }
    }

    @Test
    fun `battery alerts do not need to choose a voice engine`() {
        setElevenLabsTtsEngine(apiKey = "")
        setBatteryAlertsEnabled(threshold = 50)

        val battery = Battery(BatteryComponent.LEFT, 30, BatteryStatus.NOT_CHARGING)

        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(battery), anyBudInEar = true)

        verify { AnnouncementCoordinator.announceSpeech(any(), any(), AnnouncementCoordinator.Priority.SAFETY) }
    }

    @Test
    fun `battery alerts do not handle voice-engine fallbacks themselves`() {
        setElevenLabsTtsEngine()
        setBatteryAlertsEnabled(threshold = 50)

        val battery = Battery(BatteryComponent.LEFT, 30, BatteryStatus.NOT_CHARGING)

        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(battery), anyBudInEar = true)

        verify { AnnouncementCoordinator.announceSpeech(any(), any(), AnnouncementCoordinator.Priority.SAFETY) }
    }

    @Test
    fun `speak does not announce when battery alerts are disabled`() {
        setSystemTtsEngine()
        setBatteryAlertsEnabled(enabled = false)

        val battery = Battery(BatteryComponent.LEFT, 30, BatteryStatus.NOT_CHARGING)

        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(battery), anyBudInEar = true)

        verify(exactly = 0) { AnnouncementCoordinator.announceSpeech(any(), any(), any()) }
    }

    @Test
    fun `speak does not announce when battery is above threshold`() {
        setSystemTtsEngine()
        setBatteryAlertsEnabled(threshold = 20)

        val battery = Battery(BatteryComponent.LEFT, 80, BatteryStatus.NOT_CHARGING)

        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(battery), anyBudInEar = true)

        verify(exactly = 0) { AnnouncementCoordinator.announceSpeech(any(), any(), any()) }
    }

    @Test
    fun `battery alerts use safety priority for every language`() {
        setSystemTtsEngine()
        setBatteryAlertsEnabled(threshold = 50)
        prefs.edit().putString(AnnouncementPrefs.KEY_LANGUAGE, "es").apply()

        val battery = Battery(BatteryComponent.LEFT, 30, BatteryStatus.NOT_CHARGING)

        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(battery), anyBudInEar = true)

        verify { AnnouncementCoordinator.announceSpeech(any(), any(), AnnouncementCoordinator.Priority.SAFETY) }
    }

    @Test
    fun `speak does not repeat within MIN_ALERT_INTERVAL_MS even when level drops by another step`() {
        setSystemTtsEngine()
        setBatteryAlertsEnabled(threshold = 50)

        BatteryAlertWatcher.checkAndMaybeAlert(
            context, listOf(Battery(BatteryComponent.LEFT, 30, BatteryStatus.NOT_CHARGING)), anyBudInEar = true
        )
        BatteryAlertWatcher.checkAndMaybeAlert(
            context, listOf(Battery(BatteryComponent.LEFT, 20, BatteryStatus.NOT_CHARGING)), anyBudInEar = true
        )

        verify(exactly = 1) { AnnouncementCoordinator.announceSpeech(any(), any(), any()) }
    }

    @Test
    fun `rapid successive noisy levels below threshold produce only one alert in a burst`() {
        setSystemTtsEngine()
        setBatteryAlertsEnabled(threshold = 40)

        val jitteringLevels = listOf(9, 7, 5, 3, 9, 7, 5, 3)
        for (level in jitteringLevels) {
            BatteryAlertWatcher.checkAndMaybeAlert(
                context, listOf(Battery(BatteryComponent.LEFT, level, BatteryStatus.NOT_CHARGING)), anyBudInEar = true
            )
        }

        verify(exactly = 1) { AnnouncementCoordinator.announceSpeech(any(), any(), any()) }
    }

    @Test
    fun `alert blocked by audio route stays pending and plays once audio is routed here`() {
        setSystemTtsEngine()
        setBatteryAlertsEnabled(threshold = 40)
        val case = Battery(BatteryComponent.CASE, 19, BatteryStatus.NOT_CHARGING)

        // Another phone holds the AirPods: the speech would be dropped, so don't spend it.
        every { AnnouncementAudioRoute.canAnnounceToAirPods(any()) } returns false
        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(case), anyBudInEar = true)
        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(case), anyBudInEar = false, forceSpeakIfLow = true)
        verify(exactly = 0) { AnnouncementCoordinator.announceSpeech(any(), any(), any()) }

        // This phone takes the AirPods with the case one percent lower: alert now.
        every { AnnouncementAudioRoute.canAnnounceToAirPods(any()) } returns true
        BatteryAlertWatcher.checkAndMaybeAlert(
            context, listOf(Battery(BatteryComponent.CASE, 18, BatteryStatus.NOT_CHARGING)), anyBudInEar = true,
        )
        verify(exactly = 1) { AnnouncementCoordinator.announceSpeech(any(), any(), any()) }
    }

    @Test
    fun `reconnect at the same level within 10 minutes does not speak twice`() {
        setSystemTtsEngine()
        setBatteryAlertsEnabled(threshold = 40)
        val case = Battery(BatteryComponent.CASE, 40, BatteryStatus.NOT_CHARGING)

        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(case), anyBudInEar = true, forceSpeakIfLow = true)
        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(case), anyBudInEar = true, forceSpeakIfLow = true)

        verify(exactly = 1) { AnnouncementCoordinator.announceSpeech(any(), any(), any()) }
    }

    @Test
    fun `pending alert is not flushed right after the last alert`() {
        setSystemTtsEngine()
        setBatteryAlertsEnabled(threshold = 40)
        val case = Battery(BatteryComponent.CASE, 30, BatteryStatus.NOT_CHARGING)

        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(case), anyBudInEar = true)
        every { AnnouncementAudioRoute.canAnnounceToAirPods(any()) } returns false
        BatteryAlertWatcher.checkAndMaybeAlert(
            context, listOf(Battery(BatteryComponent.CASE, 20, BatteryStatus.NOT_CHARGING)), anyBudInEar = true,
        )
        every { AnnouncementAudioRoute.canAnnounceToAirPods(any()) } returns true
        BatteryAlertWatcher.checkAndMaybeAlert(
            context, listOf(Battery(BatteryComponent.CASE, 20, BatteryStatus.NOT_CHARGING)), anyBudInEar = true,
        )

        verify(exactly = 1) { AnnouncementCoordinator.announceSpeech(any(), any(), any()) }
    }

    @Test
    fun `takeover settling queues the alert and it speaks once after settling`() {
        setSystemTtsEngine()
        setBatteryAlertsEnabled(threshold = 40)
        val case = Battery(BatteryComponent.CASE, 30, BatteryStatus.NOT_CHARGING)

        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(case), anyBudInEar = true, takeoverSettling = true)
        verify(exactly = 0) { AnnouncementCoordinator.announceSpeech(any(), any(), any()) }

        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(case), anyBudInEar = true, takeoverSettling = false)
        BatteryAlertWatcher.checkAndMaybeAlert(context, listOf(case), anyBudInEar = true, takeoverSettling = false)
        verify(exactly = 1) { AnnouncementCoordinator.announceSpeech(any(), any(), any()) }
    }

    @Test
    fun `charging case never triggers or keeps a low-battery alert`() {
        setSystemTtsEngine()
        setBatteryAlertsEnabled(threshold = 40)
        // Queued while the buds were out of ear...
        BatteryAlertWatcher.checkAndMaybeAlert(context,
            listOf(Battery(BatteryComponent.CASE, 16, BatteryStatus.NOT_CHARGING)), anyBudInEar = false)
        // ...then the case goes on its charger before the buds are worn.
        BatteryAlertWatcher.checkAndMaybeAlert(context,
            listOf(Battery(BatteryComponent.CASE, 16, BatteryStatus.CHARGING)), anyBudInEar = true, forceSpeakIfLow = true)
        verify(exactly = 0) { AnnouncementCoordinator.announceSpeech(any(), any(), any()) }
    }
}

class CaseBatteryRetentionTest {
    private fun caseOf(n: io.automated.ventures.everypods.data.AirPodsNotifications.BatteryNotification) =
        n.getBattery().find { it.component == BatteryComponent.CASE }

    @Test
    fun `case level survives once the AirPods stop reporting it`() {
        val n = io.automated.ventures.everypods.data.AirPodsNotifications.BatteryNotification()
        n.setBatteryDirect(79, false, 78, false, caseLevel = 18, caseCharging = false)
        assertEquals(18, caseOf(n)?.level)

        // Both buds out of the case: BLE reports no case level.
        n.setBatteryDirect(79, false, 78, false, caseLevel = null, caseCharging = false)
        assertEquals(18, caseOf(n)?.level)
        n.updateCaseBattery(caseLevel = null, caseCharging = false)
        assertEquals(18, caseOf(n)?.level)

        // A fresh reading replaces it.
        n.updateCaseBattery(caseLevel = 60, caseCharging = true)
        assertEquals(60, caseOf(n)?.level)
        assertEquals(BatteryStatus.CHARGING, caseOf(n)?.status)
    }

    @Test
    fun `stale kept case level is left out of alerts but still shown`() {
        val n = io.automated.ventures.everypods.data.AirPodsNotifications.BatteryNotification()
        n.setBatteryDirect(79, false, 78, false, caseLevel = 16, caseCharging = false)
        n.setBatteryDirect(79, false, 78, false, caseLevel = null, caseCharging = false)
        assertEquals(16, caseOf(n)?.level)
        assertTrue(n.getBatteryForAlerts().any { it.component == BatteryComponent.CASE })
        assertTrue(n.getBatteryForAlerts(maxCaseAgeMs = -1).none { it.component == BatteryComponent.CASE })
    }
}
