package cn.coppea.mytool.feature.update

import android.content.Context
import cn.coppea.mytool.core.security.SecretStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

interface UpdateLocalPrefs {
    var autoCheck: Boolean
    var lastDownloadId: Long
    var lastDownloadTag: String
}

class SharedPrefsUpdateLocalPrefs(context: Context) : UpdateLocalPrefs {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override var autoCheck: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_CHECK, value).apply()
        }

    override var lastDownloadId: Long
        get() = prefs.getLong(KEY_LAST_DOWNLOAD_ID, -1L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_DOWNLOAD_ID, value).apply()
        }

    override var lastDownloadTag: String
        get() = prefs.getString(KEY_LAST_DOWNLOAD_TAG, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_LAST_DOWNLOAD_TAG, value).apply()
        }

    private companion object {
        const val PREFS_NAME = "mytool_update_prefs"
        const val KEY_AUTO_CHECK = "auto_check"
        const val KEY_LAST_DOWNLOAD_ID = "last_download_id"
        const val KEY_LAST_DOWNLOAD_TAG = "last_download_tag"
    }
}

data class UpdateUiState(
    val hasToken: Boolean = false,
    val configError: String? = null,
    val autoCheck: Boolean = true,
    val localTag: String = "",
    val localBuild: Int? = null,
    val checking: Boolean = false,
    val checkedOnce: Boolean = false,
    val checkError: String? = null,
    val authError: Boolean = false,
    val release: ReleaseInfo? = null,
    val verdict: UpdateVerdict = UpdateVerdict.UNKNOWN,
    val download: ApkDownloadStatus = ApkDownloadStatus(),
) {
    val hasAvailableUpdate: Boolean
        get() = verdict == UpdateVerdict.AVAILABLE && release != null

    val isCurrentReleaseDownloaded: Boolean
        get() = download.phase == ApkDownloadPhase.SUCCESSFUL &&
            release != null &&
            download.tag == release.tag
}

class UpdateStore(
    secretStore: SecretStore,
    private val api: UpdateApi,
    private val downloader: ApkDownloader,
    private val prefs: UpdateLocalPrefs,
    private val localTag: String,
    localVersionCode: Int,
) {
    private val scoped = secretStore.scoped(SCOPE_NAME)
    private var startupCheckDone = false
    private val _state = MutableStateFlow(loadInitialState(localVersionCode))
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private fun loadInitialState(localVersionCode: Int): UpdateUiState {
        val localBuildNum = UpdateLogic.localBuild(localVersionCode, localTag)
        val initialDownload = if (prefs.lastDownloadId > 0L) {
            downloader.queryStatus(prefs.lastDownloadId, prefs.lastDownloadTag)
        } else {
            ApkDownloadStatus()
        }
        return try {
            val token = scoped.get(KEY_TOKEN).orEmpty().trim()
            UpdateUiState(
                hasToken = token.isNotEmpty(),
                autoCheck = prefs.autoCheck,
                localTag = localTag,
                localBuild = localBuildNum,
                download = initialDownload,
            )
        } catch (e: Exception) {
            UpdateUiState(
                hasToken = false,
                configError = e.message ?: "无法读取安全存储中的更新 Token",
                autoCheck = prefs.autoCheck,
                localTag = localTag,
                localBuild = localBuildNum,
                download = initialDownload,
            )
        }
    }

    fun saveToken(rawToken: String): Result<Unit> {
        val clean = rawToken.trim()
        if (clean.isEmpty()) {
            return Result.failure(IllegalArgumentException("请填写 GitHub 只读 Token"))
        }
        return runCatching {
            scoped.set(KEY_TOKEN, clean)
            _state.update {
                it.copy(
                    hasToken = true,
                    configError = null,
                    authError = false,
                    checkError = null,
                )
            }
        }
    }

    fun clearToken(): Result<Unit> = runCatching {
        scoped.clear()
        _state.update {
            it.copy(
                hasToken = false,
                configError = null,
                authError = false,
                checkError = null,
                checkedOnce = false,
                release = null,
                verdict = UpdateVerdict.UNKNOWN,
            )
        }
    }

    fun setAutoCheck(enabled: Boolean) {
        prefs.autoCheck = enabled
        _state.update { it.copy(autoCheck = enabled) }
    }

    suspend fun checkOnStartupIfEnabled() {
        if (startupCheckDone) return
        startupCheckDone = true
        val snapshot = _state.value
        if (!snapshot.hasToken || !snapshot.autoCheck) return
        checkForUpdates(silent = true)
    }

    suspend fun checkForUpdates(silent: Boolean = false): Result<UpdateCheckOutcome> {
        val token = try {
            scoped.get(KEY_TOKEN).orEmpty().trim()
        } catch (e: Exception) {
            val msg = e.message ?: "无法读取安全存储"
            _state.update { it.copy(configError = msg, checkError = if (silent) null else msg) }
            return Result.failure(e)
        }
        if (token.isEmpty()) {
            _state.update {
                it.copy(
                    hasToken = false,
                    authError = !silent,
                    checkError = if (silent) null else "请先配置 GitHub 只读 Token",
                )
            }
            return Result.failure(UpdateApiException("请先配置 GitHub 只读 Token", 401))
        }

        _state.update {
            it.copy(
                checking = true,
                checkError = null,
                authError = false,
            )
        }

        return runCatching { api.fetchLatestRelease(token) }
            .map { release ->
                val resultVerdict = UpdateLogic.verdict(_state.value.localBuild, release.versionCode)
                UpdateCheckOutcome(release = release, verdict = resultVerdict)
            }
            .onSuccess { outcome ->
                refreshDownloadStatus()
                _state.update {
                    it.copy(
                        checking = false,
                        checkedOnce = true,
                        checkError = null,
                        authError = false,
                        release = outcome.release,
                        verdict = outcome.verdict,
                    )
                }
            }
            .onFailure { err ->
                val isAuth = err is UpdateApiException && (err.statusCode == 401 || err.statusCode == 404)
                _state.update {
                    it.copy(
                        checking = false,
                        checkedOnce = true,
                        checkError = if (silent) null else (err.message ?: "检查更新失败"),
                        authError = !silent && isAuth,
                    )
                }
            }
    }

    fun startDownload(): Result<Long> {
        val release = _state.value.release
            ?: return Result.failure(IllegalStateException("请先检查并获取最新版本信息"))
        val token = try {
            scoped.get(KEY_TOKEN).orEmpty().trim()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (token.isEmpty()) {
            return Result.failure(UpdateApiException("请先配置 GitHub 只读 Token", 401))
        }

        val fileName = UpdateLogic.safeApkFileName(release.tag)
        val previousId = prefs.lastDownloadId.takeIf { it > 0L }
        return downloader.enqueue(
            url = release.assetUrl,
            token = token,
            fileName = fileName,
            replaceId = previousId,
        ).onSuccess { newId ->
            prefs.lastDownloadId = newId
            prefs.lastDownloadTag = release.tag
            val status = downloader.queryStatus(newId, release.tag)
            _state.update { it.copy(download = status) }
        }
    }

    fun refreshDownloadStatus() {
        val id = prefs.lastDownloadId
        if (id <= 0L) {
            if (_state.value.download.phase != ApkDownloadPhase.IDLE) {
                _state.update { it.copy(download = ApkDownloadStatus()) }
            }
            return
        }
        val status = downloader.queryStatus(id, prefs.lastDownloadTag)
        _state.update { it.copy(download = status) }
    }

    fun openSystemDownloads(): Boolean = downloader.openSystemDownloads()

    companion object {
        const val SCOPE_NAME = "update"
        const val KEY_TOKEN = "token"
    }
}
