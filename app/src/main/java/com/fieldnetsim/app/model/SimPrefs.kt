package com.fieldnetsim.app.model

import android.content.Context
import org.json.JSONObject

class SimPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("fieldnetsim_prefs", Context.MODE_PRIVATE)

    fun getSelectedPresetId(): String =
        prefs.getString(KEY_PRESET_ID, "quick_blackout") ?: "quick_blackout"

    fun setSelectedPresetId(id: String) {
        prefs.edit().putString(KEY_PRESET_ID, id).apply()
    }

    fun getCustomConfig(): ImpairmentConfig {
        val raw = prefs.getString(KEY_CUSTOM_CONFIG, null) ?: return defaultCustomConfig()
        return runCatching {
            ImpairmentConfig.fromJson(JSONObject(raw))
        }.getOrElse { defaultCustomConfig() }
    }

    fun saveCustomConfig(config: ImpairmentConfig) {
        prefs.edit().putString(KEY_CUSTOM_CONFIG, config.toJson().toString()).apply()
    }

    fun getOverlayStyle(): OverlayStyle =
        OverlayStyle.fromId(prefs.getString(KEY_OVERLAY_STYLE, OverlayStyle.FIELD_PILL.id))

    fun setOverlayStyle(style: OverlayStyle) {
        prefs.edit().putString(KEY_OVERLAY_STYLE, style.id).apply()
    }

    fun isOverlayEnabled(): Boolean = prefs.getBoolean(KEY_OVERLAY_ENABLED, true)

    fun setOverlayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OVERLAY_ENABLED, enabled).apply()
    }

    fun isOverlayLocked(): Boolean = prefs.getBoolean(KEY_OVERLAY_LOCKED, false)

    fun setOverlayLocked(locked: Boolean) {
        prefs.edit().putBoolean(KEY_OVERLAY_LOCKED, locked).apply()
    }

    fun getOverlayX(defaultX: Int): Int = prefs.getInt(KEY_OVERLAY_X, defaultX)
    fun getOverlayY(defaultY: Int): Int = prefs.getInt(KEY_OVERLAY_Y, defaultY)

    fun saveOverlayPosition(x: Int, y: Int) {
        prefs.edit().putInt(KEY_OVERLAY_X, x).putInt(KEY_OVERLAY_Y, y).apply()
    }

    fun getOverlayAlpha(): Float = prefs.getFloat(KEY_OVERLAY_ALPHA, 0.90f).coerceIn(0.25f, 1.0f)

    fun setOverlayAlpha(alpha: Float) {
        prefs.edit().putFloat(KEY_OVERLAY_ALPHA, alpha.coerceIn(0.25f, 1.0f)).apply()
    }

    fun getOverlayScale(): Float = prefs.getFloat(KEY_OVERLAY_SCALE, 1.0f).coerceIn(0.85f, 1.35f)

    fun setOverlayScale(scale: Float) {
        prefs.edit().putFloat(KEY_OVERLAY_SCALE, scale.coerceIn(0.85f, 1.35f)).apply()
    }

    fun isComboClickThroughEnabled(): Boolean = prefs.getBoolean(KEY_COMBO_ENABLED, false)

    fun setComboClickThroughEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COMBO_ENABLED, enabled).apply()
    }

    /** True = Click button behind overlay FIRST (e.g. Submit/Upload), then fire network test. */
    fun isComboBehindFirst(): Boolean = prefs.getBoolean(KEY_COMBO_BEHIND_FIRST, true)

    fun setComboBehindFirst(behindFirst: Boolean) {
        prefs.edit().putBoolean(KEY_COMBO_BEHIND_FIRST, behindFirst).apply()
    }

    /** Extra offset delay in ms between the underlying click and network trigger (default 10ms). */
    fun getComboDelayMs(): Long = prefs.getLong(KEY_COMBO_DELAY_MS, 10L).coerceIn(0L, 500L)

    fun setComboDelayMs(delayMs: Long) {
        prefs.edit().putLong(KEY_COMBO_DELAY_MS, delayMs.coerceIn(0L, 500L)).apply()
    }

    /** True = Push-to-Hold (press & hold finger to activate, release finger to instantly restore Normal). */
    fun isHoldToTrigger(): Boolean = prefs.getBoolean(KEY_HOLD_TO_TRIGGER, false)

    fun setHoldToTrigger(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HOLD_TO_TRIGGER, enabled).apply()
    }

    fun getTargetPackages(): Set<String> =
        prefs.getStringSet(KEY_TARGET_PACKAGES, emptySet())?.toSet() ?: emptySet()

    fun setTargetPackages(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_TARGET_PACKAGES, packages.toSet()).apply()
    }

    fun getActiveConfigForSelectedPreset(): ImpairmentConfig {
        val id = getSelectedPresetId()
        if (id == "custom") {
            return getCustomConfig().copy(enabled = true, presetId = "custom", presetName = "Custom Lab")
        }
        return SimPresets.byId(id)?.config ?: SimPresets.ALL.first().config
    }

    companion object {
        private const val KEY_PRESET_ID = "selected_preset_id"
        private const val KEY_CUSTOM_CONFIG = "custom_config_json"
        private const val KEY_OVERLAY_STYLE = "overlay_style"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        private const val KEY_OVERLAY_LOCKED = "overlay_locked"
        private const val KEY_OVERLAY_X = "overlay_x"
        private const val KEY_OVERLAY_Y = "overlay_y"
        private const val KEY_OVERLAY_ALPHA = "overlay_alpha"
        private const val KEY_OVERLAY_SCALE = "overlay_scale"
        private const val KEY_COMBO_ENABLED = "combo_click_through_enabled"
        private const val KEY_COMBO_BEHIND_FIRST = "combo_behind_first"
        private const val KEY_COMBO_DELAY_MS = "combo_delay_ms"
        private const val KEY_HOLD_TO_TRIGGER = "hold_to_trigger_mode"
        private const val KEY_TARGET_PACKAGES = "target_packages"

        fun defaultCustomConfig(): ImpairmentConfig = ImpairmentConfig(
            enabled = true,
            blackout = false,
            latencyMs = 200,
            jitterMs = 100,
            lossPercent = 5.0,
            burstCorrelation = 25.0,
            downBandwidthKbps = 1000,
            upBandwidthKbps = 400,
            direction = TrafficDirection.BOTH,
            preserveOrder = true,
            autoRecoverMs = 2000L,
            presetId = "custom",
            presetName = "Custom Lab"
        )
    }
}
