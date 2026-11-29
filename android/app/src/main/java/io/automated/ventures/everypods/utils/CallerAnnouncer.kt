package io.automated.ventures.everypods.utils

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import io.automated.ventures.everypods.BuildConfig

/**
 * Speaks "Call from <name>" when an incoming-call notification appears. Fed by both
 * notification listeners (either may be the one the user granted); deduplicated by
 * [StatusBarNotification.key].
 */
object CallerAnnouncer {
    private const val TAG = "CallerAnnouncer"
    private const val REPEAT_INTERVAL_MS = 7_000L
    private const val MAX_ANNOUNCEMENTS = 3

    private class Entry(
        val appContext: Context,
        val packageName: String,
        var info: CallerAnnouncement.CallInfo,
        var rankingMatches: Boolean,
        var postTime: Long,
    ) {
        var count = 0
        var repeat: Runnable? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private val entries = HashMap<String, Entry>()   // main thread only
    /**
     * Post time of the last notification seen for each ended call key. Both listeners
     * deliver every post, so the other listener's late copy of an ended call carries
     * the same (or an older) post time and is ignored. Apps reuse keys for the next
     * call (WhatsApp did 1.8 s later), and that new post has a newer post time.
     */
    private val endedPostTime = HashMap<String, Long>()  // main thread only

    /** DND/interruption-filter check for a posted notification; true when unknown. */
    fun rankingMatches(listener: NotificationListenerService, sbn: StatusBarNotification): Boolean = try {
        val ranking = NotificationListenerService.Ranking()
        if (listener.currentRanking?.getRanking(sbn.key, ranking) == true) {
            ranking.matchesInterruptionFilter()
        } else true
    } catch (_: Throwable) {
        true
    }

    fun onNotificationPosted(ctx: Context, sbn: StatusBarNotification, rankingMatchesInterruptionFilter: Boolean) {
        val notification = sbn.notification ?: return
        val info = try {
            CallerAnnouncement.infoFrom(notification)
        } catch (t: Throwable) {
            Log.w(TAG, "infoFrom failed: ${t.message}")
            return
        }
        val incoming = CallerAnnouncement.isIncomingCall(info)
        val key = sbn.key ?: return
        val pkg = sbn.packageName ?: return
        val appContext = ctx.applicationContext
        val postTime = sbn.postTime
        handler.post {
            val existing = entries[key]
            if (existing != null) {
                if (incoming) {
                    // Re-post while ringing: keep counter and schedule untouched.
                    existing.info = info
                    existing.rankingMatches = rankingMatchesInterruptionFilter
                    existing.postTime = maxOf(existing.postTime, postTime)
                } else {
                    cancel(key, "no longer incoming")
                }
                return@post
            }
            if (!incoming) return@post
            endedPostTime[key]?.let { ended -> if (postTime <= ended) return@post }
            if (endedPostTime.size > 32) endedPostTime.clear()
            val entry = Entry(appContext, pkg, info, rankingMatchesInterruptionFilter, postTime)
            entries[key] = entry
            if (BuildConfig.DEBUG) Log.d(TAG, "Incoming call from $pkg")
            tick(key)
        }
    }

    fun onNotificationRemoved(sbn: StatusBarNotification) {
        val key = sbn.key ?: return
        val postTime = sbn.postTime
        handler.post {
            entries[key]?.let { it.postTime = maxOf(it.postTime, postTime) }
            if (entries.containsKey(key)) cancel(key, "removed")
        }
    }

    private fun tick(key: String) {
        val entry = entries[key] ?: return
        entry.repeat = null
        entry.count++
        if (gatesPass(entry)) {
            try {
                val speech = CallerAnnouncement.buildSpeech(entry.appContext, entry.packageName, entry.info)
                if (BuildConfig.DEBUG) Log.d(TAG, "Announcing (#${entry.count}): ${speech.text}")
                // Played directly to the AirPods: normal announcements are silenced
                // or refused while the phone rings (see CallerSpeechPlayer).
                CallerSpeechPlayer.speak(entry.appContext, speech)
            } catch (t: Throwable) {
                Log.w(TAG, "announce failed: ${t.message}")
            }
        } else {
            Log.d(TAG, "Gates blocked announcement #${entry.count}")
        }
        if (entry.count < MAX_ANNOUNCEMENTS) {
            val r = Runnable { tick(key) }
            entry.repeat = r
            handler.postDelayed(r, REPEAT_INTERVAL_MS)
        }
    }

    private fun gatesPass(entry: Entry): Boolean {
        val ctx = entry.appContext
        if (!AnnouncementPrefs.announceCallers(ctx)) return false
        if (!entry.rankingMatches) return false
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null && am.ringerMode == AudioManager.RINGER_MODE_SILENT) return false
        if (!AnnouncementPrefs.passesInEarGate(ctx)) return false
        if (!AnnouncementPrefs.passesQuietHoursGate(ctx)) return false
        return true
    }

    private fun cancel(key: String, reason: String) {
        val entry = entries.remove(key) ?: return
        endedPostTime[key] = entry.postTime
        entry.repeat?.let { handler.removeCallbacks(it) }
        entry.repeat = null
        Log.d(TAG, "Call ended ($reason)")
        if (entries.isEmpty()) CallerSpeechPlayer.stop()
    }
}
