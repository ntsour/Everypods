/*
    EveryPods - AirPods liberated from Apple's ecosystem
    Copyright (C) 2025 EveryPods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.automated.ventures.everypods.presentation.screens

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.automated.ventures.everypods.R
import io.automated.ventures.everypods.bluetooth.AirPodsChirp
import io.automated.ventures.everypods.bluetooth.LastHeard
import io.automated.ventures.everypods.bluetooth.ProximityScanner
import io.automated.ventures.everypods.presentation.components.StyledButton
import kotlinx.coroutines.delay

@Composable
private fun FinderCard(title: String, body: String, content: @Composable ColumnScope.() -> Unit) {
    val dark = isSystemInDarkTheme()
    val textColor = if (dark) Color.White else Color.Black
    val font = FontFamily(Font(R.font.sf_pro))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (dark) Color(0xFF1C1C1E) else Color.White, RoundedCornerShape(28.dp))
            .padding(16.dp)
    ) {
        Text(title, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = textColor, fontFamily = font))
        Text(body, style = TextStyle(fontSize = 13.sp, color = textColor.copy(alpha = 0.62f), fontFamily = font))
        content()
    }
}

@Composable
private fun CardButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    StyledButton(
        onClick = onClick,
        backdrop = rememberLayerBackdrop(),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .heightIn(min = 48.dp),
        enabled = enabled,
        maxScale = 0.05f
    ) {
        Text(
            text = text,
            style = TextStyle(
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = (if (isSystemInDarkTheme()) Color.White else Color.Black).copy(alpha = if (enabled) 1f else 0.4f),
                fontFamily = FontFamily(Font(R.font.sf_pro))
            )
        )
    }
}

@Composable
internal fun AdjustCard(adjustment: ProximityScanner.Adjustment, onMeasure: () -> Unit, onReset: () -> Unit) {
    val measuring = adjustment == ProximityScanner.Adjustment.MEASURING
    FinderCard(
        title = stringResource(R.string.finder_adjust_title),
        body = stringResource(when (adjustment) {
            ProximityScanner.Adjustment.NONE -> R.string.finder_adjust_hint
            ProximityScanner.Adjustment.MEASURING -> R.string.finder_adjust_running
            ProximityScanner.Adjustment.DONE -> R.string.finder_adjust_done
            ProximityScanner.Adjustment.TOO_WEAK -> R.string.finder_adjust_weak
            ProximityScanner.Adjustment.TOO_FEW -> R.string.finder_adjust_few
        })
    ) {
        CardButton(stringResource(R.string.finder_adjust_start), enabled = !measuring, onClick = onMeasure)
        if (adjustment == ProximityScanner.Adjustment.DONE) {
            CardButton(stringResource(R.string.finder_adjust_reset), onClick = onReset)
        }
    }
}

@Composable
internal fun TurnCard(turn: ProximityScanner.TurnState, enabled: Boolean, onStart: () -> Unit, onCancel: () -> Unit) {
    val phase = turn.phase
    FinderCard(
        title = stringResource(R.string.finder_turn_title),
        body = when (phase) {
            ProximityScanner.TurnState.Phase.IDLE -> stringResource(R.string.finder_turn_hint)
            ProximityScanner.TurnState.Phase.TURNING ->
                stringResource(R.string.finder_turn_progress, (turn.progress * 100).toInt())
            ProximityScanner.TurnState.Phase.FOUND -> stringResource(R.string.finder_turn_result)
            ProximityScanner.TurnState.Phase.UNCLEAR -> stringResource(R.string.finder_turn_unclear)
        }
    ) {
        turn.relativeBearing?.let { bearing ->
            val color = Color(0xFF0088FF)
            Canvas(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .size(96.dp)
                    .align(Alignment.CenterHorizontally)
            ) {
                rotate(bearing) {
                    drawPath(Path().apply {
                        moveTo(size.width / 2, 0f)
                        lineTo(size.width * 0.82f, size.height)
                        lineTo(size.width / 2, size.height * 0.78f)
                        lineTo(size.width * 0.18f, size.height)
                        close()
                    }, color)
                }
            }
        }
        if (phase == ProximityScanner.TurnState.Phase.TURNING) {
            CardButton(stringResource(R.string.ui_cancel), onClick = onCancel)
        } else {
            CardButton(stringResource(R.string.finder_turn_start), enabled = enabled, onClick = onStart)
        }
    }
}

@Composable
internal fun ChirpCard() {
    val context = LocalContext.current
    val chirp = remember { AirPodsChirp(context.applicationContext) }
    val state by chirp.state.collectAsState()
    var confirming by remember { mutableStateOf(false) }
    // Also when this card scrolls out of view: the Stop button would be gone.
    DisposableEffect(chirp) { onDispose { chirp.stop() } }
    LifecycleResumeEffect(chirp) { onPauseOrDispose { chirp.stop() } }

    FinderCard(
        title = stringResource(R.string.finder_sound_title),
        body = stringResource(when (state) {
            AirPodsChirp.State.WORN -> R.string.finder_sound_worn
            AirPodsChirp.State.IN_CASE -> R.string.finder_sound_in_case
            AirPodsChirp.State.NOT_CONNECTED -> R.string.finder_sound_disconnected
            else -> R.string.finder_sound_hint
        })
    ) {
        if (state == AirPodsChirp.State.PLAYING) {
            CardButton(stringResource(R.string.finder_sound_stop)) { chirp.stop() }
        } else {
            CardButton(stringResource(R.string.finder_sound_play)) { confirming = true }
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.finder_sound_title)) },
            text = { Text(stringResource(R.string.finder_sound_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirming = false; chirp.play() }) { Text(stringResource(R.string.finder_sound_play)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.ui_cancel)) }
            }
        )
    }
}

/** [refreshKey] changes when the signal comes or goes. */
@Composable
internal fun LastHeardCard(refreshKey: Any?) {
    val context = LocalContext.current
    var record by remember { mutableStateOf(LastHeard.read(context)) }
    var permitted by remember { mutableStateOf(LastHeard.hasPermission(context)) }
    fun refresh() {
        record = LastHeard.read(context)
        permitted = LastHeard.hasPermission(context)
    }
    LaunchedEffect(refreshKey) {
        while (true) {
            refresh()
            delay(15_000L)
        }
    }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }
    val askPermission = rememberGymLocationPermissionAction(
        foregroundBody = R.string.finder_perm_fg,
        backgroundBody = R.string.finder_perm_bg,
        settingsBody = R.string.finder_perm_bg
    ) { refresh() }

    fun time(at: Long) = DateUtils.formatDateTime(
        context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)

    val heard = record.heardAt?.let { stringResource(R.string.finder_last_time, time(it)) }
        ?: stringResource(R.string.finder_last_none)
    val place = record.place
    val placeLine = when {
        place != null -> stringResource(R.string.finder_last_place, time(place.savedAt))
        record.savesPlace -> null
        else -> stringResource(R.string.finder_last_save_hint)
    }
    FinderCard(
        title = stringResource(R.string.finder_last_title),
        body = listOfNotNull(heard, placeLine).joinToString("\n")
    ) {
        if (place != null) {
            CardButton(stringResource(R.string.finder_last_map)) {
                val point = "${place.latitude},${place.longitude}"
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$point?q=$point"))) }
            }
        }
        if (record.savesPlace && !permitted) {
            CardButton(stringResource(R.string.finder_last_permission), onClick = askPermission)
        }
        CardButton(stringResource(if (record.savesPlace) R.string.finder_last_forget else R.string.finder_last_save)) {
            val on = !record.savesPlace
            LastHeard.setSavesPlace(context, on)
            refresh()
            if (on && !permitted) askPermission()
        }
    }
}
