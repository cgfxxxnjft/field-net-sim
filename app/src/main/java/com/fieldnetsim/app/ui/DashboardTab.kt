package com.fieldnetsim.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fieldnetsim.app.BuildConfig
import com.fieldnetsim.app.model.OverlayStyle
import com.fieldnetsim.app.model.SimPreset
import com.fieldnetsim.app.model.formatKbps
import com.fieldnetsim.app.model.formatMs
import com.fieldnetsim.app.ui.theme.AccentAmber
import com.fieldnetsim.app.ui.theme.AccentBlue
import com.fieldnetsim.app.ui.theme.AccentGreen
import com.fieldnetsim.app.ui.theme.AccentPurple
import com.fieldnetsim.app.ui.theme.AccentRed
import com.fieldnetsim.app.ui.theme.BorderSubtle
import com.fieldnetsim.app.ui.theme.CardDark
import com.fieldnetsim.app.ui.theme.CardElevated
import com.fieldnetsim.app.ui.theme.TextMuted
import com.fieldnetsim.app.ui.theme.TextPrimary
import com.fieldnetsim.app.update.UpdateUiState

@Composable
fun DashboardTab(
    vm: MainViewModel,
    onRequestStartVpn: () -> Unit,
    onRequestOverlayPermission: () -> Unit
) {
    val stats by vm.stats.collectAsState()
    val selectedPresetId by vm.selectedPresetId.collectAsState()
    val overlayEnabled by vm.overlayEnabled.collectAsState()
    val overlayStyle by vm.overlayStyle.collectAsState()
    val overlayLocked by vm.overlayLocked.collectAsState()
    val holdToTrigger by vm.holdToTrigger.collectAsState()
    val comboEnabled by vm.comboEnabled.collectAsState()
    val hasAccPerm by vm.hasAccessibilityPermission.collectAsState()
    val hasOverlayPerm by vm.hasOverlayPermission.collectAsState()
    val targetPackages by vm.targetPackages.collectAsState()
    val lastError by vm.lastError.collectAsState()
    val updateState by vm.updateState.collectAsState()

    val statusAccent = when {
        !stats.vpnRunning -> TextMuted
        stats.blackoutActive -> AccentRed
        stats.impairmentActive -> AccentAmber
        else -> AccentGreen
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "FieldNet Sim",
                        color = TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} • On-Device Network & Stream Tester",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(statusAccent.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = when {
                            !stats.vpnRunning -> "OFF"
                            stats.blackoutActive -> "BLACKOUT"
                            stats.impairmentActive -> "SIMULATING"
                            else -> "NORMAL"
                        },
                        color = statusAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (!lastError.isNullOrBlank()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AccentRed.copy(alpha = 0.16f)),
                    border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "Engine Notice: $lastError",
                        color = Color(0xFFFCA5A5),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // Master Engine Power Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.5.dp, statusAccent.copy(alpha = 0.65f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(statusAccent)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = when {
                                !stats.vpnRunning -> "Engine Stopped"
                                stats.blackoutActive -> "Silent Blackout Active"
                                stats.impairmentActive -> "Active: ${stats.presetName}"
                                else -> "Running — Normal Full Speed"
                            },
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (!stats.vpnRunning) {
                            val scopeDesc = if (targetPackages.isEmpty()) "All phone apps" else "${targetPackages.size} selected app(s)"
                            "Zero root needed. Stays 100% on your phone. Scope: $scopeDesc."
                        } else if (stats.impairmentActive) {
                            if (stats.remainingRecoverMs > 0) {
                                "Auto-recovering to Normal in ${stats.remainingRecoverMs} ms..."
                            } else {
                                "Manual mode active — tap Restore Normal anytime."
                            }
                        } else {
                            "Wi-Fi / Cellular running at normal speed. Tap any test below or tap the floating button."
                        },
                        color = TextMuted,
                        fontSize = 13.sp
                    )

                    if (stats.impairmentActive && stats.totalRecoverMs > 0 && stats.remainingRecoverMs > 0) {
                        Spacer(Modifier.height(10.dp))
                        val progress = (stats.remainingRecoverMs.toFloat() / stats.totalRecoverMs.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = statusAccent,
                            trackColor = CardElevated
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (stats.vpnRunning) vm.stopEngine() else onRequestStartVpn()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (stats.vpnRunning) CardElevated else AccentGreen,
                                contentColor = if (stats.vpnRunning) TextPrimary else Color(0xFF04140B)
                            )
                        ) {
                            Text(
                                text = if (stats.vpnRunning) "STOP ENGINE" else "START ENGINE",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp
                            )
                        }

                        if (stats.vpnRunning && stats.impairmentActive) {
                            Button(
                                onClick = { vm.restoreNormal() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentGreen,
                                    contentColor = Color(0xFF04140B)
                                )
                            ) {
                                Text(
                                    text = "RESTORE NORMAL",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Floating Overlay Quick Control Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Floating On-Screen Button",
                                color = TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (hasOverlayPerm) {
                                    val modeLabel = if (holdToTrigger) "Push-to-Hold" else "Tap Toggle"
                                    val lockLabel = if (overlayLocked) "Locked" else "Draggable"
                                    val comboLabel = if (comboEnabled && hasAccPerm) " • Click-Through ON" else ""
                                    "$modeLabel • $lockLabel$comboLabel"
                                } else {
                                    "Tap Grant Permission to show over other apps"
                                },
                                color = if (comboEnabled && hasAccPerm) AccentPurple else TextMuted,
                                fontSize = 12.sp
                            )
                        }
                        if (hasOverlayPerm) {
                            Switch(
                                checked = overlayEnabled,
                                onCheckedChange = { vm.setOverlayEnabled(it) },
                                colors = SwitchDefaults.colors(checkedTrackColor = AccentBlue)
                            )
                        } else {
                            Button(
                                onClick = onRequestOverlayPermission,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black)
                            ) {
                                Text("Grant", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OverlayStyle.entries.forEach { style ->
                            val selected = overlayStyle == style
                            FilterChip(
                                selected = selected,
                                onClick = { vm.setOverlayStyle(style) },
                                label = {
                                    Text(
                                        text = style.label,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentBlue.copy(alpha = 0.22f),
                                    selectedLabelColor = AccentBlue
                                )
                            )
                        }
                    }
                }
            }
        }

        // Live Traffic Monitor
        if (stats.vpnRunning) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Live Traffic Monitor",
                            color = TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MetricTile("Download", formatKbps(stats.downKbps), AccentBlue)
                            MetricTile("Upload", formatKbps(stats.upKbps), AccentGreen)
                            MetricTile("Passed", "${stats.totalPackets}", TextPrimary)
                            MetricTile("Dropped", "${stats.totalDropped}", if (stats.totalDropped > 0) AccentRed else TextMuted)
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "One-Tap Field & Stream Presets",
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
            Text(
                text = "Arm a preset for your floating button, or tap Trigger Now to test immediately.",
                color = TextMuted,
                fontSize = 12.sp
            )
        }

        items(vm.presets(), key = { it.id }) { preset ->
            PresetCard(
                preset = preset,
                isArmed = selectedPresetId == preset.id,
                isActiveNow = stats.vpnRunning && stats.impairmentActive && stats.presetId == preset.id,
                engineRunning = stats.vpnRunning,
                onArm = { vm.selectAndArmPreset(preset, triggerImmediately = false) },
                onTriggerNow = { vm.selectAndArmPreset(preset, triggerImmediately = true) },
                onRestoreNormal = { vm.restoreNormal() }
            )
        }

        // 1-Tap In-App Update Card (No Chrome Downloads!)
        item {
            InAppUpdaterCard(
                updateState = updateState,
                onCheckUpdates = { vm.checkForUpdates() },
                onDownloadUpdate = { vm.downloadAndInstallUpdate(it) },
                onInstallNow = { vm.installDownloadedUpdate() }
            )
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun InAppUpdaterCard(
    updateState: UpdateUiState,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: (com.fieldnetsim.app.update.ReleaseManifest) -> Unit,
    onInstallNow: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "In-App Updates",
                        color = AccentBlue,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Installed: v${BuildConfig.VERSION_NAME} • Updates right inside the app (no Chrome needed)",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            when (updateState) {
                is UpdateUiState.Idle -> {
                    OutlinedButton(
                        onClick = onCheckUpdates,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AccentBlue)
                    ) {
                        Text("Check for Updates", color = AccentBlue, fontWeight = FontWeight.Bold)
                    }
                }
                is UpdateUiState.Checking -> {
                    Text("Checking for new version...", color = TextMuted, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = AccentBlue)
                }
                is UpdateUiState.UpToDate -> {
                    Text(
                        text = "You are up to date (${updateState.currentVersion}) ✓",
                        color = AccentGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onCheckUpdates,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Check Again", color = TextPrimary, fontSize = 12.sp)
                    }
                }
                is UpdateUiState.UpdateAvailable -> {
                    Text(
                        text = "New version available: v${updateState.release.versionName}!",
                        color = AccentAmber,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = updateState.release.changelog,
                        color = TextPrimary.copy(alpha = 0.9f),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    Button(
                        onClick = { onDownloadUpdate(updateState.release) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = Color.Black)
                    ) {
                        Text("Download & Install v${updateState.release.versionName}", fontWeight = FontWeight.ExtraBold)
                    }
                }
                is UpdateUiState.Downloading -> {
                    Text(
                        text = "Downloading v${updateState.release.versionName}... ${updateState.percent}%",
                        color = AccentBlue,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { updateState.percent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = AccentBlue
                    )
                }
                is UpdateUiState.ReadyToInstall -> {
                    Text(
                        text = "v${updateState.release.versionName} downloaded and ready!",
                        color = AccentGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = onInstallNow,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = Color.Black)
                    ) {
                        Text("Install Update Now", fontWeight = FontWeight.ExtraBold)
                    }
                }
                is UpdateUiState.Error -> {
                    Text(
                        text = "Update check failed: ${updateState.message}",
                        color = Color(0xFFFCA5A5),
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onCheckUpdates,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Retry Check", color = TextPrimary, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(text = label, color = TextMuted, fontSize = 11.sp)
        Text(text = value, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PresetCard(
    preset: SimPreset,
    isArmed: Boolean,
    isActiveNow: Boolean,
    engineRunning: Boolean,
    onArm: () -> Unit,
    onTriggerNow: () -> Unit,
    onRestoreNormal: () -> Unit
) {
    val accent = Color(preset.badgeColorHex)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isActiveNow) accent.copy(alpha = 0.16f) else CardDark
        ),
        border = BorderStroke(
            width = if (isActiveNow || isArmed) 1.5.dp else 1.dp,
            color = if (isActiveNow) accent else if (isArmed) AccentBlue else BorderSubtle
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = preset.name,
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(accent.copy(alpha = 0.2f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (preset.config.autoRecoverMs > 0) "Auto ${formatMs(preset.config.autoRecoverMs)}" else "Manual Toggle",
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = preset.plainEnglishDesc,
                color = TextMuted,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = preset.config.compactSummary(),
                color = TextPrimary.copy(alpha = 0.85f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onArm,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (isArmed) AccentBlue else BorderSubtle)
                ) {
                    Text(
                        text = if (isArmed) "Armed on Pill ✓" else "Arm for Pill",
                        color = if (isArmed) AccentBlue else TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Button(
                    onClick = { if (isActiveNow) onRestoreNormal() else onTriggerNow() },
                    enabled = engineRunning,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isActiveNow) AccentGreen else accent,
                        contentColor = Color(0xFF0A0F1A),
                        disabledContainerColor = CardElevated,
                        disabledContentColor = TextMuted
                    )
                ) {
                    Text(
                        text = if (isActiveNow) "Stop Test" else "Trigger Now",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}
