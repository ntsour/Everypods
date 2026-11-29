package io.automated.ventures.everypods.utils

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import io.automated.ventures.everypods.services.ServiceManager
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Plays caller announcements while a call rings.
 *
 * The normal announcement path cannot be heard then (verified on Pixel 10):
 *  - USAGE_ASSISTANT playback is silenced by Android while the phone rings;
 *  - USAGE_ASSISTANCE_ACCESSIBILITY is routed like the ringtone, to the AirPods
 *    AND the phone speaker, which the AirPods-only route gate rightly refuses.
 *
 * So the text is synthesised to a file and played with an explicit preferred
 * device: the managed AirPods (their HFP/SCO output while ringing, A2DP
 * otherwise). See [usageFor] for the audio usage.
 *
 * All state lives on the main thread.
 */
object CallerSpeechPlayer {
    private const val TAG = "CallerSpeech"
    private const val IDLE_RELEASE_MS = 60_000L

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitialising = false
    private val pendingAfterInit = mutableListOf<() -> Unit>()
    private var player: MediaPlayer? = null
    private var currentToken = 0L
    private var wakeLock: PowerManager.WakeLock? = null
    private val releaseRunnable = Runnable { releaseTts() }

    /** Speak [speech] on the AirPods. [onDone] runs on the main thread exactly once. */
    fun speak(context: Context, speech: LocalizedSpeech, onDone: () -> Unit = {}) {
        val ctx = context.applicationContext
        main.post {
            stopInternal()
            val token = ++currentToken
            var finished = false
            val finish = {
                if (!finished) {
                    finished = true
                    releaseWakeLock()
                    onDone()
                }
            }
            if (findAirPodsOutput(ctx) == null) {
                Log.i(TAG, "Caller announcement skipped: managed AirPods output not found")
                finish()
                return@post
            }
            acquireWakeLock(ctx)
            AnnouncementCoordinator.stop()  // a caller announcement outranks queued speech
            withTts(ctx) { engine ->
                if (token != currentToken) { finish(); return@withTts }
                if (engine == null) { finish(); return@withTts }
                synthesize(ctx, engine, speech, token, finish)
            }
        }
    }

    fun stop() {
        main.post { stopInternal() }
    }

    private fun stopInternal() {
        currentToken++
        runCatching { tts?.stop() }
        player?.let { p ->
            runCatching { p.stop() }
            runCatching { p.release() }
        }
        player = null
        releaseWakeLock()
    }

    private fun synthesize(
        ctx: Context,
        engine: TextToSpeech,
        speech: LocalizedSpeech,
        token: Long,
        finish: () -> Unit,
    ) {
        val lang = speech.languageTag ?: AnnouncementPrefs.languageForText(ctx, speech.text)
        applyLanguage(ctx, engine, lang)
        val file = File(ctx.cacheDir, "caller_announcement.wav")
        val id = UUID.randomUUID().toString()
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                if (utteranceId != id) return
                main.post {
                    if (token != currentToken) finish() else play(ctx, file, token, finish)
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == id) main.post(finish)
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId != id) return
                Log.w(TAG, "Synthesis failed: $errorCode")
                main.post(finish)
            }
        })
        val result = engine.synthesizeToFile(speech.text, null, file, id)
        if (result != TextToSpeech.SUCCESS) {
            Log.w(TAG, "synthesizeToFile rejected: $result")
            finish()
        }
    }

    private fun play(ctx: Context, file: File, token: Long, finish: () -> Unit) {
        val device = findAirPodsOutput(ctx)
        if (device == null) {
            Log.i(TAG, "Caller announcement skipped: AirPods output disappeared")
            finish()
            return
        }
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val usage = usageFor(ctx, am.mode)
        val p = MediaPlayer()
        player = p
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            p.setDataSource(file.absolutePath)
            p.setPreferredDevice(device)
            p.setOnCompletionListener {
                if (player === it) { runCatching { it.release() }; player = null }
                finish()
            }
            p.setOnErrorListener { mp, what, extra ->
                Log.w(TAG, "Playback error what=$what extra=$extra")
                if (player === mp) { runCatching { mp.release() }; player = null }
                finish()
                true
            }
            p.prepare()
            if (token != currentToken) {
                runCatching { p.release() }
                if (player === p) player = null
                finish()
                return
            }
            p.start()
            Log.i(
                TAG,
                "Caller announcement playing: preferred=${typeName(device.type)} " +
                    "routed=${p.routedDevice?.let { typeName(it.type) }} usage=$usage mode=${am.mode}"
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Playback failed: ${t.javaClass.simpleName}: ${t.message}")
            runCatching { p.release() }
            if (player === p) player = null
            finish()
        }
    }

    /**
     * While the phone rings or is in a call (audio mode not NORMAL), play as call
     * audio: Android does not silence it during ringing, and unlike ringtone or
     * accessibility audio it is never duplicated to the phone speaker, so the
     * preferred AirPods SCO device is honoured. (Ringtone usage was tried first and
     * played on the AirPods and the speaker at once on Pixel 10.) Otherwise use the
     * normal announcement attributes on A2DP.
     */
    private fun usageFor(ctx: Context, mode: Int): Int =
        if (mode != AudioManager.MODE_NORMAL) AudioAttributes.USAGE_VOICE_COMMUNICATION
        else AnnouncementAudioAttributes.usage(ctx)

    /**
     * The managed AirPods output, matched by Bluetooth address. While the phone is
     * ringing or in a call the HFP (SCO) output carries the call audio, so prefer it;
     * otherwise A2DP. With "also announce on other Bluetooth devices" on, any
     * Bluetooth output qualifies when the AirPods are not found.
     */
    private fun findAirPodsOutput(ctx: Context): AudioDeviceInfo? {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val outputs = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() }
            .getOrDefault(emptyList())
        val managed = managedAddress(ctx)
        val callAudio = am.mode != AudioManager.MODE_NORMAL
        val preferredOrder = if (callAudio) {
            listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        } else {
            listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        }
        fun pick(candidates: List<AudioDeviceInfo>) =
            preferredOrder.firstNotNullOfOrNull { type -> candidates.firstOrNull { it.type == type } }
        if (!managed.isNullOrBlank()) {
            pick(outputs.filter { it.address.equals(managed, ignoreCase = true) })?.let { return it }
        }
        if (AnnouncementPrefs.alsoAnnounceOnOtherBluetooth(ctx)) return pick(outputs)
        return null
    }

    private fun managedAddress(ctx: Context): String? {
        val live = runCatching { ServiceManager.getService()?.macAddress }.getOrNull()
        if (!live.isNullOrBlank()) return live
        return AnnouncementPrefs.prefs(ctx).getString("mac_address", null)
    }

    private fun typeName(type: Int) = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "bt_sco"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "bt_a2dp"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "ble_headset"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "earpiece"
        else -> "type$type"
    }

    private fun withTts(ctx: Context, block: (TextToSpeech?) -> Unit) {
        main.removeCallbacks(releaseRunnable)
        main.postDelayed(releaseRunnable, IDLE_RELEASE_MS)
        val engine = tts
        if (engine != null && ttsReady) { block(engine); return }
        pendingAfterInit.add { block(if (ttsReady) tts else null) }
        if (ttsInitialising) return
        ttsInitialising = true
        tts = TextToSpeech(ctx) { status ->
            main.post {
                ttsInitialising = false
                ttsReady = status == TextToSpeech.SUCCESS
                if (!ttsReady) Log.w(TAG, "TTS init failed: $status")
                val waiting = pendingAfterInit.toList()
                pendingAfterInit.clear()
                waiting.forEach { it() }
            }
        }
    }

    private fun applyLanguage(ctx: Context, engine: TextToSpeech, languageTag: String) {
        val locale = Locale.forLanguageTag(languageTag).takeIf { it.language.isNotEmpty() } ?: Locale(languageTag)
        val result = runCatching { engine.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.w(TAG, "Locale $locale unsupported; using engine default")
            return
        }
        val voiceName = AnnouncementPrefs.systemTtsVoiceName(ctx, languageTag) ?: return
        runCatching {
            engine.voices?.firstOrNull { it.name == voiceName && it.locale.language == locale.language }
                ?.let { engine.voice = it }
        }
    }

    private fun releaseTts() {
        if (player != null) return
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
    }

    private fun acquireWakeLock(ctx: Context) {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EveryPods:CallerSpeech").apply {
                setReferenceCounted(false)
                acquire(15_000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }
}
