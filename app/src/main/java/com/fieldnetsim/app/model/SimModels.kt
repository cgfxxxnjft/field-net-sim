package com.fieldnetsim.app.model

import org.json.JSONObject

enum class TrafficDirection(val wireValue: String, val label: String) {
    BOTH("both", "Both Up & Down"),
    UPLOAD("upload", "Upload Only"),
    DOWNLOAD("download", "Download Only");

    companion object {
        fun fromWire(value: String?): TrafficDirection =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: BOTH
    }
}

enum class OverlayStyle(val id: String, val label: String, val subtitle: String) {
    FIELD_PILL(
        id = "field_pill",
        label = "Field Pill (Simple)",
        subtitle = "One floating button with countdown timer & quick preset picker — easiest for Mike"
    ),
    STREAM_DECK(
        id = "stream_deck",
        label = "Stream Deck Dock",
        subtitle = "4-button floating deck (Normal, Jitter, Low Up, Drop) for live-streaming demos"
    );

    companion object {
        fun fromId(id: String?): OverlayStyle =
            entries.firstOrNull { it.id == id } ?: FIELD_PILL
    }
}

data class ImpairmentConfig(
    val enabled: Boolean = false,
    val blackout: Boolean = false,
    val latencyMs: Int = 0,
    val jitterMs: Int = 0,
    val lossPercent: Double = 0.0,
    val burstCorrelation: Double = 0.0,
    val downBandwidthKbps: Int = 0,
    val upBandwidthKbps: Int = 0,
    val direction: TrafficDirection = TrafficDirection.BOTH,
    val preserveOrder: Boolean = true,
    val autoRecoverMs: Long = 0L,
    val presetId: String = "normal",
    val presetName: String = "Normal"
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("blackout", blackout)
        put("latencyMs", latencyMs)
        put("jitterMs", jitterMs)
        put("lossPercent", lossPercent)
        put("burstCorrelation", burstCorrelation)
        put("downBandwidthKbps", downBandwidthKbps)
        put("upBandwidthKbps", upBandwidthKbps)
        put("direction", direction.wireValue)
        put("preserveOrder", preserveOrder)
        put("autoRecoverMs", autoRecoverMs)
        put("presetId", presetId)
        put("presetName", presetName)
    }

    fun compactSummary(): String {
        if (!enabled) return "Normal full-speed connection"
        if (blackout) {
            val timer = if (autoRecoverMs > 0) " • Auto-back ${formatMs(autoRecoverMs)}" else " • Manual"
            return "Silent Blackout (Wi-Fi stays ON)$timer"
        }
        val parts = mutableListOf<String>()
        if (latencyMs > 0) parts += "${latencyMs}ms delay"
        if (jitterMs > 0) parts += "±${jitterMs}ms jitter"
        if (lossPercent > 0.0) parts += "${lossPercent.toInt()}% loss"
        if (downBandwidthKbps > 0 || upBandwidthKbps > 0) {
            val d = if (downBandwidthKbps > 0) "${downBandwidthKbps}k↓" else "∞↓"
            val u = if (upBandwidthKbps > 0) "${upBandwidthKbps}k↑" else "∞↑"
            parts += "$d/$u"
        }
        if (autoRecoverMs > 0) parts += "Auto ${formatMs(autoRecoverMs)}"
        return if (parts.isEmpty()) "Impairment active" else parts.joinToString(" • ")
    }

    companion object {
        fun normal(): ImpairmentConfig = ImpairmentConfig(
            enabled = false,
            blackout = false,
            presetId = "normal",
            presetName = "Normal"
        )

        fun fromJson(obj: JSONObject): ImpairmentConfig = ImpairmentConfig(
            enabled = obj.optBoolean("enabled", false),
            blackout = obj.optBoolean("blackout", false),
            latencyMs = obj.optInt("latencyMs", 0),
            jitterMs = obj.optInt("jitterMs", 0),
            lossPercent = obj.optDouble("lossPercent", 0.0),
            burstCorrelation = obj.optDouble("burstCorrelation", 0.0),
            downBandwidthKbps = obj.optInt("downBandwidthKbps", 0),
            upBandwidthKbps = obj.optInt("upBandwidthKbps", 0),
            direction = TrafficDirection.fromWire(obj.optString("direction", "both")),
            preserveOrder = obj.optBoolean("preserveOrder", true),
            autoRecoverMs = obj.optLong("autoRecoverMs", 0L),
            presetId = obj.optString("presetId", "custom"),
            presetName = obj.optString("presetName", "Custom")
        )
    }
}

data class SimPreset(
    val id: String,
    val name: String,
    val shortTag: String,
    val badgeColorHex: Long,
    val plainEnglishDesc: String,
    val config: ImpairmentConfig
)

object SimPresets {
    val ALL: List<SimPreset> = listOf(
        SimPreset(
            id = "mike_template",
            name = "Mike's Template (40ms / 2%)",
            shortTag = "MIKE",
            badgeColorHex = 0xFF10B981,
            plainEnglishDesc = "Mike's exact setup: 40 ms latency, ±30 ms jitter, 2% packet loss, Unlimited speed — runs all 3 together in 1 tap!",
            config = ImpairmentConfig(
                enabled = true,
                blackout = false,
                latencyMs = 40,
                jitterMs = 30,
                lossPercent = 2.0,
                burstCorrelation = 0.0,
                downBandwidthKbps = 0,
                upBandwidthKbps = 0,
                direction = TrafficDirection.BOTH,
                preserveOrder = true,
                autoRecoverMs = 0L,
                presetId = "mike_template",
                presetName = "Mike's Template"
            )
        ),
        SimPreset(
            id = "rural_tower",
            name = "Weak Rural Tower",
            shortTag = "RURAL",
            badgeColorHex = 0xFFF59E0B,
            plainEnglishDesc = "Feels like 1 bar of cell service out on a remote jobsite. Slow speeds, noticeable lag, occasional dropped packets.",
            config = ImpairmentConfig(
                enabled = true,
                blackout = false,
                latencyMs = 180,
                jitterMs = 80,
                lossPercent = 4.0,
                burstCorrelation = 35.0,
                downBandwidthKbps = 800,
                upBandwidthKbps = 250,
                direction = TrafficDirection.BOTH,
                preserveOrder = true,
                autoRecoverMs = 0L,
                presetId = "rural_tower",
                presetName = "Weak Rural Tower"
            )
        ),
        SimPreset(
            id = "quick_blackout",
            name = "Silent Blackout (1.5s)",
            shortTag = "DROP 1.5s",
            badgeColorHex = 0xFFEF4444,
            plainEnglishDesc = "Pauses all data silently for 1,500 ms while Wi-Fi stays connected, then snaps right back before apps disconnect.",
            config = ImpairmentConfig(
                enabled = true,
                blackout = true,
                direction = TrafficDirection.BOTH,
                autoRecoverMs = 1500L,
                presetId = "quick_blackout",
                presetName = "Silent Blackout (1.5s)"
            )
        ),
        SimPreset(
            id = "micro_hitch",
            name = "Micro-Hitch (750ms)",
            shortTag = "HITCH",
            badgeColorHex = 0xFFF97316,
            plainEnglishDesc = "Ultra-short 750 ms silent freeze — great for testing whether a field app hangs or smoothly retries.",
            config = ImpairmentConfig(
                enabled = true,
                blackout = true,
                direction = TrafficDirection.BOTH,
                autoRecoverMs = 750L,
                presetId = "micro_hitch",
                presetName = "Micro-Hitch (750ms)"
            )
        ),
        SimPreset(
            id = "stream_jitter",
            name = "Stream Jitter Spike",
            shortTag = "JITTER",
            badgeColorHex = 0xFFA855F7,
            plainEnglishDesc = "Wild ping swings (±220 ms) + 6% packet loss for 5 seconds so viewers see how a live stream handles choppy signal.",
            config = ImpairmentConfig(
                enabled = true,
                blackout = false,
                latencyMs = 120,
                jitterMs = 220,
                lossPercent = 6.0,
                burstCorrelation = 40.0,
                downBandwidthKbps = 0,
                upBandwidthKbps = 1200,
                direction = TrafficDirection.BOTH,
                preserveOrder = true,
                autoRecoverMs = 5000L,
                presetId = "stream_jitter",
                presetName = "Stream Jitter Spike"
            )
        ),
        SimPreset(
            id = "weak_upload",
            name = "Low Upload Pipe",
            shortTag = "LOW UP",
            badgeColorHex = 0xFF38BDF8,
            plainEnglishDesc = "Squeezes upload speed down to 350 Kbps for 8 seconds while download stays normal — ideal for testing video upload & photo sync.",
            config = ImpairmentConfig(
                enabled = true,
                blackout = false,
                latencyMs = 100,
                jitterMs = 60,
                lossPercent = 2.0,
                burstCorrelation = 20.0,
                downBandwidthKbps = 0,
                upBandwidthKbps = 350,
                direction = TrafficDirection.UPLOAD,
                preserveOrder = true,
                autoRecoverMs = 8000L,
                presetId = "weak_upload",
                presetName = "Low Upload Pipe"
            )
        ),
        SimPreset(
            id = "heavy_loss",
            name = "Heavy Packet Loss (20%)",
            shortTag = "20% LOSS",
            badgeColorHex = 0xFFEC4899,
            plainEnglishDesc = "Drops 1 out of every 5 packets in bursts for 4 seconds — simulates concrete/steel interference inside a building.",
            config = ImpairmentConfig(
                enabled = true,
                blackout = false,
                latencyMs = 90,
                jitterMs = 45,
                lossPercent = 20.0,
                burstCorrelation = 50.0,
                downBandwidthKbps = 0,
                upBandwidthKbps = 0,
                direction = TrafficDirection.BOTH,
                preserveOrder = true,
                autoRecoverMs = 4000L,
                presetId = "heavy_loss",
                presetName = "Heavy Packet Loss (20%)"
            )
        )
    )

    fun byId(id: String): SimPreset? = ALL.firstOrNull { it.id == id }
}

data class EngineStats(
    val vpnRunning: Boolean = false,
    val impairmentActive: Boolean = false,
    val blackoutActive: Boolean = false,
    val presetId: String = "normal",
    val presetName: String = "Normal",
    val remainingRecoverMs: Long = 0L,
    val totalRecoverMs: Long = 0L,
    val packetsUp: Long = 0L,
    val packetsDown: Long = 0L,
    val packetsDroppedUp: Long = 0L,
    val packetsDroppedDown: Long = 0L,
    val bytesUp: Long = 0L,
    val bytesDown: Long = 0L,
    val upKbps: Double = 0.0,
    val downKbps: Double = 0.0,
    val activeTcpConns: Long = 0L,
    val activeUdpSessions: Long = 0L,
    val statusMessage: String = "Ready — turn ON engine to start"
) {
    val totalDropped: Long get() = packetsDroppedUp + packetsDroppedDown
    val totalPackets: Long get() = packetsUp + packetsDown

    companion object {
        fun fromJson(obj: JSONObject): EngineStats = EngineStats(
            vpnRunning = obj.optBoolean("running", true),
            impairmentActive = obj.optBoolean("impairmentActive", false),
            blackoutActive = obj.optBoolean("blackoutActive", false),
            presetId = obj.optString("presetId", "normal"),
            presetName = obj.optString("presetName", "Normal"),
            remainingRecoverMs = obj.optLong("remainingRecoverMs", 0L),
            totalRecoverMs = obj.optLong("totalRecoverMs", 0L),
            packetsUp = obj.optLong("packetsUp", 0L),
            packetsDown = obj.optLong("packetsDown", 0L),
            packetsDroppedUp = obj.optLong("packetsDroppedUp", 0L),
            packetsDroppedDown = obj.optLong("packetsDroppedDown", 0L),
            bytesUp = obj.optLong("bytesUp", 0L),
            bytesDown = obj.optLong("bytesDown", 0L),
            upKbps = obj.optDouble("upKbps", 0.0),
            downKbps = obj.optDouble("downKbps", 0.0),
            activeTcpConns = obj.optLong("activeTcpConns", 0L),
            activeUdpSessions = obj.optLong("activeUdpSessions", 0L),
            statusMessage = if (obj.optBoolean("running", true)) "Engine active" else "Stopped"
        )
    }
}

data class AppTargetInfo(
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean
)

fun formatMs(ms: Long): String {
    if (ms <= 0L) return "Manual"
    return if (ms < 1000L) {
        "${ms}ms"
    } else if (ms % 1000L == 0L) {
        "${ms / 1000L}s"
    } else {
        String.format("%.2fs", ms / 1000.0)
    }
}

fun formatKbps(kbps: Double): String {
    return when {
        kbps >= 1000.0 -> String.format("%.1f Mbps", kbps / 1000.0)
        kbps >= 1.0 -> String.format("%.0f Kbps", kbps)
        else -> "0 Kbps"
    }
}
