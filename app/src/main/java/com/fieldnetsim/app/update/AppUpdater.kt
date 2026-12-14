package com.fieldnetsim.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.fieldnetsim.app.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseManifest(
    val versionCode: Int,
    val versionName: String,
    val changelog: String,
    val arm64Url: String,
    val armeabiUrl: String,
    val universalUrl: String
) {
    fun bestApkUrlForDevice(supportedAbis: Array<String> = Build.SUPPORTED_ABIS): String {
        val abis = supportedAbis.toList()
        return when {
            abis.contains("arm64-v8a") && arm64Url.isNotBlank() -> arm64Url
            abis.contains("armeabi-v7a") && armeabiUrl.isNotBlank() -> armeabiUrl
            universalUrl.isNotBlank() -> universalUrl
            arm64Url.isNotBlank() -> arm64Url
            else -> armeabiUrl
        }
    }

    fun isNewerThan(currentVersionCode: Int): Boolean = versionCode > currentVersionCode

    companion object {
        fun fromJson(raw: String): ReleaseManifest {
            val obj = JSONObject(raw)
            return ReleaseManifest(
                versionCode = obj.optInt("versionCode", 0),
                versionName = obj.optString("versionName", "1.0.0"),
                changelog = obj.optString("changelog", "Bug fixes and improvements."),
                arm64Url = obj.optString("arm64Url", ""),
                armeabiUrl = obj.optString("armeabiUrl", ""),
                universalUrl = obj.optString("universalUrl", "")
            )
        }
    }
}

sealed class UpdateUiState {
    data object Idle : UpdateUiState()
    data object Checking : UpdateUiState()
    data class UpToDate(val currentVersion: String) : UpdateUiState()
    data class UpdateAvailable(val release: ReleaseManifest) : UpdateUiState()
    data class Downloading(val release: ReleaseManifest, val percent: Int) : UpdateUiState()
    data class ReadyToInstall(val release: ReleaseManifest, val apkFile: File) : UpdateUiState()
    data class Error(val message: String) : UpdateUiState()
}

object AppUpdater {
    const val MANIFEST_URL =
        "https://github.com/cgfxxxnjft/field-net-sim/releases/latest/download/latest.json"

    fun checkLatestRelease(): ReleaseManifest {
        val conn = openFollowingRedirects(MANIFEST_URL)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Update server returned HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return ReleaseManifest.fromJson(body)
        } finally {
            conn.disconnect()
        }
    }

    fun downloadApk(
        context: Context,
        url: String,
        onProgress: (Int) -> Unit
    ): File {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(updatesDir, "FieldNetSim-update.apk")
        val temp = File(updatesDir, "FieldNetSim-update.apk.part")
        if (temp.exists()) temp.delete()

        val conn = openFollowingRedirects(url)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("APK download failed (HTTP $code)")
            }
            val totalBytes = conn.contentLengthLong
            var downloaded = 0L
            var lastPct = -1

            conn.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (totalBytes > 0) {
                            val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                    output.flush()
                }
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            onProgress(100)
            return target
        } finally {
            conn.disconnect()
        }
    }

    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun launchApkInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    fun currentVersionLabel(): String = "v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"

    private fun openFollowingRedirects(startUrl: String, maxHops: Int = 6): HttpURLConnection {
        var currentUrl = startUrl
        repeat(maxHops) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "FieldNetSim/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Redirect missing Location header")
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects while checking update")
    }
}
