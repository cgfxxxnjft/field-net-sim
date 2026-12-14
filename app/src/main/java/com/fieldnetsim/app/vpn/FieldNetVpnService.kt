package com.fieldnetsim.app.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.Settings
import android.system.Os
import android.util.Log
import androidx.core.app.NotificationCompat
import com.fieldnetsim.app.MainActivity
import com.fieldnetsim.app.model.EngineStats
import com.fieldnetsim.app.model.ImpairmentConfig
import com.fieldnetsim.app.model.SimPrefs
import com.fieldnetsim.app.model.SimStateBus
import com.fieldnetsim.app.model.formatMs
import com.fieldnetsim.app.overlay.FloatingOverlayManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class FieldNetVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fastCmdExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "FieldNetFastCmd").apply { priority = Thread.MAX_PRIORITY }
    }
    private lateinit var prefs: SimPrefs
    private var overlayManager: FloatingOverlayManager? = null

    private val running = AtomicBoolean(false)
    private var tunPfd: ParcelFileDescriptor? = null
    private var engineProcess: java.lang.Process? = null
    private var protectServer: LocalServerSocket? = null
    private var controlSocket: LocalSocket? = null
    private var controlWriter: BufferedWriter? = null
    private val controlWriteLock = Any()

    private var protectJob: Job? = null
    private var controlReadJob: Job? = null
    private var stderrJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        prefs = SimPrefs(this)
        ensureNotificationChannel()
        overlayManager = FloatingOverlayManager(
            context = this,
            onToggleArmed = { toggleArmedPreset() },
            onApplyConfig = { cfg -> applyConfig(cfg) },
            onRestoreNormal = { applyConfig(ImpairmentConfig.normal()) },
            onOverlayPrefsChanged = { SimStateBus.bumpOverlayPrefsRevision() }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startVpnEngine()
            ACTION_STOP -> stopVpnEngine()
            ACTION_RESTORE_NORMAL -> applyConfig(ImpairmentConfig.normal())
            ACTION_TOGGLE_ARMED -> toggleArmedPreset()
            ACTION_APPLY_CONFIG -> {
                val json = intent.getStringExtra(EXTRA_CONFIG_JSON)
                if (!json.isNullOrBlank()) {
                    runCatching { ImpairmentConfig.fromJson(JSONObject(json)) }
                        .onSuccess { applyConfig(it) }
                }
            }
            ACTION_UPDATE_OVERLAY -> refreshOverlay()
        }
        return START_STICKY
    }

    override fun onRevoke() {
        stopVpnEngine()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpnEngine()
        fastCmdExecutor.shutdownNow()
        scope.cancel()
        super.onDestroy()
    }

    private fun startVpnEngine() {
        if (!running.compareAndSet(false, true)) {
            refreshOverlay()
            return
        }

        SimStateBus.setError(null)
        SimStateBus.updateArmedConfig(prefs.getActiveConfigForSelectedPreset())
        startForegroundCompat(buildNotification(SimStateBus.stats.value))

        scope.launch {
            try {
                val binary = File(applicationInfo.nativeLibraryDir, "libnetengine.so")
                if (!binary.exists()) {
                    throw IllegalStateException("Engine binary missing at ${binary.absolutePath}")
                }

                // 1. Build TUN interface
                val builder = Builder()
                    .setSession("FieldNet Sim")
                    .setMtu(1500)
                    .addAddress("10.215.173.1", 32)
                    .addRoute("0.0.0.0", 0)
                    .addAddress("fd00:215:173::1", 128)
                    .addRoute("::", 0)
                    .addDnsServer("8.8.8.8")
                    .addDnsServer("1.1.1.1")
                    .setBlocking(true)

                val targets = prefs.getTargetPackages()
                if (targets.isNotEmpty()) {
                    var added = 0
                    for (pkg in targets) {
                        if (pkg == packageName) continue
                        runCatching {
                            builder.addAllowedApplication(pkg)
                            added++
                        }
                    }
                    if (added == 0) {
                        builder.addDisallowedApplication(packageName)
                    }
                } else {
                    builder.addDisallowedApplication(packageName)
                }

                val pfd = builder.establish()
                    ?: throw IllegalStateException("VPN permission not granted or revoked by Android")
                tunPfd = pfd

                // 2. Start VpnService.protect(fd) abstract LocalServerSocket
                val suffix = "${Process.myPid()}_${System.currentTimeMillis()}"
                val protectName = "fieldnetsim_protect_$suffix"
                val server = LocalServerSocket(protectName)
                protectServer = server
                protectJob = launch { runProtectServer(server) }

                // 3. Prepare cache socket paths for TUN handoff & JSON control
                val tunSockPath = File(cacheDir, "tun_$suffix.sock").absolutePath
                val controlSockPath = File(cacheDir, "ctrl_$suffix.sock").absolutePath
                File(tunSockPath).delete()
                File(controlSockPath).delete()

                // 4. Launch native Go netstack + impairment engine
                val pb = ProcessBuilder(
                    binary.absolutePath,
                    "-protect-sock=@$protectName",
                    "-tun-sock=$tunSockPath",
                    "-control-sock=$controlSockPath",
                    "-mtu=1500"
                )
                pb.redirectErrorStream(false)
                val proc = pb.start()
                engineProcess = proc

                stderrJob = launch {
                    runCatching {
                        BufferedReader(InputStreamReader(proc.errorStream)).use { br ->
                            var line: String?
                            while (br.readLine().also { line = it } != null) {
                                Log.w(TAG, "netengine: $line")
                            }
                        }
                    }
                }

                // 5. Wait for TUN_READY, send TUN fd via SCM_RIGHTS, wait for ENGINE_READY
                val stdoutReader = BufferedReader(InputStreamReader(proc.inputStream))
                waitForToken(stdoutReader, "TUN_READY", 6000L)
                sendTunFdOverUnixSocket(tunSockPath, pfd)
                waitForToken(stdoutReader, "ENGINE_READY", 6000L)

                // 6. Connect JSON control channel
                connectControlSocket(controlSockPath)

                // Ensure clean normal initial state
                sendConfigToEngine(ImpairmentConfig.normal())
                SimStateBus.updateStats(
                    SimStateBus.stats.value.copy(
                        vpnRunning = true,
                        impairmentActive = false,
                        blackoutActive = false,
                        presetId = "normal",
                        presetName = "Normal",
                        statusMessage = "Connected — Normal full speed"
                    )
                )

                refreshOverlay()
                updateNotification(SimStateBus.stats.value)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start FieldNet VPN engine", e)
                SimStateBus.setError(e.message ?: "Failed to start VPN engine")
                stopVpnEngine()
            }
        }
    }

    private fun waitForToken(reader: BufferedReader, token: String, timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val line = reader.readLine() ?: throw IllegalStateException("Engine exited before $token")
            if (line.trim() == token) return
        }
        throw IllegalStateException("Timed out waiting for $token")
    }

    private fun sendTunFdOverUnixSocket(sockPath: String, pfd: ParcelFileDescriptor) {
        var lastErr: Exception? = null
        repeat(20) {
            try {
                LocalSocket().use { sock ->
                    sock.connect(LocalSocketAddress(sockPath, LocalSocketAddress.Namespace.FILESYSTEM))
                    sock.setFileDescriptorsForSend(arrayOf(pfd.fileDescriptor))
                    sock.outputStream.write(byteArrayOf(1))
                    sock.outputStream.flush()
                    val ack = sock.inputStream.read()
                    if (ack != 1) {
                        throw IllegalStateException("Unexpected TUN handoff ack: $ack")
                    }
                }
                return
            } catch (e: Exception) {
                lastErr = e
                Thread.sleep(60)
            }
        }
        throw lastErr ?: IllegalStateException("Could not hand off TUN fd")
    }

    private fun runProtectServer(server: LocalServerSocket) {
        while (running.get()) {
            val client = try {
                server.accept()
            } catch (_: Exception) {
                break
            }
            try {
                client.use { sock ->
                    sock.soTimeout = 1500
                    // Must read payload byte before reading ancillaryFileDescriptors on Android
                    val b = sock.inputStream.read()
                    if (b < 0) return@use
                    val fds = sock.ancillaryFileDescriptors
                    var ok = false
                    if (fds != null && fds.isNotEmpty()) {
                        for (fd in fds) {
                            try {
                                ParcelFileDescriptor.dup(fd).use { dupPfd ->
                                    if (protect(dupPfd.fd)) {
                                        ok = true
                                    }
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "protect(fd) error", e)
                            } finally {
                                runCatching { Os.close(fd) }
                            }
                        }
                    }
                    sock.outputStream.write(if (ok) 1 else 0)
                    sock.outputStream.flush()
                }
            } catch (_: Exception) {
                // Individual socket timeout/close — keep server running
            }
        }
    }

    private fun connectControlSocket(sockPath: String) {
        val sock = LocalSocket()
        var connected = false
        repeat(20) {
            try {
                sock.connect(LocalSocketAddress(sockPath, LocalSocketAddress.Namespace.FILESYSTEM))
                connected = true
                return@repeat
            } catch (_: Exception) {
                Thread.sleep(50)
            }
        }
        if (!connected) {
            sock.close()
            throw IllegalStateException("Could not connect to engine control socket")
        }

        controlSocket = sock
        controlWriter = BufferedWriter(OutputStreamWriter(sock.outputStream))

        controlReadJob = scope.launch {
            try {
                BufferedReader(InputStreamReader(sock.inputStream)).use { reader ->
                    var line: String? = null
                    var lastNotifActive: Boolean? = null
                    var lastNotifBlackout: Boolean? = null
                    while (running.get() && reader.readLine().also { line = it } != null) {
                        val raw = line ?: continue
                        runCatching {
                            val stats = EngineStats.fromJson(JSONObject(raw))
                            SimStateBus.updateStats(stats)
                            overlayManager?.updateStats(stats)
                            if (lastNotifActive != stats.impairmentActive || lastNotifBlackout != stats.blackoutActive) {
                                lastNotifActive = stats.impairmentActive
                                lastNotifBlackout = stats.blackoutActive
                                updateNotification(stats)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Socket closed on shutdown
            }
        }
    }

    private fun applyConfig(config: ImpairmentConfig) {
        if (config.enabled) {
            SimStateBus.updateArmedConfig(config)
        }
        if (!running.get()) return
        fastCmdExecutor.execute {
            sendConfigToEngine(config)
        }
    }

    private fun toggleArmedPreset() {
        val current = SimStateBus.stats.value
        if (current.impairmentActive) {
            applyConfig(ImpairmentConfig.normal())
        } else {
            val armed = prefs.getActiveConfigForSelectedPreset()
            applyConfig(armed.copy(enabled = true))
        }
    }

    private fun sendConfigToEngine(config: ImpairmentConfig) {
        val payload = JSONObject().apply {
            put("cmd", "set_config")
            put("config", config.toJson())
        }.toString()

        synchronized(controlWriteLock) {
            runCatching {
                controlWriter?.apply {
                    write(payload)
                    newLine()
                    flush()
                }
            }.onFailure {
                Log.w(TAG, "Failed writing config to engine", it)
            }
        }
    }

    private fun refreshOverlay() {
        val shouldShow = running.get() && prefs.isOverlayEnabled() && Settings.canDrawOverlays(this)
        if (shouldShow) {
            overlayManager?.show(prefs.getOverlayStyle(), SimStateBus.stats.value)
        } else {
            overlayManager?.hide()
        }
    }

    private fun stopVpnEngine() {
        running.set(false)
        overlayManager?.hide()

        synchronized(controlWriteLock) {
            runCatching {
                controlWriter?.apply {
                    write("{\"cmd\":\"stop\"}")
                    newLine()
                    flush()
                }
            }
            runCatching { controlWriter?.close() }
            controlWriter = null
        }
        runCatching { controlSocket?.close() }
        controlSocket = null

        controlReadJob?.cancel()
        protectJob?.cancel()
        stderrJob?.cancel()

        runCatching { protectServer?.close() }
        protectServer = null

        runCatching { engineProcess?.destroy() }
        engineProcess = null

        runCatching { tunPfd?.close() }
        tunPfd = null

        SimStateBus.updateStats(
            EngineStats(
                vpnRunning = false,
                statusMessage = "Engine stopped — normal device network"
            )
        )

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "FieldNet Sim Engine",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the local network simulator and floating button active"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(stats: EngineStats) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(stats))
    }

    private fun buildNotification(stats: EngineStats): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val restoreIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, FieldNetVpnService::class.java).setAction(ACTION_RESTORE_NORMAL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, FieldNetVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = when {
            stats.blackoutActive -> "BLACKOUT ACTIVE (${formatMs(stats.remainingRecoverMs)})"
            stats.impairmentActive -> "SIMULATING: ${stats.presetName}"
            else -> "FieldNet Sim — Normal Speed"
        }
        val text = when {
            stats.blackoutActive -> "Wi-Fi stays connected. Tap Restore Normal anytime."
            stats.impairmentActive -> "Bad-network test active. Tap Restore Normal anytime."
            else -> "Ready. Tap the floating button to test bad signal."
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Restore Normal", restoreIntent)
            .addAction(0, "Stop Engine", stopIntent)
            .build()
    }

    companion object {
        private const val TAG = "FieldNetVpnService"
        private const val CHANNEL_ID = "fieldnetsim_engine"
        private const val NOTIFICATION_ID = 4201

        const val ACTION_START = "com.fieldnetsim.app.action.START"
        const val ACTION_STOP = "com.fieldnetsim.app.action.STOP"
        const val ACTION_APPLY_CONFIG = "com.fieldnetsim.app.action.APPLY_CONFIG"
        const val ACTION_RESTORE_NORMAL = "com.fieldnetsim.app.action.RESTORE_NORMAL"
        const val ACTION_TOGGLE_ARMED = "com.fieldnetsim.app.action.TOGGLE_ARMED"
        const val ACTION_UPDATE_OVERLAY = "com.fieldnetsim.app.action.UPDATE_OVERLAY"
        const val EXTRA_CONFIG_JSON = "extra_config_json"

        fun sendStart(context: Context) {
            val intent = Intent(context, FieldNetVpnService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun sendStop(context: Context) {
            val intent = Intent(context, FieldNetVpnService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun sendApplyConfig(context: Context, config: ImpairmentConfig) {
            val intent = Intent(context, FieldNetVpnService::class.java).apply {
                action = ACTION_APPLY_CONFIG
                putExtra(EXTRA_CONFIG_JSON, config.toJson().toString())
            }
            context.startService(intent)
        }

        fun sendRestoreNormal(context: Context) {
            val intent = Intent(context, FieldNetVpnService::class.java).setAction(ACTION_RESTORE_NORMAL)
            context.startService(intent)
        }

        fun sendUpdateOverlay(context: Context) {
            val intent = Intent(context, FieldNetVpnService::class.java).setAction(ACTION_UPDATE_OVERLAY)
            context.startService(intent)
        }
    }
}
