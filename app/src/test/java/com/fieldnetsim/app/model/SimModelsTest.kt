package com.fieldnetsim.app.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimModelsTest {

    @Test
    fun impairmentConfigJsonRoundTripMatchesGoWireSchema() {
        val original = ImpairmentConfig(
            enabled = true,
            blackout = false,
            latencyMs = 240,
            jitterMs = 110,
            lossPercent = 12.5,
            burstCorrelation = 35.0,
            downBandwidthKbps = 800,
            upBandwidthKbps = 250,
            direction = TrafficDirection.UPLOAD,
            preserveOrder = false,
            autoRecoverMs = 1750L,
            presetId = "custom",
            presetName = "Custom Lab"
        )
        val json = original.toJson()
        assertEquals("upload", json.getString("direction"))
        assertEquals(1750L, json.getLong("autoRecoverMs"))

        val parsed = ImpairmentConfig.fromJson(JSONObject(json.toString()))
        assertEquals(original, parsed)
    }

    @Test
    fun engineStatsParsesGoPayloadAccurately() {
        val raw = """
            {
              "running": true,
              "impairmentActive": true,
              "blackoutActive": true,
              "presetId": "quick_blackout",
              "presetName": "Silent Blackout (1.5s)",
              "remainingRecoverMs": 1240,
              "totalRecoverMs": 1500,
              "packetsUp": 120,
              "packetsDown": 150,
              "packetsDroppedUp": 15,
              "packetsDroppedDown": 25,
              "bytesUp": 40000,
              "bytesDown": 120000,
              "upKbps": 45.2,
              "downKbps": 320.8,
              "activeTcpConns": 4,
              "activeUdpSessions": 2
            }
        """.trimIndent()
        val stats = EngineStats.fromJson(JSONObject(raw))
        assertTrue(stats.vpnRunning)
        assertTrue(stats.blackoutActive)
        assertEquals(1240L, stats.remainingRecoverMs)
        assertEquals(40L, stats.totalDropped)
        assertEquals(270L, stats.totalPackets)
    }

    @Test
    fun builtInPresetsAreValidAndContainRuralAndBlackout() {
        assertTrue(SimPresets.ALL.size >= 7)
        val mike = SimPresets.byId("mike_template")!!
        assertEquals(40, mike.config.latencyMs)
        assertEquals(30, mike.config.jitterMs)
        assertEquals(2.0, mike.config.lossPercent, 0.001)
        assertEquals(0, mike.config.downBandwidthKbps)
        assertEquals(0, mike.config.upBandwidthKbps)

        val rural = SimPresets.byId("rural_tower")!!
        assertFalse(rural.config.blackout)
        assertTrue(rural.config.upBandwidthKbps in 100..500)

        val blackout = SimPresets.byId("quick_blackout")!!
        assertTrue(blackout.config.blackout)
        assertEquals(1500L, blackout.config.autoRecoverMs)
    }

    @Test
    fun formatMsProducesReadableLabels() {
        assertEquals("Manual", formatMs(0))
        assertEquals("750ms", formatMs(750))
        assertEquals("2s", formatMs(2000))
        assertEquals("1.50s", formatMs(1500))
    }

    @Test
    fun releaseManifestSelectsMatchingAbiAndDetectsNewerVersion() {
        val raw = """
            {
              "versionCode": 3,
              "versionName": "1.2.0",
              "changelog": "Test release",
              "arm64Url": "https://example.com/arm64.apk",
              "armeabiUrl": "https://example.com/armeabi.apk",
              "universalUrl": "https://example.com/universal.apk"
            }
        """.trimIndent()
        val manifest = com.fieldnetsim.app.update.ReleaseManifest.fromJson(raw)
        assertTrue(manifest.isNewerThan(2))
        assertFalse(manifest.isNewerThan(3))
        assertEquals("https://example.com/arm64.apk", manifest.bestApkUrlForDevice(arrayOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("https://example.com/armeabi.apk", manifest.bestApkUrlForDevice(arrayOf("armeabi-v7a")))
        assertEquals("https://example.com/universal.apk", manifest.bestApkUrlForDevice(arrayOf("x86_64")))
    }
}
