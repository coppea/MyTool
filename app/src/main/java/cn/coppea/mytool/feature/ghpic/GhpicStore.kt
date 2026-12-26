package cn.coppea.mytool.feature.ghpic

import android.content.Context
import cn.coppea.mytool.core.registry.FeatureId
import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.core.security.SecureStorageUnavailable
import cn.coppea.mytool.core.security.StoreCorrupt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface GhpicHistoryStorage {
    fun loadItems(): List<GhpicHistoryItem>
    fun saveItems(items: List<GhpicHistoryItem>)
    fun getCompress(): Boolean
    fun setCompress(value: Boolean)
    fun getCopyFormat(): GhpicCopyFormat = GhpicCopyFormat.URL
    fun setCopyFormat(value: GhpicCopyFormat) {}
}

class SharedPrefsGhpicHistoryStorage(context: Context) : GhpicHistoryStorage {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun loadItems(): List<GhpicHistoryItem> {
        val raw = prefs.getString(KEY_HISTORY, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return json.decodeFromString<List<GhpicHistoryItem>>(raw)
    }

    override fun saveItems(items: List<GhpicHistoryItem>) {
        val encoded = json.encodeToString(items.take(GhpicConfig.MAX_HISTORY))
        check(prefs.edit().putString(KEY_HISTORY, encoded).commit()) {
            "图传历史保存失败"
        }
    }

    override fun getCompress(): Boolean = prefs.getBoolean(KEY_COMPRESS, true)

    override fun setCompress(value: Boolean) {
        prefs.edit().putBoolean(KEY_COMPRESS, value).apply()
    }

    override fun getCopyFormat(): GhpicCopyFormat =
        GhpicCopyFormat.fromWire(prefs.getString(KEY_COPY_FORMAT, null))

    override fun setCopyFormat(value: GhpicCopyFormat) {
        prefs.edit().putString(KEY_COPY_FORMAT, value.wire).apply()
    }

    private companion object {
        const val PREFS_NAME = "mytool_ghpic_prefs"
        const val KEY_HISTORY = "history_json"
        const val KEY_COMPRESS = "compress_webp"
        const val KEY_COPY_FORMAT = "copy_format"
    }
}

class GhpicStore(
    secretStore: SecretStore,
    private val api: GhpicApi,
    private val historyStorage: GhpicHistoryStorage,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val scoped = secretStore.scoped(FeatureId.GHPIC.key)
    private val _state = MutableStateFlow(GhpicUiState())
    val state: StateFlow<GhpicUiState> = _state.asStateFlow()

    init {
        reloadAll()
    }

    fun reloadAll() {
        var config = GhpicConfig()
        var configError: String? = null
        try {
            val token = scoped.get(KEY_TOKEN).orEmpty()
            val owner = scoped.get(KEY_OWNER).orEmpty()
            val repo = scoped.get(KEY_REPO).orEmpty()
            val branch = scoped.get(KEY_BRANCH).orEmpty().ifBlank { GhpicConfig.DEFAULT_BRANCH }
            val dir = scoped.get(KEY_DIR).orEmpty().ifBlank { GhpicConfig.DEFAULT_DIR }
            val urlTpl = scoped.get(KEY_URL_TPL).orEmpty().ifBlank { GhpicConfig.DEFAULT_URL_TEMPLATE }
            config = GhpicConfig(
                token = token,
                owner = owner,
                repo = repo,
                branch = branch,
                dir = dir,
                urlTpl = urlTpl,
            )
        } catch (e: StoreCorrupt) {
            configError = e.message
        } catch (e: SecureStorageUnavailable) {
            configError = e.message
        }

        var items: List<GhpicHistoryItem> = emptyList()
        var historyError: String? = null
        try {
            items = historyStorage.loadItems()
        } catch (_: Exception) {
            historyError = "本地历史读取失败，已保护原数据"
        }

        _state.value = GhpicUiState(
            config = config,
            configError = configError,
            items = items,
            historyError = historyError,
            compress = runCatching { historyStorage.getCompress() }.getOrDefault(true),
            copyFormat = runCatching { historyStorage.getCopyFormat() }.getOrDefault(GhpicCopyFormat.URL),
        )
    }

    fun saveConfig(
        rawToken: String,
        rawOwner: String,
        rawRepo: String,
        rawBranch: String,
        rawDir: String,
        rawUrlTpl: String,
    ): Result<GhpicConfig> {
        val token = rawToken.trim()
        val owner = rawOwner.trim()
        val repo = rawRepo.trim()
        val branch = rawBranch.trim().ifBlank { GhpicConfig.DEFAULT_BRANCH }
        val dir = GhpicUrls.normalizeDir(rawDir).ifBlank { GhpicConfig.DEFAULT_DIR }
        val urlTpl = rawUrlTpl.trim().ifBlank { GhpicConfig.DEFAULT_URL_TEMPLATE }

        if (token.isBlank()) return Result.failure(IllegalArgumentException("请填写 GitHub Token"))
        if (owner.isBlank()) return Result.failure(IllegalArgumentException("请填写仓库用户名"))
        if (repo.isBlank()) return Result.failure(IllegalArgumentException("请填写仓库名称"))

        return try {
            scoped.writeAtomic(
                mapOf(
                    KEY_TOKEN to token,
                    KEY_OWNER to owner,
                    KEY_REPO to repo,
                    KEY_BRANCH to branch,
                    KEY_DIR to dir,
                    KEY_URL_TPL to urlTpl,
                ),
            )
            val next = GhpicConfig(
                token = token,
                owner = owner,
                repo = repo,
                branch = branch,
                dir = dir,
                urlTpl = urlTpl,
            )
            _state.update { it.copy(config = next, configError = null) }
            Result.success(next)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun clearConfig(): Result<Unit> = try {
        scoped.clear()
        _state.update { it.copy(config = GhpicConfig(), configError = null) }
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    fun setCompress(enabled: Boolean) {
        historyStorage.setCompress(enabled)
        _state.update { it.copy(compress = enabled) }
    }

    fun setCopyFormat(format: GhpicCopyFormat) {
        historyStorage.setCopyFormat(format)
        _state.update { it.copy(copyFormat = format) }
    }

    suspend fun uploadBatch(images: List<GhpicPreparedImage>): GhpicBatchSummary {
        val cfg = _state.value.config
        if (!cfg.isReady || images.isEmpty()) {
            return GhpicBatchSummary(
                uploaded = 0,
                existed = 0,
                failed = if (!cfg.isReady) images.size else 0,
                urls = emptyList(),
                lastUrl = null,
                lastError = if (!cfg.isReady) "请先配置图传仓库与 Token" else null,
            )
        }

        var uploaded = 0
        var existed = 0
        var failed = 0
        val urls = ArrayList<String>(images.size)
        var lastError: String? = null

        try {
            for ((index, image) in images.withIndex()) {
                _state.update {
                    it.copy(uploadingLabel = "${index + 1}/${images.size} · ${image.displayLabel}")
                }
                try {
                    val result = api.uploadImage(cfg, image.bytes, image.fileName)
                    if (result.existed) existed++ else uploaded++
                    if (result.url.isNotBlank()) urls.add(result.url)

                    val record = GhpicHistoryItem(
                        path = result.path,
                        name = result.name,
                        url = result.url,
                        sha = result.sha,
                        size = result.size,
                        uploadedAt = clock(),
                    )
                    prependHistory(record)
                } catch (e: Exception) {
                    failed++
                    lastError = e.message ?: "上传失败"
                }
            }
        } finally {
            _state.update { it.copy(uploadingLabel = null) }
        }

        return GhpicBatchSummary(
            uploaded = uploaded,
            existed = existed,
            failed = failed,
            urls = urls,
            lastUrl = urls.lastOrNull(),
            lastError = lastError,
        )
    }

    suspend fun syncFromRepo(): Result<GhpicSyncResult> {
        val cfg = _state.value.config
        if (!cfg.isReady) {
            return Result.failure(IllegalStateException("请先在图传设置中配置仓库与 Token"))
        }
        if (_state.value.syncing) {
            return Result.failure(IllegalStateException("正在同步中"))
        }
        _state.update { it.copy(syncing = true) }
        return try {
            val remote = api.listImages(cfg)
            val currentItems = _state.value.items
            val (merged, added) = GhpicUrls.mergeHistory(currentItems, remote) { path ->
                cfg.urlFor(path)
            }
            if (_state.value.historyError == null) {
                historyStorage.saveItems(merged)
            }
            _state.update {
                it.copy(
                    items = merged,
                    syncing = false,
                )
            }
            Result.success(GhpicSyncResult(total = remote.size, added = added))
        } catch (e: Exception) {
            _state.update { it.copy(syncing = false) }
            Result.failure(e)
        }
    }

    suspend fun delete(item: GhpicHistoryItem): Result<Boolean> {
        val cfg = _state.value.config
        val deletedRemote = item.sha.isNotBlank()
        return try {
            if (deletedRemote) {
                if (!cfg.isReady) {
                    return Result.failure(IllegalStateException("请先配置图传仓库与 Token"))
                }
                api.deleteImage(cfg, item.path, item.sha)
            }
            removeHistoryItem(item.path)
            Result.success(deletedRemote)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteBatch(items: List<GhpicHistoryItem>): GhpicBatchDeleteSummary {
        if (items.isEmpty() || _state.value.batchDeletingLabel != null) {
            return GhpicBatchDeleteSummary(0, 0, 0, null)
        }
        val cfg = _state.value.config
        var deletedRemote = 0
        var removedLocal = 0
        var failed = 0
        var lastError: String? = null

        try {
            for ((index, item) in items.withIndex()) {
                _state.update { it.copy(batchDeletingLabel = "${index + 1}/${items.size}") }
                try {
                    val isRemote = item.sha.isNotBlank()
                    if (isRemote) {
                        if (!cfg.isReady) {
                            throw IllegalStateException("请先配置图传仓库与 Token")
                        }
                        api.deleteImage(cfg, item.path, item.sha)
                        deletedRemote++
                    } else {
                        removedLocal++
                    }
                    removeHistoryItem(item.path)
                } catch (e: Exception) {
                    failed++
                    lastError = e.message ?: "删除失败"
                }
            }
        } finally {
            _state.update { it.copy(batchDeletingLabel = null) }
        }

        return GhpicBatchDeleteSummary(
            deletedRemote = deletedRemote,
            removedLocal = removedLocal,
            failed = failed,
            lastError = lastError,
        )
    }

    private fun removeHistoryItem(path: String) {
        val current = _state.value
        val next = current.items.filterNot { it.path == path }
        if (current.historyError == null) {
            historyStorage.saveItems(next)
        }
        _state.update { it.copy(items = next) }
    }

    private fun prependHistory(record: GhpicHistoryItem) {
        val current = _state.value
        val next = (listOf(record) + current.items.filterNot { it.path == record.path })
            .take(GhpicConfig.MAX_HISTORY)
        if (current.historyError == null) {
            runCatching { historyStorage.saveItems(next) }
        }
        _state.update { it.copy(items = next) }
    }

    private companion object {
        const val KEY_TOKEN = "token"
        const val KEY_OWNER = "owner"
        const val KEY_REPO = "repo"
        const val KEY_BRANCH = "branch"
        const val KEY_DIR = "dir"
        const val KEY_URL_TPL = "url_tpl"
    }
}
