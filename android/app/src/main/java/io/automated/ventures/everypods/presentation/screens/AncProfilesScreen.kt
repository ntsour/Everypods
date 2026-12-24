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

import androidx.compose.ui.res.stringResource

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.automated.ventures.everypods.R
import io.automated.ventures.everypods.data.AncProfile
import io.automated.ventures.everypods.data.Capability
import io.automated.ventures.everypods.data.NoiseControlMode
import io.automated.ventures.everypods.presentation.components.SelectItem
import io.automated.ventures.everypods.presentation.components.StyledScaffold
import io.automated.ventures.everypods.presentation.components.StyledSelectList
import io.automated.ventures.everypods.presentation.components.StyledToggle
import io.automated.ventures.everypods.presentation.viewmodel.AirPodsViewModel
import io.automated.ventures.everypods.utils.AncProfilesManager

@Composable
fun AncProfilesScreen(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()
    val modes = NoiseControlMode.entries.filter {
        when (it) {
            NoiseControlMode.OFF -> state.offListeningMode
            NoiseControlMode.ADAPTIVE -> state.capabilities.contains(Capability.ADAPTIVE_AUDIO)
            else -> true
        }
    }
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val cardColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val textColor = if (isDark) Color.White else Color.Black

    var enabled by remember { mutableStateOf(AncProfilesManager.isEnabled(context)) }
    var profiles by remember { mutableStateOf(AncProfilesManager.loadAll(context)) }
    var editing by remember { mutableStateOf<AncProfile?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    DisposableEffect("anc_profiles") {
        val l: () -> Unit = { profiles = AncProfilesManager.loadAll(context) }
        AncProfilesManager.addListener(l)
        onDispose { AncProfilesManager.removeListener(l) }
    }

    StyledScaffold(title = stringResource(R.string.ui_anc_profiles)) { topPadding, _, bottomPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cardColor, RoundedCornerShape(20.dp))
                    .padding(vertical = 4.dp)
            ) {
                StyledToggle(
                    label = stringResource(R.string.ui_auto_anc_profiles),
                    description = stringResource(R.string.ui_switch_noise_control_mode_auto),
                    checked = enabled,
                    independent = false,
                    enabled = state.aacpAvailable,
                    onCheckedChange = {
                        enabled = it
                        AncProfilesManager.setEnabled(context, it)
                    }
                )
            }

            Text(stringResource(R.string.ui_profiles),
                style = TextStyle(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor.copy(alpha = 0.6f),
                    fontFamily = FontFamily(Font(R.font.sf_pro))
                ),
                modifier = Modifier.padding(start = 16.dp, top = 4.dp)
            )

            if (profiles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cardColor, RoundedCornerShape(20.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        stringResource(R.string.ui_anc_no_profiles, stringResource(R.string.ui_add_profile)),
                        style = TextStyle(fontSize = 14.sp, color = textColor.copy(alpha = 0.6f), fontFamily = FontFamily(Font(R.font.sf_pro)))
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cardColor, RoundedCornerShape(20.dp))
                ) {
                    profiles.forEachIndexed { i, p ->
                        if (i > 0) HorizontalDivider(thickness = 1.dp, color = Color(0x40888888), modifier = Modifier.padding(horizontal = 12.dp))
                        ProfileRow(p, textColor, onClick = { editing = p })
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cardColor, RoundedCornerShape(20.dp))
                    .clickable { showAdd = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Text(stringResource(R.string.ui_add_profile),
                    style = TextStyle(fontSize = 16.sp, color = Color(0xFF0A84FF), fontFamily = FontFamily(Font(R.font.sf_pro)))
                )
            }

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }

    if (showAdd) {
        ProfileEditDialog(
            initial = null,
            modes = modes,
            onDismiss = { showAdd = false },
            onSave = { p ->
                AncProfilesManager.add(context, p)
                profiles = AncProfilesManager.loadAll(context)
                showAdd = false
            },
        )
    }
    editing?.let { p ->
        ProfileEditDialog(
            initial = p,
            modes = modes,
            onDismiss = { editing = null },
            onSave = { updated ->
                AncProfilesManager.update(context, updated)
                profiles = AncProfilesManager.loadAll(context)
                editing = null
            },
            onDelete = {
                AncProfilesManager.delete(context, p.id)
                profiles = AncProfilesManager.loadAll(context)
                editing = null
            },
        )
    }
}

@Composable
private fun ProfileRow(p: AncProfile, textColor: Color, onClick: () -> Unit) {
    val display = "%02d:%02d → %02d:%02d".format(
        p.startMinute / 60, p.startMinute % 60,
        p.endMinute / 60, p.endMinute % 60
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(p.name, style = TextStyle(fontSize = 15.sp, color = textColor, fontFamily = FontFamily(Font(R.font.sf_pro))))
            Text(
                stringResource(R.string.ui_anc_profile_summary, display, labelFor(p.ancMode)),
                style = TextStyle(fontSize = 12.sp, color = textColor.copy(alpha = 0.6f), fontFamily = FontFamily(Font(R.font.sf_pro))),
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun ProfileEditDialog(
    initial: AncProfile?,
    modes: List<NoiseControlMode>,
    onDismiss: () -> Unit,
    onSave: (AncProfile) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var startMin by remember { mutableStateOf(initial?.startMinute ?: 8 * 60) }
    var endMin by remember { mutableStateOf(initial?.endMinute ?: 18 * 60) }
    var mode by remember { mutableStateOf(initial?.ancMode ?: NoiseControlMode.TRANSPARENCY) }

    fun show(current: Int, onPicked: (Int) -> Unit) {
        TimePickerDialog(
            context,
            { _, h, m -> onPicked(h * 60 + m) },
            current / 60, current % 60, true
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.profile_new else R.string.profile_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.ui_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { show(startMin) { startMin = it } }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.ui_start), style = TextStyle(fontSize = 15.sp))
                    Text(stringResource(R.string.ui_02d_02d).format(startMin / 60, startMin % 60), style = TextStyle(fontSize = 15.sp))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { show(endMin) { endMin = it } }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.ui_end), style = TextStyle(fontSize = 15.sp))
                    Text(stringResource(R.string.ui_02d_02d).format(endMin / 60, endMin % 60), style = TextStyle(fontSize = 15.sp))
                }
                Spacer(Modifier.height(8.dp))
                StyledSelectList(items = NoiseControlMode.entries.filter { it in modes || it == initial?.ancMode }.map { m ->
                    SelectItem(
                        name = labelFor(m),
                        selected = mode == m,
                        onClick = { mode = m },
                    )
                })
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && startMin != endMin, onClick = {
                onSave(
                    initial?.copy(
                        name = name,
                        startMinute = startMin,
                        endMinute = endMin,
                        ancMode = mode,
                    ) ?: AncProfile(
                        name = name,
                        startMinute = startMin,
                        endMinute = endMin,
                        ancMode = mode,
                    )
                )
            }) { Text(stringResource(R.string.ui_save)) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text(stringResource(R.string.ui_delete), color = Color(0xFFFF453A)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_cancel)) }
            }
        },
    )
}

@Composable
private fun labelFor(m: NoiseControlMode): String = stringResource(when (m) {
    NoiseControlMode.OFF -> R.string.off
    NoiseControlMode.NOISE_CANCELLATION -> R.string.noise_cancellation
    NoiseControlMode.TRANSPARENCY -> R.string.transparency
    NoiseControlMode.ADAPTIVE -> R.string.adaptive
})
