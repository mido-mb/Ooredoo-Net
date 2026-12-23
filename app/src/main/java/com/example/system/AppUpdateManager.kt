package com.example.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val versionCode: Int?,
    val versionName: String,
    val changelog: String,
    val downloadUrl: String,
)

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpToDate(val currentVersion: String) : UpdateCheckState
    data class Available(val info: AppUpdateInfo) : UpdateCheckState
    data class NotConfigured(val currentVersion: String) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}

/**
 * Real HTTPS in-app update checker supporting either:
 * 1) Custom JSON manifest: {"versionCode": 2, "versionName": "2.0", "downloadUrl": "https://...", "changelog": "..."}
 * 2) GitHub Releases API latest endpoint: https://api.github.com/repos/OWNER/REPO/releases/latest
 *
 * Opens validated HTTPS download URLs via system Intent.ACTION_VIEW for Google Play policy compliance
 * (no dynamic code loading and no high-risk REQUEST_INSTALL_PACKAGES sideloading).
 */
class AppUpdateManager(private val context: Context) {      companion object {         /** Fixed update source. Shown locked in settings; users cannot change it. */         const val UPDATE_REPOSITORY = "mido-mb/Ooredoo-Net"         const val UPDATE_FEED_URL =             "https://api.github.com/repos/mido-mb/Ooredoo-Net/releases/latest"     }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    val currentVersionName: String get() = BuildConfig.VERSION_NAME
    val currentVersionCode: Int get() = BuildConfig.VERSION_CODE

    fun isValidHttpsUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val uri = try {
            Uri.parse(trimmed)
        } catch (_: Exception) {
            return false
        }
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }

    suspend fun checkForUpdate(): UpdateCheckState = withContext(Dispatchers.IO) {
        val trimmed = UPDATE_FEED_URL
        if (trimmed.isEmpty()) {
            return@withContext UpdateCheckState.NotConfigured(
                currentVersion = "$currentVersionName ($currentVersionCode)",
            )
        }
        if (!isValidHttpsUrl(trimmed)) {
            return@withContext UpdateCheckState.Error(
                message = "الرابط يجب أن يبدأ بـ https:// ويكون صالحاً",
            )
        }

        try {
            val request = Request.Builder()
                .url(trimmed)
                .header("Accept", "application/json, application/vnd.github+json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext UpdateCheckState.Error(
                        message = "تعذّر الوصول لخادم التحديثات (HTTP ${response.code})",
                    )
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return@withContext UpdateCheckState.Error("استجابة فارغة من خادم التحديثات")
                }
                val json = JSONObject(body)
                val parsed = parseUpdatePayload(json)
                    ?: return@withContext UpdateCheckState.Error("صيغة ملف التحديث غير صحيحة")

                if (!isValidHttpsUrl(parsed.downloadUrl)) {
                    return@withContext UpdateCheckState.Error("رابط تنزيل التحديث غير آمن أو مفقود")
                }

                val isNewer = when {
                    parsed.versionCode != null -> parsed.versionCode > currentVersionCode
                    else -> isRemoteVersionNewer(parsed.versionName, currentVersionName)
                }

                if (isNewer) {
                    UpdateCheckState.Available(parsed)
                } else {
                    UpdateCheckState.UpToDate("$currentVersionName ($currentVersionCode)")
                }
            }
        } catch (e: Exception) {
            UpdateCheckState.Error(
                message = "فشل الاتصال بالخادم — تحقق من الإنترنت والرابط",
            )
        }
    }

    fun openDownloadUrl(url: String): Boolean {
        if (!isValidHttpsUrl(url)) return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun parseUpdatePayload(json: JSONObject): AppUpdateInfo? {
        // Format A: GitHub Releases API
        if (json.has("tag_name")) {
            val tag = json.optString("tag_name").trim().removePrefix("v").removePrefix("V")
            if (tag.isBlank()) return null
            val changelog = json.optString("body").trim()
            var downloadUrl = json.optString("html_url").trim()
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val assetUrl = asset.optString("browser_download_url").trim()
                    if (name.endsWith(".apk", ignoreCase = true) && isValidHttpsUrl(assetUrl)) {
                        downloadUrl = assetUrl
                        break
                    }
                }
            }
            if (downloadUrl.isBlank()) return null
            return AppUpdateInfo(
                versionCode = null,
                versionName = tag,
                changelog = changelog,
                downloadUrl = downloadUrl,
            )
        }

        // Format B: Standard JSON manifest
        val versionName = json.optString("versionName").trim()
        val downloadUrl = json.optString("downloadUrl").trim()
        if (downloadUrl.isBlank()) return null
        val versionCode = if (json.has("versionCode") && !json.isNull("versionCode")) {
            json.optInt("versionCode")
        } else {
            null
        }
        val changelog = json.optString("changelog").trim()
        return AppUpdateInfo(
            versionCode = versionCode,
            versionName = versionName.ifBlank { versionCode?.toString() ?: "" },
            changelog = changelog,
            downloadUrl = downloadUrl,
        )
    }

    private fun isRemoteVersionNewer(remote: String, local: String): Boolean {
        val rParts = remote.split(".", "-", "+").mapNotNull { it.toIntOrNull() }
        val lParts = local.split(".", "-", "+").mapNotNull { it.toIntOrNull() }
        if (rParts.isEmpty() || lParts.isEmpty()) return false
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }
}
