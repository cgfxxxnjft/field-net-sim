package com.fieldnetsim.app.ui

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fieldnetsim.app.BuildConfig
import com.fieldnetsim.app.model.AppTargetInfo
import com.fieldnetsim.app.model.ImpairmentConfig
import com.fieldnetsim.app.model.OverlayStyle
import com.fieldnetsim.app.model.SimPrefs
import com.fieldnetsim.app.model.SimPreset
import com.fieldnetsim.app.model.SimPresets
import com.fieldnetsim.app.model.SimStateBus
import com.fieldnetsim.app.overlay.FieldNetAccessibilityService
import com.fieldnetsim.app.update.AppUpdater
import com.fieldnetsim.app.update.ReleaseManifest
import com.fieldnetsim.app.update.UpdateUiState
import com.fieldnetsim.app.vpn.FieldNetVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val prefs = SimPrefs(appContext)

    val stats = SimStateBus.stats
    val armedConfig = SimStateBus.armedConfig
    val overlayVisible = SimStateBus.overlayVisible
    val lastError = SimStateBus.lastError

    private val _selectedPresetId = MutableStateFlow(prefs.getSelectedPresetId())
    val selectedPresetId: StateFlow<String> = _selectedPresetId.asStateFlow()

    private val _customConfig = MutableStateFlow(prefs.getCustomConfig())
    val customConfig: StateFlow<ImpairmentConfig> = _customConfig.asStateFlow()

    private val _overlayStyle = MutableStateFlow(prefs.getOverlayStyle())
    val overlayStyle: StateFlow<OverlayStyle> = _overlayStyle.asStateFlow()

    private val _overlayEnabled = MutableStateFlow(prefs.isOverlayEnabled())
    val overlayEnabled: StateFlow<Boolean> = _overlayEnabled.asStateFlow()

    private val _overlayLocked = MutableStateFlow(prefs.isOverlayLocked())
    val overlayLocked: StateFlow<Boolean> = _overlayLocked.asStateFlow()

    private val _holdToTrigger = MutableStateFlow(prefs.isHoldToTrigger())
    val holdToTrigger: StateFlow<Boolean> = _holdToTrigger.asStateFlow()

    private val _overlayAlpha = MutableStateFlow(prefs.getOverlayAlpha())
    val overlayAlpha: StateFlow<Float> = _overlayAlpha.asStateFlow()

    private val _overlayScale = MutableStateFlow(prefs.getOverlayScale())
    val overlayScale: StateFlow<Float> = _overlayScale.asStateFlow()

    private val _comboEnabled = MutableStateFlow(prefs.isComboClickThroughEnabled())
    val comboEnabled: StateFlow<Boolean> = _comboEnabled.asStateFlow()

    private val _comboBehindFirst = MutableStateFlow(prefs.isComboBehindFirst())
    val comboBehindFirst: StateFlow<Boolean> = _comboBehindFirst.asStateFlow()

    private val _comboDelayMs = MutableStateFlow(prefs.getComboDelayMs())
    val comboDelayMs: StateFlow<Long> = _comboDelayMs.asStateFlow()

    private val _hasOverlayPermission = MutableStateFlow(Settings.canDrawOverlays(appContext))
    val hasOverlayPermission: StateFlow<Boolean> = _hasOverlayPermission.asStateFlow()

    private val _hasAccessibilityPermission = MutableStateFlow(FieldNetAccessibilityService.isEnabled(appContext))
    val hasAccessibilityPermission: StateFlow<Boolean> = _hasAccessibilityPermission.asStateFlow()

    private val _targetPackages = MutableStateFlow(prefs.getTargetPackages())
    val targetPackages: StateFlow<Set<String>> = _targetPackages.asStateFlow()

    private val _installedApps = MutableStateFlow<List<AppTargetInfo>>(emptyList())
    val installedApps: StateFlow<List<AppTargetInfo>> = _installedApps.asStateFlow()

    private val _needsVpnRestartForApps = MutableStateFlow(false)
    val needsVpnRestartForApps: StateFlow<Boolean> = _needsVpnRestartForApps.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    init {
        SimStateBus.updateArmedConfig(prefs.getActiveConfigForSelectedPreset())
        loadInstalledApps()

        // Keep Compose switches synced whenever user toggles Lock, Hold, or Combo inside the floating arrow menu!
        viewModelScope.launch {
            SimStateBus.overlayPrefsRevision.collect {
                syncOverlayPrefsFromDisk()
            }
        }
    }

    private fun syncOverlayPrefsFromDisk() {
        _overlayLocked.value = prefs.isOverlayLocked()
        _holdToTrigger.value = prefs.isHoldToTrigger()
        _comboEnabled.value = prefs.isComboClickThroughEnabled()
        _comboBehindFirst.value = prefs.isComboBehindFirst()
        _comboDelayMs.value = prefs.getComboDelayMs()
        _overlayAlpha.value = prefs.getOverlayAlpha()
        _overlayScale.value = prefs.getOverlayScale()
    }

    fun refreshPermissions() {
        _hasOverlayPermission.value = Settings.canDrawOverlays(appContext)
        _hasAccessibilityPermission.value = FieldNetAccessibilityService.isEnabled(appContext)
        syncOverlayPrefsFromDisk()
        if (_hasOverlayPermission.value && stats.value.vpnRunning) {
            FieldNetVpnService.sendUpdateOverlay(appContext)
        }
    }

    fun startEngine() {
        _needsVpnRestartForApps.value = false
        FieldNetVpnService.sendStart(appContext)
    }

    fun stopEngine() {
        _needsVpnRestartForApps.value = false
        FieldNetVpnService.sendStop(appContext)
    }

    fun restoreNormal() {
        FieldNetVpnService.sendRestoreNormal(appContext)
    }

    fun selectAndArmPreset(preset: SimPreset, triggerImmediately: Boolean = false) {
        prefs.setSelectedPresetId(preset.id)
        _selectedPresetId.value = preset.id
        SimStateBus.updateArmedConfig(preset.config)
        if (triggerImmediately && stats.value.vpnRunning) {
            FieldNetVpnService.sendApplyConfig(appContext, preset.config)
        } else if (stats.value.vpnRunning) {
            FieldNetVpnService.sendUpdateOverlay(appContext)
        }
    }

    fun updateCustomConfig(updated: ImpairmentConfig) {
        val clean = updated.copy(presetId = "custom", presetName = "Custom Lab")
        _customConfig.value = clean
        prefs.saveCustomConfig(clean)
        if (_selectedPresetId.value == "custom") {
            SimStateBus.updateArmedConfig(clean.copy(enabled = true))
        }
    }

    fun armCustomConfig(triggerImmediately: Boolean) {
        val clean = _customConfig.value.copy(
            enabled = true,
            presetId = "custom",
            presetName = "Custom Lab"
        )
        prefs.saveCustomConfig(clean)
        prefs.setSelectedPresetId("custom")
        _selectedPresetId.value = "custom"
        SimStateBus.updateArmedConfig(clean)
        if (triggerImmediately && stats.value.vpnRunning) {
            FieldNetVpnService.sendApplyConfig(appContext, clean)
        } else if (stats.value.vpnRunning) {
            FieldNetVpnService.sendUpdateOverlay(appContext)
        }
    }

    fun setOverlayEnabled(enabled: Boolean) {
        prefs.setOverlayEnabled(enabled)
        _overlayEnabled.value = enabled
        if (stats.value.vpnRunning) {
            FieldNetVpnService.sendUpdateOverlay(appContext)
        }
    }

    fun setOverlayStyle(style: OverlayStyle) {
        prefs.setOverlayStyle(style)
        _overlayStyle.value = style
        if (stats.value.vpnRunning) {
            FieldNetVpnService.sendUpdateOverlay(appContext)
        }
    }

    fun setOverlayLocked(locked: Boolean) {
        prefs.setOverlayLocked(locked)
        _overlayLocked.value = locked
        if (stats.value.vpnRunning) {
            FieldNetVpnService.sendUpdateOverlay(appContext)
        }
    }

    fun setHoldToTrigger(enabled: Boolean) {
        prefs.setHoldToTrigger(enabled)
        _holdToTrigger.value = enabled
        if (enabled) {
            // Auto-lock position & disable Click-Through Combo so Push-to-Hold works at 0ms cleanly!
            prefs.setOverlayLocked(true)
            _overlayLocked.value = true
            prefs.setComboClickThroughEnabled(false)
            _comboEnabled.value = false
        }
        if (stats.value.vpnRunning) {
            FieldNetVpnService.sendUpdateOverlay(appContext)
        }
    }

    fun setOverlayAlpha(alpha: Float) {
        val clamped = alpha.coerceIn(0.25f, 1.0f)
        prefs.setOverlayAlpha(clamped)
        _overlayAlpha.value = clamped
        if (stats.value.vpnRunning) {
            FieldNetVpnService.sendUpdateOverlay(appContext)
        }
    }

    fun setOverlayScale(scale: Float) {
        val clamped = scale.coerceIn(0.85f, 1.35f)
        prefs.setOverlayScale(clamped)
        _overlayScale.value = clamped
        if (stats.value.vpnRunning) {
            FieldNetVpnService.sendUpdateOverlay(appContext)
        }
    }

    fun setComboEnabled(enabled: Boolean) {
        prefs.setComboClickThroughEnabled(enabled)
        _comboEnabled.value = enabled
        if (enabled) {
            // Mutually exclusive with Push-to-Hold so tap-through never collides with holding.
            prefs.setHoldToTrigger(false)
            _holdToTrigger.value = false
        }
        if (stats.value.vpnRunning) {
            FieldNetVpnService.sendUpdateOverlay(appContext)
        }
    }

    fun setComboBehindFirst(behindFirst: Boolean) {
        prefs.setComboBehindFirst(behindFirst)
        _comboBehindFirst.value = behindFirst
    }

    fun setComboDelayMs(delayMs: Long) {
        val clamped = delayMs.coerceIn(0L, 500L)
        prefs.setComboDelayMs(clamped)
        _comboDelayMs.value = clamped
    }

    fun toggleTargetPackage(pkg: String) {
        val current = _targetPackages.value.toMutableSet()
        if (!current.add(pkg)) {
            current.remove(pkg)
        }
        prefs.setTargetPackages(current)
        _targetPackages.value = current
        if (stats.value.vpnRunning) {
            _needsVpnRestartForApps.value = true
        }
    }

    fun clearTargetPackages() {
        prefs.setTargetPackages(emptySet())
        _targetPackages.value = emptySet()
        if (stats.value.vpnRunning) {
            _needsVpnRestartForApps.value = true
        }
    }

    fun checkForUpdates() {
        _updateState.value = UpdateUiState.Checking
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { AppUpdater.checkLatestRelease() }
                .onSuccess { release ->
                    if (release.isNewerThan(BuildConfig.VERSION_CODE)) {
                        _updateState.value = UpdateUiState.UpdateAvailable(release)
                    } else {
                        _updateState.value = UpdateUiState.UpToDate("v${BuildConfig.VERSION_NAME}")
                    }
                }
                .onFailure { err ->
                    _updateState.value = UpdateUiState.Error(err.message ?: "Could not reach update server")
                }
        }
    }

    fun downloadAndInstallUpdate(release: ReleaseManifest) {
        val apkUrl = release.bestApkUrlForDevice()
        if (apkUrl.isBlank()) {
            _updateState.value = UpdateUiState.Error("No APK download link found in update manifest")
            return
        }
        _updateState.value = UpdateUiState.Downloading(release, 0)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                AppUpdater.downloadApk(appContext, apkUrl) { pct ->
                    _updateState.value = UpdateUiState.Downloading(release, pct)
                }
            }.onSuccess { file ->
                _updateState.value = UpdateUiState.ReadyToInstall(release, file)
                if (AppUpdater.canInstallPackages(appContext)) {
                    AppUpdater.launchApkInstaller(appContext, file)
                }
            }.onFailure { err ->
                _updateState.value = UpdateUiState.Error(err.message ?: "Download failed")
            }
        }
    }

    fun installDownloadedUpdate() {
        val state = _updateState.value
        if (state is UpdateUiState.ReadyToInstall) {
            if (!AppUpdater.canInstallPackages(appContext)) {
                AppUpdater.openInstallPermissionSettings(appContext)
            } else {
                AppUpdater.launchApkInstaller(appContext, state.apkFile)
            }
        }
    }

    fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            val pm = appContext.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }

            val seen = LinkedHashMap<String, AppTargetInfo>()
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == appContext.packageName || seen.containsKey(pkg)) continue
                val appInfo = info.activityInfo.applicationInfo
                val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                seen[pkg] = AppTargetInfo(packageName = pkg, appName = label, isSystemApp = isSys)
            }
            _installedApps.value = seen.values.sortedBy { it.appName.lowercase() }
        }
    }

    fun presets(): List<SimPreset> = SimPresets.ALL
}
