/*
    EveryPods - AirPods liberated from Apple's ecosystem
    Copyright (C) 2025 EveryPods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.automated.ventures.everypods.presentation.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import androidx.navigation.NavController
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.hazeSource
import io.automated.ventures.everypods.R
import io.automated.ventures.everypods.bluetooth.ProximityScanner
import io.automated.ventures.everypods.bluetooth.RoomBand
import io.automated.ventures.everypods.bluetooth.SignalTrend
import io.automated.ventures.everypods.presentation.components.StyledButton
import io.automated.ventures.everypods.presentation.components.StyledIconButton
import io.automated.ventures.everypods.presentation.components.StyledScaffold

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProximityFinderScreen(navController: NavController) {
    val context = LocalContext.current
    val scanner = remember { ProximityScanner(context.applicationContext) }
    val state by scanner.state.collectAsState()
    var showSignalDetails by remember { mutableStateOf(false) }
    var showWalkTip by remember { mutableStateOf(true) }

    DisposableEffect(scanner) {
        scanner.start()
        onDispose {
            scanner.stop()
        }
    }

    StyledScaffold(
        title = stringResource(R.string.ui_find_my_case),
        actionButtons = listOf(
            { backdrop ->
                StyledIconButton(
                    onClick = {
                        if (state.isScanning) scanner.stop() else scanner.start()
                    },
                    icon = if (state.isScanning) "􀊃" else "􀊄",
                    backdrop = backdrop
                )
            },
            { backdrop ->
                StyledIconButton(
                    onClick = scanner::clear,
                    icon = "􀅉",
                    backdrop = backdrop
                )
            }
        )
    ) { topPadding, hazeState, bottomPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("dest_proximity_finder")
                .hazeSource(hazeState)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "top") { Spacer(modifier = Modifier.height(topPadding)) }
            item(key = "warmth") {
                WarmthCard(
                    device = state.focusedDevice,
                    isScanning = state.isScanning,
                    error = state.error,
                    showSignalDetails = showSignalDetails,
                    expectsOwn = state.hasOwnerKey,
                )
            }
            if (showWalkTip) {
                item(key = "walk_tip") {
                    WalkTipCard(onDismiss = { showWalkTip = false })
                }
            }
            item(key = "calibration") {
                if (state.hasOwnerKey) RecognizedCard() else CalibrationCard(
                    hasOwnerFingerprint = state.hasOwnerFingerprint,
                    isCalibrating = state.isCalibrating,
                    calibrationProgress = state.calibrationProgress,
                    calibrationMessage = state.calibrationMessage,
                    onStartCalibration = scanner::startCalibration,
                    onCancelCalibration = scanner::cancelCalibration,
                    onForget = scanner::clearOwnerFingerprint
                )
            }
            if (state.hasOwnerKey || state.hasOwnerFingerprint) {
                item(key = "adjust") {
                    AdjustCard(state.adjustment, scanner::startAdjustment, scanner::resetAdjustment)
                }
            }
            if (scanner.canTurn) {
                item(key = "turn") {
                    TurnCard(
                        turn = state.turn,
                        enabled = state.focusedDevice?.isLost == false,
                        onStart = scanner::startTurn,
                        onCancel = scanner::cancelTurn
                    )
                }
            }
            item(key = "chirp") { ChirpCard() }
            item(key = "last_heard") { LastHeardCard(refreshKey = state.focusedDevice?.isLost) }
            item(key = "controls") {
                FinderControls(
                    isScanning = state.isScanning,
                    hasDevices = state.devices.isNotEmpty(),
                    feedbackMode = state.feedbackMode,
                    showSignalDetails = showSignalDetails,
                    onScanToggle = { if (state.isScanning) scanner.stop() else scanner.start() },
                    onFocusStrongest = scanner::focusStrongest,
                    onToggleFeedback = {
                        scanner.setFeedbackMode(
                            if (state.feedbackMode == ProximityScanner.FeedbackMode.SOUND)
                                ProximityScanner.FeedbackMode.VIBRATION
                            else
                                ProximityScanner.FeedbackMode.SOUND
                        )
                    },
                    onToggleSignalDetails = { showSignalDetails = !showSignalDetails },
                    // Without a key or a choice, the list already shows every AirPods.
                    showOthers = state.showOthers.takeIf { state.hasOwnerKey || state.hasOwnerFingerprint },
                    onToggleOthers = { scanner.setShowOthers(!state.showOthers) },
                )
            }
            if (state.devices.isEmpty()) {
                item(key = "empty") {
                    EmptyFinderCard(isScanning = state.isScanning)
                }
            } else {
                item(key = "section") {
                    SectionLabel(text = stringResource(R.string.nearby_signals))
                }
                items(
                    items = state.devices,
                    key = { it.id }
                ) { device ->
                    CandidateCard(
                        device = device,
                        focused = state.focusedDevice?.id == device.id,
                        choosesOwner = !state.hasOwnerKey,
                        showSignalDetails = showSignalDetails,
                        onFocus = {
                            when {
                                // Followed automatically, also when their address changes.
                                device.isVerifiedOwn -> scanner.focus(null)
                                state.hasOwnerKey -> scanner.focus(device.id)
                                else -> scanner.chooseAsMine(device.id)
                            }
                        }
                    )
                }
            }
            item(key = "bottom") { Spacer(modifier = Modifier.height(bottomPadding)) }
        }
    }
}

@Composable
private fun WarmthCard(
    device: ProximityScanner.ProximityDevice?,
    isScanning: Boolean,
    error: String?,
    showSignalDetails: Boolean,
    /** We know which AirPods are ours, so silence means they aren't sending. */
    expectsOwn: Boolean,
) {
    val isDarkTheme = isSystemInDarkTheme()
    val backgroundColor = if (isDarkTheme) Color(0xFF1C1C1E) else Color.White
    val textColor = if (isDarkTheme) Color.White else Color.Black
    val accentColor = signalColor(device?.score ?: 0)
    val sfPro = FontFamily(Font(R.font.sf_pro))

    val primary = when {
        error != null -> error
        device?.isLost == true -> stringResource(R.string.finder_signal_lost)
        device != null -> roomBandLabel(device.band)
        isScanning -> stringResource(R.string.proximity_band_searching)
        else -> stringResource(R.string.scan_paused)
    }
    val secondary = when {
        error != null -> stringResource(R.string.no_signal_selected)
        isScanning && expectsOwn && device?.isLost != false -> stringResource(R.string.finder_open_case)
        device != null -> roomTrendLabel(device.trend)
        else -> stringResource(R.string.no_signal_selected)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor, RoundedCornerShape(28.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        WarmthPulse(
            score = device?.score ?: 0,
            hasSignal = device != null && !device.isLost,
            accentColor = accentColor,
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = primary,
            style = TextStyle(
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (error == null) textColor else Color(0xFFFF453A),
                fontFamily = sfPro
            )
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = secondary,
            style = TextStyle(
                fontSize = 16.sp,
                fontWeight = FontWeight.Normal,
                color = textColor.copy(alpha = 0.68f),
                fontFamily = sfPro
            ),
        )

        if (device != null && error == null) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = proximityDisplayName(device),
                style = TextStyle(
                    fontSize = 13.sp,
                    color = textColor.copy(alpha = 0.48f),
                    fontFamily = sfPro
                ),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.proximity_coach_zones),
                style = TextStyle(
                    fontSize = 12.sp,
                    color = textColor.copy(alpha = 0.42f),
                    fontFamily = sfPro
                ),
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        SignalBar(score = device?.score ?: 0, color = accentColor)

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SignalMetric(
                stringResource(R.string.proximity_metric_trend),
                device?.let { shortRoomTrendLabel(it.trend) } ?: "—",
                textColor
            )
            SignalMetric(
                stringResource(R.string.proximity_metric_band),
                device?.let { shortRoomBandLabel(it.band) } ?: "—",
                textColor
            )
            if (showSignalDetails) {
                SignalMetric(
                    stringResource(R.string.proximity_metric_rssi),
                    device?.let { "${it.smoothedRssi.toInt()} dBm" } ?: "—",
                    textColor
                )
            } else {
                SignalMetric(
                    stringResource(R.string.proximity_metric_seen),
                    device?.seenCount?.toString() ?: "0",
                    textColor
                )
            }
        }
    }
}

/**
 * Strength-only warmer/colder pulse. Centered rings grow with signal —
 * never offset a "blip" that looks like left/right bearing.
 */
@Composable
private fun WarmthPulse(
    score: Int,
    hasSignal: Boolean,
    accentColor: Color,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "warmth pulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.15f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = (1400 - (score * 8)).coerceIn(520, 1400)),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse",
    )
    val ringColor = if (isSystemInDarkTheme()) Color.White else Color.Black
    val strength = (score / 100f).coerceIn(0f, 1f)

    Canvas(modifier = Modifier.size(200.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxRadius = size.minDimension / 2.15f

        // Soft static rings — ambient only, not a compass.
        for (index in 1..3) {
            drawCircle(
                color = ringColor.copy(alpha = 0.06f),
                radius = maxRadius * index / 3f,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        if (hasSignal) {
            val coreRadius = maxRadius * (0.22f + 0.55f * strength)
            drawCircle(
                color = accentColor.copy(alpha = 0.22f),
                radius = coreRadius,
                center = center,
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.55f),
                radius = coreRadius * 0.42f,
                center = center,
            )
            // Expanding warmth ring — radius tracks strength, not heading.
            drawCircle(
                color = accentColor.copy(alpha = 0.28f * (1f - pulse)),
                radius = (coreRadius + (maxRadius - coreRadius) * pulse).coerceAtMost(maxRadius),
                center = center,
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun WalkTipCard(onDismiss: () -> Unit) {
    val isDarkTheme = isSystemInDarkTheme()
    val backgroundColor = if (isDarkTheme) Color(0xFF1C1C1E) else Color.White
    val textColor = if (isDarkTheme) Color.White else Color.Black
    val sfPro = FontFamily(Font(R.font.sf_pro))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor, RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) {
        Text(
            text = stringResource(R.string.proximity_walk_tip),
            style = TextStyle(
                fontSize = 14.sp,
                color = textColor.copy(alpha = 0.78f),
                fontFamily = sfPro,
            ),
        )
        Spacer(modifier = Modifier.height(10.dp))
        StyledButton(
            onClick = onDismiss,
            backdrop = rememberLayerBackdrop(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp),
            maxScale = 0.05f,
        ) {
            Text(
                text = stringResource(R.string.proximity_walk_tip_dismiss),
                style = buttonTextStyle(),
            )
        }
    }
}

@Composable
private fun FinderControls(
    isScanning: Boolean,
    hasDevices: Boolean,
    feedbackMode: ProximityScanner.FeedbackMode,
    showSignalDetails: Boolean,
    onScanToggle: () -> Unit,
    onFocusStrongest: () -> Unit,
    onToggleFeedback: () -> Unit,
    onToggleSignalDetails: () -> Unit,
    showOthers: Boolean?,
    onToggleOthers: () -> Unit,
) {
    val sfPro = FontFamily(Font(R.font.sf_pro))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StyledButton(
                onClick = onScanToggle,
                backdrop = rememberLayerBackdrop(),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 54.dp),
                maxScale = 0.05f
            ) {
                Text(
                    text = if (isScanning) stringResource(R.string.pause_scan) else stringResource(R.string.start_scan),
                    style = buttonTextStyle()
                )
            }

            StyledButton(
                onClick = onFocusStrongest,
                backdrop = rememberLayerBackdrop(),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 54.dp),
                enabled = hasDevices,
                maxScale = 0.05f
            ) {
                Text(
                    text = stringResource(R.string.focus_strongest),
                    style = buttonTextStyle(enabled = hasDevices)
                )
            }
        }

        // Sound / Vibration toggle
        val isSound = feedbackMode == ProximityScanner.FeedbackMode.SOUND
        StyledButton(
            onClick = onToggleFeedback,
            backdrop = rememberLayerBackdrop(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            maxScale = 0.05f
        ) {
            Text(
                text = if (isSound) {
                    stringResource(R.string.proximity_feedback_sound)
                } else {
                    stringResource(R.string.proximity_feedback_vibration)
                },
                style = TextStyle(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isSystemInDarkTheme()) Color.White else Color.Black,
                    fontFamily = sfPro
                )
            )
        }

        StyledButton(
            onClick = onToggleSignalDetails,
            backdrop = rememberLayerBackdrop(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            maxScale = 0.05f
        ) {
            Text(
                text = if (showSignalDetails) {
                    stringResource(R.string.proximity_hide_signal_details)
                } else {
                    stringResource(R.string.proximity_show_signal_details)
                },
                style = TextStyle(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isSystemInDarkTheme()) Color.White else Color.Black,
                    fontFamily = sfPro
                )
            )
        }

        if (showOthers != null) {
            StyledButton(
                onClick = onToggleOthers,
                backdrop = rememberLayerBackdrop(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                maxScale = 0.05f
            ) {
                Text(
                    text = stringResource(if (showOthers) R.string.finder_show_only_mine else R.string.finder_show_others),
                    style = buttonTextStyle()
                )
            }
        }
    }
}

@Composable
private fun CandidateCard(
    device: ProximityScanner.ProximityDevice,
    focused: Boolean,
    choosesOwner: Boolean,
    showSignalDetails: Boolean,
    onFocus: () -> Unit
) {
    val isDarkTheme = isSystemInDarkTheme()
    val backgroundColor = if (isDarkTheme) Color(0xFF1C1C1E) else Color.White
    val textColor = if (isDarkTheme) Color.White else Color.Black
    val accentColor = signalColor(device.score)
    val sfPro = FontFamily(Font(R.font.sf_pro))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor, RoundedCornerShape(28.dp))
            .padding(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(accentColor.copy(alpha = 0.16f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "􀋦",
                    style = TextStyle(
                        fontSize = 20.sp,
                        color = accentColor,
                        fontFamily = sfPro
                    )
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = proximityDisplayName(device),
                    style = TextStyle(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        color = textColor,
                        fontFamily = sfPro
                    ),
                )
                Text(
                    text = stringResource(
                        R.string.ui_proximity_summary,
                        if (device.isVerifiedOwn) stringResource(R.string.finder_owner_verified) else ownerLabel(device.ownerScore),
                        proximityKindLabel(device.kind),
                        roomBandLabel(device.band)
                    ),
                    style = TextStyle(
                        fontSize = 13.sp,
                        color = textColor.copy(alpha = 0.62f),
                        fontFamily = sfPro
                    )
                )
            }

            Text(
                text = stringResource(R.string.ui_percentage_value, device.score),
                style = TextStyle(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accentColor,
                    fontFamily = sfPro
                )
            )
        }

        Spacer(modifier = Modifier.height(14.dp))
        SignalBar(score = device.score, color = accentColor)
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SignalMetric(
                stringResource(R.string.proximity_metric_band),
                shortRoomBandLabel(device.band),
                textColor
            )
            SignalMetric(
                stringResource(R.string.proximity_metric_trend),
                shortRoomTrendLabel(device.trend),
                textColor
            )
            if (showSignalDetails) {
                SignalMetric(
                    stringResource(R.string.proximity_metric_rssi),
                    "${device.smoothedRssi.toInt()} dBm",
                    textColor
                )
            } else {
                SignalMetric(
                    "Match",
                    "${device.ownerScore}%",
                    textColor
                )
            }
        }

        if (device.hints.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = device.hints.joinToString(" / "),
                style = TextStyle(
                    fontSize = 12.sp,
                    color = textColor.copy(alpha = 0.58f),
                    fontFamily = sfPro
                ),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = Color(0x40888888))
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.address,
                    style = TextStyle(
                        fontSize = 12.sp,
                        color = textColor.copy(alpha = 0.54f),
                        fontFamily = sfPro
                    ),
                )
                device.appleManufacturerHex?.let {
                    Text(
                        text = it,
                        style = TextStyle(
                            fontSize = 11.sp,
                            color = textColor.copy(alpha = 0.38f),
                            fontFamily = sfPro
                        ),
                    )
                }
            }

            StyledButton(
                onClick = onFocus,
                backdrop = rememberLayerBackdrop(),
                modifier = Modifier.heightIn(min = 42.dp),
                isInteractive = !focused || choosesOwner,
                surfaceColor = if (focused) accentColor.copy(alpha = 0.22f) else Color.Unspecified,
                maxScale = 0.04f
            ) {
                Text(
                    text = stringResource(when {
                        focused && !choosesOwner -> R.string.focused
                        choosesOwner -> R.string.finder_choose_mine
                        else -> R.string.focus
                    }),
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (focused) accentColor else textColor,
                        fontFamily = sfPro
                    )
                )
            }
        }
    }
}

/** Our AirPods are recognized by their key: there is nothing to calibrate. */
@Composable
private fun RecognizedCard() {
    val isDarkTheme = isSystemInDarkTheme()
    val textColor = if (isDarkTheme) Color.White else Color.Black
    val sfPro = FontFamily(Font(R.font.sf_pro))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isDarkTheme) Color(0xFF1C1C1E) else Color.White, RoundedCornerShape(28.dp))
            .padding(16.dp)
    ) {
        Text(
            text = stringResource(R.string.calibration_saved_title),
            style = TextStyle(
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = textColor,
                fontFamily = sfPro
            )
        )
        Text(
            text = stringResource(R.string.finder_key_description),
            style = TextStyle(
                fontSize = 13.sp,
                color = textColor.copy(alpha = 0.62f),
                fontFamily = sfPro
            )
        )
    }
}

@Composable
private fun CalibrationCard(
    hasOwnerFingerprint: Boolean,
    isCalibrating: Boolean,
    calibrationProgress: Float,
    calibrationMessage: String?,
    onStartCalibration: () -> Unit,
    onCancelCalibration: () -> Unit,
    onForget: () -> Unit
) {
    val isDarkTheme = isSystemInDarkTheme()
    val backgroundColor = if (isDarkTheme) Color(0xFF1C1C1E) else Color.White
    val textColor = if (isDarkTheme) Color.White else Color.Black
    val accentColor = if (hasOwnerFingerprint) Color(0xFF30D158) else Color(0xFF0088FF)
    val sfPro = FontFamily(Font(R.font.sf_pro))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor, RoundedCornerShape(28.dp))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(accentColor.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (hasOwnerFingerprint) "􀁣" else "􀋦",
                    style = TextStyle(
                        fontSize = 18.sp,
                        color = accentColor,
                        fontFamily = sfPro
                    )
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(if (hasOwnerFingerprint) R.string.calibration_saved_title else R.string.calibration_learn_title),
                    style = TextStyle(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        color = textColor,
                        fontFamily = sfPro
                    )
                )
                Text(
                    text = calibrationMessage ?: stringResource(R.string.calibration_hint),
                    style = TextStyle(
                        fontSize = 13.sp,
                        color = textColor.copy(alpha = 0.62f),
                        fontFamily = sfPro
                    )
                )
            }
        }

        if (isCalibrating) {
            Spacer(modifier = Modifier.height(14.dp))
            SignalBar(score = (calibrationProgress * 100f).toInt(), color = accentColor)
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StyledButton(
                onClick = if (isCalibrating) onCancelCalibration else onStartCalibration,
                backdrop = rememberLayerBackdrop(),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                surfaceColor = if (isCalibrating) Color(0xFFFF9F0A).copy(alpha = 0.24f) else Color.Unspecified,
                maxScale = 0.05f
            ) {
                Text(
                    text = stringResource(if (isCalibrating) R.string.ui_cancel else R.string.calibration_start),
                    style = buttonTextStyle()
                )
            }

            StyledButton(
                onClick = onForget,
                backdrop = rememberLayerBackdrop(),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                enabled = hasOwnerFingerprint && !isCalibrating,
                maxScale = 0.05f
            ) {
                Text(
                    text = stringResource(R.string.ui_forget),
                    style = buttonTextStyle(enabled = hasOwnerFingerprint && !isCalibrating)
                )
            }
        }
    }
}

@Composable
private fun EmptyFinderCard(isScanning: Boolean) {
    val isDarkTheme = isSystemInDarkTheme()
    val backgroundColor = if (isDarkTheme) Color(0xFF1C1C1E) else Color.White
    val textColor = if (isDarkTheme) Color.White else Color.Black
    val sfPro = FontFamily(Font(R.font.sf_pro))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor, RoundedCornerShape(28.dp))
            .padding(18.dp)
    ) {
        Text(
            text = if (isScanning) stringResource(R.string.no_airpods_signals_yet) else stringResource(R.string.scan_is_paused),
            style = TextStyle(
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = textColor,
                fontFamily = sfPro
            )
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.proximity_empty_tip),
            style = TextStyle(
                fontSize = 13.sp,
                color = textColor.copy(alpha = 0.62f),
                fontFamily = sfPro
            )
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = TextStyle(
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = if (isSystemInDarkTheme()) Color.White.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.6f),
            fontFamily = FontFamily(Font(R.font.sf_pro))
        ),
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 2.dp)
    )
}

@Composable
private fun SignalMetric(label: String, value: String, textColor: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = TextStyle(
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = textColor,
                fontFamily = FontFamily(Font(R.font.sf_pro))
            )
        )
        Text(
            text = label,
            style = TextStyle(
                fontSize = 11.sp,
                color = textColor.copy(alpha = 0.48f),
                fontFamily = FontFamily(Font(R.font.sf_pro))
            )
        )
    }
}

@Composable
private fun SignalBar(score: Int, color: Color) {
    val trackColor = if (isSystemInDarkTheme()) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .background(trackColor, RoundedCornerShape(8.dp))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth((score / 100f).coerceIn(0f, 1f))
                .height(8.dp)
                .background(color, RoundedCornerShape(8.dp))
        )
    }
}

@Composable
private fun buttonTextStyle(enabled: Boolean = true): TextStyle {
    return TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        color = (if (isSystemInDarkTheme()) Color.White else Color.Black).copy(alpha = if (enabled) 1f else 0.4f),
        fontFamily = FontFamily(Font(R.font.sf_pro))
    )
}

private fun signalColor(score: Int): Color {
    return when {
        score >= 85 -> Color(0xFF30D158)
        score >= 65 -> Color(0xFF64D2FF)
        score >= 45 -> Color(0xFFFFD60A)
        score >= 25 -> Color(0xFFFF9F0A)
        else -> Color(0xFFFF453A)
    }
}


@Composable
private fun roomBandLabel(band: RoomBand): String = when (band) {
    RoomBand.RIGHT_HERE -> stringResource(R.string.proximity_band_right_here)
    RoomBand.SAME_ROOM -> stringResource(R.string.proximity_band_same_room)
    RoomBand.NEXT_ROOM -> stringResource(R.string.proximity_band_next_room)
    RoomBand.FARTHER -> stringResource(R.string.proximity_band_farther)
    RoomBand.SEARCHING -> stringResource(R.string.proximity_band_searching)
}

@Composable
private fun proximityDisplayName(device: ProximityScanner.ProximityDevice): String =
    device.name ?: device.model ?: proximityKindLabel(device.kind)

@Composable
private fun proximityKindLabel(kind: ProximityScanner.DeviceKind): String = stringResource(when (kind) {
    ProximityScanner.DeviceKind.AIRPODS -> R.string.airpods_brand
    ProximityScanner.DeviceKind.APPLE_FIND_MY -> R.string.ui_kind_find_my
    ProximityScanner.DeviceKind.APPLE_NEARBY -> R.string.ui_kind_apple_ble
    ProximityScanner.DeviceKind.NAMED_AIRPODS -> R.string.ui_kind_named_airpods
})

@Composable
private fun ownerLabel(score: Int): String = stringResource(when {
    score >= 75 -> R.string.ui_owner_likely
    score >= 45 -> R.string.ui_owner_maybe
    else -> R.string.ui_owner_other
})

@Composable
private fun shortRoomBandLabel(band: RoomBand): String = when (band) {
    RoomBand.RIGHT_HERE -> stringResource(R.string.proximity_band_right_here_short)
    RoomBand.SAME_ROOM -> stringResource(R.string.proximity_band_same_room_short)
    RoomBand.NEXT_ROOM -> stringResource(R.string.proximity_band_next_room_short)
    RoomBand.FARTHER -> stringResource(R.string.proximity_band_farther_short)
    RoomBand.SEARCHING -> stringResource(R.string.proximity_band_searching_short)
}

@Composable
private fun roomTrendLabel(trend: SignalTrend): String = when (trend) {
    SignalTrend.CLOSER -> stringResource(R.string.proximity_trend_closer)
    SignalTrend.FARTHER -> stringResource(R.string.proximity_trend_farther)
    SignalTrend.STABLE -> stringResource(R.string.proximity_trend_stable)
}

@Composable
private fun shortRoomTrendLabel(trend: SignalTrend): String = when (trend) {
    SignalTrend.CLOSER -> stringResource(R.string.proximity_trend_closer_short)
    SignalTrend.FARTHER -> stringResource(R.string.proximity_trend_farther_short)
    SignalTrend.STABLE -> stringResource(R.string.proximity_trend_stable_short)
}

private fun ageText(lastSeen: Long): String {
    val seconds = ((System.currentTimeMillis() - lastSeen) / 1000L).coerceAtLeast(0L)
    return if (seconds == 0L) "now" else "${seconds}s"
}

