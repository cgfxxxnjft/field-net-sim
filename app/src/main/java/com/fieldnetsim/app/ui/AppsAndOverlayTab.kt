package com.fieldnetsim.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fieldnetsim.app.model.OverlayStyle
import com.fieldnetsim.app.ui.theme.AccentAmber
import com.fieldnetsim.app.ui.theme.AccentBlue
import com.fieldnetsim.app.ui.theme.AccentGreen
import com.fieldnetsim.app.ui.theme.AccentPurple
import com.fieldnetsim.app.ui.theme.BorderSubtle
import com.fieldnetsim.app.ui.theme.CardDark
import com.fieldnetsim.app.ui.theme.TextMuted
import com.fieldnetsim.app.ui.theme.TextPrimary
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppsAndOverlayTab(
    vm: MainViewModel,
    onRequestOverlayPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onRestartVpn: () -> Unit
) {
    val overlayStyle by vm.overlayStyle.collectAsState()
    val overlayLocked by vm.overlayLocked.collectAsState()
    val holdToTrigger by vm.holdToTrigger.collectAsState()
    val overlayAlpha by vm.overlayAlpha.collectAsState()
    val overlayScale by vm.overlayScale.collectAsState()
    val comboEnabled by vm.comboEnabled.collectAsState()
    val comboBehindFirst by vm.comboBehindFirst.collectAsState()
    val comboDelayMs by vm.comboDelayMs.collectAsState()
    val hasOverlayPerm by vm.hasOverlayPermission.collectAsState()
    val hasAccPerm by vm.hasAccessibilityPermission.collectAsState()
    val installedApps by vm.installedApps.collectAsState()
    val targetPackages by vm.targetPackages.collectAsState()
    val needsRestart by vm.needsVpnRestartForApps.collectAsState()
    val stats by vm.stats.collectAsState()

    var query by remember { mutableStateOf("") }
    val filtered = remember(installedApps, query) {
        if (query.isBlank()) installedApps
        else installedApps.filter {
            it.appName.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Overlay & Target Apps",
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Lock position for instant touch-down speed, enable Click-Through Combo Mode, and pick target apps.",
                color = TextMuted,
                fontSize = 13.sp
            )
        }

        // Click-Through Combo Mode Card (Tap Both Overlay + Submit/Upload Button Behind It!)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (comboEnabled) AccentPurple.copy(alpha = 0.13f) else CardDark
                ),
                border = BorderStroke(1.2.dp, if (comboEnabled) AccentPurple else BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Click-Through Combo Mode",
                                color = AccentPurple,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Place the floating pill right over a Submit / Upload button — 1 tap clicks BOTH! (Won't double-click when restoring Normal.)",
                                color = TextMuted,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                        Switch(
                            checked = comboEnabled,
                            onCheckedChange = { vm.setComboEnabled(it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = AccentPurple)
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (hasAccPerm) {
                            "Accessibility Click Helper: ENABLED ✓"
                        } else {
                            "Accessibility Click Helper: NOT ENABLED (required for click-through)"
                        },
                        color = if (hasAccPerm) AccentGreen else AccentAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )

                    if (!hasAccPerm) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "One-time Samsung setup: if FieldNet Sim is grayed out in Accessibility, tap App Info below → top-right ⋮ menu → Allow restricted settings, then turn it ON.",
                            color = TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onOpenAccessibilitySettings,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentPurple, contentColor = Color.White)
                            ) {
                                Text("Open Accessibility", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = onOpenAppInfoSettings,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, AccentAmber)
                            ) {
                                Text("App Info (⋮)", color = AccentAmber, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Click Order",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = comboBehindFirst,
                            onClick = { vm.setComboBehindFirst(true) },
                            label = { Text("Behind First (Recommended)", fontSize = 11.sp) },
                            modifier = Modifier.weight(1f),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentPurple.copy(alpha = 0.25f),
                                selectedLabelColor = Color.White
                            )
                        )
                        FilterChip(
                            selected = !comboBehindFirst,
                            onClick = { vm.setComboBehindFirst(false) },
                            label = { Text("Network First", fontSize = 11.sp) },
                            modifier = Modifier.weight(1f),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentPurple.copy(alpha = 0.25f),
                                selectedLabelColor = Color.White
                            )
                        )
                    }

                    if (comboBehindFirst) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Delay Before Network Cuts In",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${comboDelayMs} ms",
                                color = AccentPurple,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        Text(
                            text = "0–10 ms = almost instant right after Submit is tapped. Higher (e.g. 150 ms) = lets upload start, then cuts out mid-upload!",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0L, 10L, 50L, 150L, 300L).forEach { ms ->
                                FilterChip(
                                    selected = comboDelayMs == ms,
                                    onClick = { vm.setComboDelayMs(ms) },
                                    label = { Text(if (ms == 0L) "0ms Instant" else "${ms}ms", fontSize = 11.sp) }
                                )
                            }
                        }
                        Slider(
                            value = comboDelayMs.toFloat(),
                            onValueChange = { vm.setComboDelayMs((it / 5f).roundToInt() * 5L) },
                            valueRange = 0f..500f,
                            colors = SliderDefaults.colors(thumbColor = AccentPurple, activeTrackColor = AccentPurple)
                        )
                    }
                }
            }
        }

        // Overlay Position Lock, Opacity & Size Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Overlay Speed, Lock & Transparency",
                        color = AccentBlue,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))

                    Text(
                        text = "Button Trigger Mode",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (holdToTrigger) {
                            "Push-to-Hold: Put finger ON = starts instantly! Lift finger OFF = turns off instantly! (Also switchable in the pill's ▾ menu.)"
                        } else {
                            "Tap Toggle: Tap once to turn ON, tap again (or wait for timer) to turn OFF."
                        },
                        color = TextMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !holdToTrigger,
                            onClick = { vm.setHoldToTrigger(false) },
                            label = { Text("Tap Toggle", fontSize = 12.sp) },
                            modifier = Modifier.weight(1f),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentBlue.copy(alpha = 0.22f),
                                selectedLabelColor = AccentBlue
                            )
                        )
                        FilterChip(
                            selected = holdToTrigger,
                            onClick = { vm.setHoldToTrigger(true) },
                            label = { Text("Push-to-Hold", fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                            modifier = Modifier.weight(1f),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentAmber.copy(alpha = 0.25f),
                                selectedLabelColor = AccentAmber
                            )
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Lock Position (Instant Touch-Down)",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Fires the exact millisecond your finger touches the button (zero drag wait). You can also Lock/Unlock inside the floating pill's ▾ arrow menu!",
                                color = TextMuted,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                        Switch(
                            checked = overlayLocked,
                            onCheckedChange = { vm.setOverlayLocked(it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = AccentBlue)
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Button Visibility (Opacity)", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("${(overlayAlpha * 100).roundToInt()}%", color = AccentBlue, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Lower opacity lets you see Submit/Upload buttons right through the floating button.",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("35% See-Through" to 0.35f, "65% Medium" to 0.65f, "90% Solid" to 0.90f).forEach { (lbl, v) ->
                            FilterChip(
                                selected = kotlin.math.abs(overlayAlpha - v) < 0.04f,
                                onClick = { vm.setOverlayAlpha(v) },
                                label = { Text(lbl, fontSize = 11.sp) }
                            )
                        }
                    }
                    Slider(
                        value = overlayAlpha,
                        onValueChange = { vm.setOverlayAlpha(it) },
                        valueRange = 0.25f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = AccentBlue, activeTrackColor = AccentBlue)
                    )

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Button Size", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("${(overlayScale * 100).roundToInt()}%", color = AccentGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = overlayScale,
                        onValueChange = { vm.setOverlayScale(it) },
                        valueRange = 0.85f..1.35f,
                        colors = SliderDefaults.colors(thumbColor = AccentGreen, activeTrackColor = AccentGreen)
                    )
                }
            }
        }

        // Overlay Style Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Floating Button Style",
                        color = AccentBlue,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))

                    OverlayStyle.entries.forEach { style ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.setOverlayStyle(style) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = overlayStyle == style,
                                onClick = { vm.setOverlayStyle(style) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = style.label,
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = style.subtitle,
                                    color = TextMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    if (!hasOverlayPerm) {
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = onRequestOverlayPermission,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black)
                        ) {
                            Text("Grant \"Display Over Other Apps\" Permission", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Per-App Targeting Header
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, if (needsRestart) AccentAmber else BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Per-App Targeting",
                                color = AccentGreen,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (targetPackages.isEmpty()) {
                                    "Currently testing ALL apps on your phone. Check specific apps below to isolate only them!"
                                } else {
                                    "Testing ONLY ${targetPackages.size} checked app(s). Every other app on the phone stays full speed."
                                },
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                        }
                        if (targetPackages.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { vm.clearTargetPackages() },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("All Apps", fontSize = 11.sp, color = TextPrimary)
                            }
                        }
                    }

                    if (needsRestart && stats.vpnRunning) {
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = onRestartVpn,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black)
                        ) {
                            Text("Restart Engine to Apply App Selection", fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Search installed apps (e.g. Chrome, YouTube, Prism)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        items(filtered, key = { it.packageName }) { app ->
            val checked = targetPackages.contains(app.packageName)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { vm.toggleTargetPackage(app.packageName) },
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, if (checked) AccentGreen.copy(alpha = 0.7f) else BorderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { vm.toggleTargetPackage(app.packageName) },
                        colors = CheckboxDefaults.colors(checkedColor = AccentGreen)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = app.appName,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = app.packageName,
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}
