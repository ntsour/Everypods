/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.bluetooth.hrm

import android.content.Context
import io.automated.ventures.everypods.R

fun HeartRateLoss.titleRes() =
    if (cause == HeartRateLossCause.SHARING || cause == HeartRateLossCause.RESTARTED) R.string.hr_lost_title_sharing
    else R.string.hr_lost_title

fun HeartRateLoss.text(context: Context): String = when (cause) {
    HeartRateLossCause.TAKEN -> peerName?.let { context.getString(R.string.hr_lost_text_taken, it) }
        ?: context.getString(R.string.hr_lost_text)
    HeartRateLossCause.IN_CASE -> context.getString(R.string.hr_lost_text_case)
    HeartRateLossCause.OUT_OF_EARS -> context.getString(R.string.hr_lost_text_ears)
    HeartRateLossCause.NO_DATA -> context.getString(R.string.hr_lost_text)
    HeartRateLossCause.SHARING -> context.getString(R.string.hr_lost_text_sharing)
    HeartRateLossCause.RESTARTED -> context.getString(R.string.hr_lost_text_restart)
}

/** The button of [HeartRateLoss.canResume]. */
fun HeartRateLoss.resumeRes() = if (held) R.string.hr_lost_start_again else R.string.hr_lost_take_back
