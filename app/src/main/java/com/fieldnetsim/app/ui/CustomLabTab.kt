package com.fieldnetsim.app.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fieldnetsim.app.model.TrafficDirection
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
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomLabTab(vm: MainViewModel) {
    val cfg by vm.customConfig.collectAsState()
    val stats by vm.stats.collectAsState()
    var customMsInput by remember(cfg.autoRecoverMs) {
        mutableStateOf(if (cfg.autoRecoverMs > 0) cfg.autoRecoverMs.toString() else "")
    }

    val quickTimers = listOf(0L, 250L, 500L, 750L, 1000L, 1500L, 2000L, 3000L, 5000L, 10000L)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Custom Lab (A to Z)",
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Dial in exact milliseconds, lag, jitter, packet loss, or weak-tower speed limits.",
                color = TextMuted,
                fontSize = 13.sp
            )
        }

        // Silent Blackout Toggle Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (cfg.blackout) AccentRed.copy(alpha = 0.14f) else CardDark
                ),
                border = BorderStroke(1.dp, if (cfg.blackout) AccentRed else BorderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Silent Blackout Mode",
                            color = if (cfg.blackout) AccentRed else TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Stops 100% of data silently while Wi-Fi / 5G stays CONNECTED. Pair with a millisecond timer below so apps recover without reconnecting Wi-Fi.",
                            color = TextMuted,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                    Switch(
                        checked = cfg.blackout,
                        onCheckedChange = { vm.updateCustomConfig(cfg.copy(blackout = it)) },
                        colors = SwitchDefaults.colors(checkedTrackColor = AccentRed)
                    )
                }
            }
        }

        // Millisecond Auto-Recovery Timer Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, AccentAmber.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Auto-Recovery Timer (ms)",
                            color = AccentAmber,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (cfg.autoRecoverMs > 0) "${cfg.autoRecoverMs} ms" else "Manual (No Timer)",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Text(
                        text = "Automatically turns OFF the test after exact milliseconds so your connection never fully dies. (1,000 ms = 1 second)",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(8.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        quickTimers.forEach { ms ->
                            val selected = cfg.autoRecoverMs == ms
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    customMsInput = if (ms > 0) ms.toString() else ""
                                    vm.updateCustomConfig(cfg.copy(autoRecoverMs = ms))
                                },
                                label = { Text(formatMs(ms), fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentAmber.copy(alpha = 0.25f),
                                    selectedLabelColor = AccentAmber
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customMsInput,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(5)
                            customMsInput = digits
                            val parsed = digits.toLongOrNull()?.coerceIn(0L, 60000L) ?: 0L
                            vm.updateCustomConfig(cfg.copy(autoRecoverMs = parsed))
                        },
                        label = { Text("Exact custom milliseconds (0 = Manual, max 60000)", fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Latency & Jitter (Separate Controls!)
        if (!cfg.blackout) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Latency & Jitter (Separate Controls)",
                            color = AccentPurple,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(10.dp))

                        LabeledSlider(
                            title = "Latency (Steady Delay)",
                            valueText = "${cfg.latencyMs} ms",
                            helper = "Adds a steady extra wait time to every packet (longer highway).",
                            value = cfg.latencyMs.toFloat(),
                            range = 0f..3000f,
                            accent = AccentBlue,
                            onChange = { vm.updateCustomConfig(cfg.copy(latencyMs = it.roundToInt())) }
                        )

                        Spacer(Modifier.height(12.dp))

                        LabeledSlider(
                            title = "Jitter (Shake / Wobble)",
                            valueText = "±${cfg.jitterMs} ms",
                            helper = "Randomly swings delay up & down (stop-and-go traffic that makes streams stutter).",
                            value = cfg.jitterMs.toFloat(),
                            range = 0f..1500f,
                            accent = AccentPurple,
                            onChange = { vm.updateCustomConfig(cfg.copy(jitterMs = it.roundToInt())) }
                        )
                    }
                }
            }

            // Packet Loss & Burstiness
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Packet Loss (Dropped Data)",
                            color = AccentRed,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(10.dp))

                        LabeledSlider(
                            title = "Packet Loss Rate",
                            valueText = "${cfg.lossPercent.roundToInt()}%",
                            helper = "Percentage of data pieces lost in mid-air before arriving.",
                            value = cfg.lossPercent.toFloat(),
                            range = 0f..100f,
                            accent = AccentRed,
                            onChange = { vm.updateCustomConfig(cfg.copy(lossPercent = it.roundToInt().toDouble())) }
                        )

                        Spacer(Modifier.height(12.dp))

                        LabeledSlider(
                            title = "Burst Clustering",
                            valueText = "${cfg.burstCorrelation.roundToInt()}%",
                            helper = "Higher = drops happen in short clumps like walking behind a concrete wall.",
                            value = cfg.burstCorrelation.toFloat(),
                            range = 0f..75f,
                            accent = AccentAmber,
                            onChange = { vm.updateCustomConfig(cfg.copy(burstCorrelation = it.roundToInt().toDouble())) }
                        )
                    }
                }
            }

            // Bandwidth Cap (Weak Rural Tower)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Bandwidth Cap (Weak Rural Tower)",
                            color = AccentBlue,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "0 = Unlimited speed. Lower values squeeze your internet pipe down like 1 bar of rural signal.",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(8.dp))

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                Triple("Unlimited", 0, 0),
                                Triple("2G Edge", 160, 80),
                                Triple("Weak 3G", 500, 200),
                                Triple("Rural LTE", 1200, 400)
                            ).forEach { (label, down, up) ->
                                FilterChip(
                                    selected = cfg.downBandwidthKbps == down && cfg.upBandwidthKbps == up,
                                    onClick = {
                                        vm.updateCustomConfig(cfg.copy(downBandwidthKbps = down, upBandwidthKbps = up))
                                    },
                                    label = { Text(label, fontSize = 11.sp) }
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        LabeledSlider(
                            title = "Download Cap",
                            valueText = if (cfg.downBandwidthKbps == 0) "Unlimited" else "${cfg.downBandwidthKbps} Kbps",
                            helper = "Controls how fast pages, maps, and video load onto your phone.",
                            value = cfg.downBandwidthKbps.toFloat(),
                            range = 0f..10000f,
                            accent = AccentBlue,
                            onChange = {
                                val snapped = (it / 50f).roundToInt() * 50
                                vm.updateCustomConfig(cfg.copy(downBandwidthKbps = snapped))
                            }
                        )

                        Spacer(Modifier.height(10.dp))
                        LabeledSlider(
                            title = "Upload Cap",
                            valueText = if (cfg.upBandwidthKbps == 0) "Unlimited" else "${cfg.upBandwidthKbps} Kbps",
                            helper = "Controls outgoing speed (live streams, jobsite photo/form uploads).",
                            value = cfg.upBandwidthKbps.toFloat(),
                            range = 0f..10000f,
                            accent = AccentGreen,
                            onChange = {
                                val snapped = (it / 50f).roundToInt() * 50
                                vm.updateCustomConfig(cfg.copy(upBandwidthKbps = snapped))
                            }
                        )
                    }
                }
            }
        }

        // Direction & Packet Ordering
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Traffic Direction",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TrafficDirection.entries.forEach { dir ->
                            FilterChip(
                                selected = cfg.direction == dir,
                                onClick = { vm.updateCustomConfig(cfg.copy(direction = dir)) },
                                label = { Text(dir.label, fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Keep Packet Order (Recommended)",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "ON feels like real cell towers. Turn OFF to allow packets arriving out-of-order.",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = cfg.preserveOrder,
                            onCheckedChange = { vm.updateCustomConfig(cfg.copy(preserveOrder = it)) }
                        )
                    }
                }
            }
        }

        // Action Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { vm.armCustomConfig(triggerImmediately = false) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AccentBlue)
                ) {
                    Text("Arm on Pill", color = AccentBlue, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = { vm.armCustomConfig(triggerImmediately = true) },
                    enabled = stats.vpnRunning,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentAmber,
                        contentColor = Color.Black,
                        disabledContainerColor = CardElevated,
                        disabledContentColor = TextMuted
                    )
                ) {
                    Text(
                        text = if (stats.vpnRunning) "Apply & Test Now" else "Start Engine First",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LabeledSlider(
    title: String,
    valueText: String,
    helper: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(text = valueText, color = accent, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
        }
        Text(text = helper, color = TextMuted, fontSize = 11.sp)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent
            )
        )
    }
}
