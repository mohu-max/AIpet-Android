package com.aipet.android.network

import com.aipet.android.BuildConfig
import com.aipet.android.monitor.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class UpdateCheckState(
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val isChecking: Boolean = false,
    val hasUpdate: Boolean = false,
    val latestVersion: String = "",
    val releaseNotes: String = "",
    val primaryBlogUrl: String = UpdateChecker.DEFAULT_CN_DOWNLOAD_URL,
    val githubHtmlUrl: String = UpdateChecker.DEFAULT_GITHUB_RELEASES_URL,
    val hasCheckedOnce: Boolean = false
) {
    /**
     * 按当前界面语言分流下载地址：
     * - 中文界面 (zh)：优先打开免翻墙博客直链页（主源 `url`，兜底 `https://22339999.xyz/aipet/`）
     * - 英文界面 (en)：打开 GitHub Releases（备源拿到的 `html_url`，兜底 `releases/latest`）
     */
    fun resolveDownloadUrl(isEnglish: Boolean): String {
        return if (isEnglish) {
            githubHtmlUrl.ifBlank { UpdateChecker.DEFAULT_GITHUB_RELEASES_URL }
        } else {
            primaryBlogUrl.ifBlank { UpdateChecker.DEFAULT_CN_DOWNLOAD_URL }
        }
    }
}

enum class UpdateCheckOutcome {
    UPDATE_AVAILABLE,
    UP_TO_DATE,
    FAILED,
    SKIPPED_BUSY
}

data class UpdateCheckResult(
    val outcome: UpdateCheckOutcome,
    val latestVersion: String = ""
)

/**
 * 双源容灾版本更新检测器：
 * 1. 优先请求国内免翻墙动态镜像接口 `https://22339999.xyz/aipet/version.json`（超时 8 秒）；
 * 2. 若主源网络失败或解析异常，自动静默回退 GitHub Releases API `https://api.github.com/repos/mohu-max/AIpet-Android/releases/latest`；
 * 3. 启动静默检测遇网络错误不弹窗不打扰；手动检查时向 UI 返回精确状态。
 */
class UpdateChecker {

    companion object {
        const val GITHUB_REPO = "mohu-max/AIpet-Android"
        const val PRIMARY_VERSION_URL = "https://22339999.xyz/aipet/version.json"
        const val DEFAULT_CN_DOWNLOAD_URL = "https://22339999.xyz/aipet/"
        const val GITHUB_LATEST_API_URL = "https://api.github.com/repos/$GITHUB_REPO/releases/latest"
        const val DEFAULT_GITHUB_RELEASES_URL = "https://github.com/$GITHUB_REPO/releases/latest"

        private val USER_AGENT = "AIpet-Android/${BuildConfig.VERSION_NAME} (Android)"

        /**
         * 语义化版本号比较：自动剥离前导 `v` / `V` 与预发布后缀，按数字段逐段比较。
         * 当 remote > local 时返回 true。
         */
        fun isRemoteNewer(remoteRaw: String, localRaw: String): Boolean {
            val remote = normalizeVersion(remoteRaw)
            val local = normalizeVersion(localRaw)
            if (remote.isEmpty() || local.isEmpty()) return false

            val remoteCore = remote.substringBefore('-').substringBefore('+')
            val localCore = local.substringBefore('-').substringBefore('+')

            val rParts = remoteCore.split('.').map { it.toIntOrNull() ?: 0 }
            val lParts = localCore.split('.').map { it.toIntOrNull() ?: 0 }
            val maxLen = maxOf(rParts.size, lParts.size)
            for (i in 0 until maxLen) {
                val r = rParts.getOrElse(i) { 0 }
                val l = lParts.getOrElse(i) { 0 }
                if (r != l) return r > l
            }

            // If numeric parts are equal, a stable release is newer than a pre-release
            val remoteIsPre = remote.contains('-')
            val localIsPre = local.contains('-')
            return !remoteIsPre && localIsPre
        }

        fun normalizeVersion(raw: String): String {
            return raw.trim().removePrefix("v").removePrefix("V").trim()
        }
    }

    private data class RemoteReleaseInfo(
        val version: String,
        val notes: String,
        val primaryBlogUrl: String,
        val githubHtmlUrl: String
    )

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val checkingLock = AtomicBoolean(false)

    private val _state = MutableStateFlow(UpdateCheckState())
    val state: StateFlow<UpdateCheckState> = _state.asStateFlow()

    suspend fun checkForUpdate(isManual: Boolean): UpdateCheckResult {
        if (!checkingLock.compareAndSet(false, true)) {
            return UpdateCheckResult(UpdateCheckOutcome.SKIPPED_BUSY)
        }

        _state.update { it.copy(isChecking = true) }
        try {
            val release = withContext(Dispatchers.IO) {
                fetchFromPrimaryMirror() ?: fetchFromGitHubFallback()
            }

            if (release == null) {
                _state.update { it.copy(isChecking = false) }
                if (isManual) {
                    AppLogger.w("手动检查更新失败（主源与 GitHub 备源均不可达）")
                }
                return UpdateCheckResult(UpdateCheckOutcome.FAILED)
            }

            val currentVer = normalizeVersion(BuildConfig.VERSION_NAME)
            val remoteVer = normalizeVersion(release.version)
            val hasNewer = isRemoteNewer(remoteVer, currentVer)

            _state.update {
                it.copy(
                    currentVersion = BuildConfig.VERSION_NAME,
                    isChecking = false,
                    hasUpdate = hasNewer,
                    latestVersion = remoteVer,
                    releaseNotes = release.notes,
                    primaryBlogUrl = release.primaryBlogUrl.ifBlank { DEFAULT_CN_DOWNLOAD_URL },
                    githubHtmlUrl = release.githubHtmlUrl.ifBlank { DEFAULT_GITHUB_RELEASES_URL },
                    hasCheckedOnce = true
                )
            }

            if (hasNewer) {
                AppLogger.i("检测到新版本 v$remoteVer（当前 v$currentVer）")
                return UpdateCheckResult(UpdateCheckOutcome.UPDATE_AVAILABLE, remoteVer)
            } else {
                if (isManual) {
                    AppLogger.i("当前已是最新版本 v$currentVer")
                }
                return UpdateCheckResult(UpdateCheckOutcome.UP_TO_DATE, remoteVer)
            }
        } finally {
            checkingLock.set(false)
            _state.update { if (it.isChecking) it.copy(isChecking = false) else it }
        }
    }

    private fun fetchFromPrimaryMirror(): RemoteReleaseInfo? {
        return runCatching {
            val request = Request.Builder()
                .url(PRIMARY_VERSION_URL)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string()?.trim().orEmpty()
                if (body.isEmpty()) return null

                val root = JSONObject(body)
                val androidObj = root.optJSONObject("android") ?: return null
                val version = normalizeVersion(androidObj.optString("version", ""))
                if (version.isEmpty()) return null

                val url = androidObj.optString("url", "").trim().ifEmpty { DEFAULT_CN_DOWNLOAD_URL }
                val notes = androidObj.optString("notes", "").trim()
                RemoteReleaseInfo(
                    version = version,
                    notes = notes,
                    primaryBlogUrl = url,
                    githubHtmlUrl = DEFAULT_GITHUB_RELEASES_URL
                )
            }
        }.getOrNull()
    }

    private fun fetchFromGitHubFallback(): RemoteReleaseInfo? {
        return runCatching {
            val request = Request.Builder()
                .url(GITHUB_LATEST_API_URL)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/vnd.github+json")
                .get()
                .build()

            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string()?.trim().orEmpty()
                if (body.isEmpty()) return null

                val root = JSONObject(body)
                val tag = normalizeVersion(root.optString("tag_name", ""))
                if (tag.isEmpty()) return null

                val htmlUrl = root.optString("html_url", "").trim().ifEmpty { DEFAULT_GITHUB_RELEASES_URL }
                val notes = root.optString("body", "").trim()
                RemoteReleaseInfo(
                    version = tag,
                    notes = notes,
                    primaryBlogUrl = DEFAULT_CN_DOWNLOAD_URL,
                    githubHtmlUrl = htmlUrl
                )
            }
        }.getOrNull()
    }
}
