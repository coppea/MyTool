package cn.coppea.mytool.feature.ghpic

import android.content.Context
import cn.coppea.mytool.core.registry.FeatureId
import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.core.security.SecureStorageUnavailable
import cn.coppea.mytool.core.security.StoreCorrupt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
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
    private val opsMutex = Mutex()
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
        GhpicUrls.validateUrlTemplate(rawUrlTpl)?.let {
            return Result.failure(IllegalArgumentException(it))
        }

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
            val prev = _state.value.config
            val next = GhpicConfig(
                token = token,
                owner = owner,
                repo = repo,
                branch = branch,
                dir = dir,
                urlTpl = urlTpl,
            )
            val urlBaseChanged = prev.owner != next.owner ||
                prev.repo != next.repo ||
                prev.effectiveBranch != next.effectiveBranch ||
                prev.effectiveUrlTpl != next.effectiveUrlTpl

            var itemsToPersist: List<GhpicHistoryItem>? = null
            _state.update { st ->
                val updatedItems = if (urlBaseChanged && st.items.isNotEmpty()) {
                    st.items.map { item ->
                        if (item.path.isNotBlank()) item.copy(url = next.urlFor(item.path)) else item
                    }
                } else {
                    st.items
                }
                itemsToPersist = if (urlBaseChanged && updatedItems !== st.items && st.historyError == null) {
                    updatedItems
                } else {
                    null
                }
                st.copy(config = next, configError = null, items = updatedItems)
            }
            itemsToPersist?.let { refreshed ->
                runCatching { historyStorage.saveItems(refreshed) }
            }
            Result.success(next)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun clearConfig(): Result<Unit> {
        if (!opsMutex.tryLock()) {
            return Result.failure(IllegalStateException("当前有上传或删除任务进行中，请稍后再清空"))
        }
        return try {
            scoped.clear()
            _state.update { it.copy(config = GhpicConfig(), configError = null) }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            opsMutex.unlock()
        }
    }

    fun setCompress(enabled: Boolean) {
        historyStorage.setCompress(enabled)
        _state.update { it.copy(compress = enabled) }
    }

    fun setCopyFormat(format: GhpicCopyFormat) {
        historyStorage.setCopyFormat(format)
        _state.update { it.copy(copyFormat = format) }
    }

    suspend fun <T> uploadSources(
        sources: List<T>,
        prepare: suspend (T, Boolean) -> GhpicPreparedImage,
    ): GhpicBatchSummary {
        val cfg = _state.value.config
        if (!cfg.isReady || sources.isEmpty()) {
            return GhpicBatchSummary(
                uploaded = 0,
                existed = 0,
                failed = if (!cfg.isReady) sources.size else 0,
                urls = emptyList(),
                lastUrl = null,
                lastError = if (!cfg.isReady) "请先配置图传仓库与 Token" else null,
            )
        }
        if (!opsMutex.tryLock()) {
            return GhpicBatchSummary(
                uploaded = 0,
                existed = 0,
                failed = sources.size,
                urls = emptyList(),
                lastUrl = null,
                lastError = "当前有其他操作正在进行",
            )
        }

        var uploaded = 0
        var existed = 0
        var failed = 0
        val urls = ArrayList<String>(sources.size)
        var lastError: String? = null

        try {
            val compress = _state.value.compress
            for ((index, source) in sources.withIndex()) {
                _state.update {
                    it.copy(uploadingLabel = "准备 ${index + 1}/${sources.size}")
                }
                val image = try {
                    prepare(source, compress)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                    lastError = e.message ?: "读取图片失败"
                    continue
                }

                _state.update {
                    it.copy(uploadingLabel = "${index + 1}/${sources.size} · ${image.displayLabel}")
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
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                    lastError = e.message ?: "上传失败"
                }
            }
        } finally {
            _state.update { it.copy(uploadingLabel = null) }
            opsMutex.unlock()
        }

        val uniqueUrls = urls.distinct()
        return GhpicBatchSummary(
            uploaded = uploaded,
            existed = existed,
            failed = failed,
            urls = uniqueUrls,
            lastUrl = uniqueUrls.lastOrNull(),
            lastError = lastError,
        )
    }

    suspend fun uploadBatch(images: List<GhpicPreparedImage>): GhpicBatchSummary =
        uploadSources(images) { image, _ -> image }

    suspend fun syncFromRepo(): Result<GhpicSyncResult> {
        val cfg = _state.value.config
        if (!cfg.isReady) {
            return Result.failure(IllegalStateException("请先在图传设置中配置仓库与 Token"))
        }
        if (!opsMutex.tryLock()) {
            return Result.failure(IllegalStateException("当前有其他操作正在进行"))
        }
        _state.update { it.copy(syncing = true) }
        return try {
            val remote = api.listImages(cfg)
            val currentItems = _state.value.items
            val (merged, added) = GhpicUrls.mergeHistory(currentItems, remote) { path ->
                cfg.urlFor(path)
            }
            if (_state.value.historyError == null) {
                persistHistory(merged)
            }
            _state.update {
                it.copy(
                    items = merged,
                    syncing = false,
                )
            }
            Result.success(GhpicSyncResult(total = remote.size, added = added))
        } catch (e: CancellationException) {
            _state.update { it.copy(syncing = false) }
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(syncing = false) }
            Result.failure(e)
        } finally {
            opsMutex.unlock()
        }
    }

    suspend fun delete(item: GhpicHistoryItem): Result<Boolean> {
        val cfg = _state.value.config
        if (!opsMutex.tryLock()) {
            return Result.failure(IllegalStateException("当前有其他操作正在进行"))
        }
        _state.update { it.copy(deleting = true) }
        var deletedRemote = item.sha.isNotBlank()
        return try {
            if (deletedRemote) {
                if (!cfg.isReady) {
                    return Result.failure(IllegalStateException("请先配置图传仓库与 Token"))
                }
                try {
                    api.deleteImage(cfg, item.path, item.sha)
                } catch (e: GhpicApiException) {
                    if (e.status == 404) {
                        deletedRemote = false
                    } else {
                        throw e
                    }
                }
            }
            removeHistoryItem(item.path)
            Result.success(deletedRemote)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            _state.update { it.copy(deleting = false) }
            opsMutex.unlock()
        }
    }

    suspend fun deleteBatch(items: List<GhpicHistoryItem>): GhpicBatchDeleteSummary {
        if (items.isEmpty() || !opsMutex.tryLock()) {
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
                        try {
                            api.deleteImage(cfg, item.path, item.sha)
                            deletedRemote++
                        } catch (e: GhpicApiException) {
                            if (e.status == 404) {
                                removedLocal++
                            } else {
                                throw e
                            }
                        }
                    } else {
                        removedLocal++
                    }
                    removeHistoryItem(item.path)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                    lastError = e.message ?: "删除失败"
                }
            }
        } finally {
            _state.update { it.copy(batchDeletingLabel = null) }
            opsMutex.unlock()
        }

        return GhpicBatchDeleteSummary(
            deletedRemote = deletedRemote,
            removedLocal = removedLocal,
            failed = failed,
            lastError = lastError,
        )
    }

    private suspend fun removeHistoryItem(path: String) {
        val current = _state.value
        val next = current.items.filterNot { it.path == path }
        _state.update { it.copy(items = next) }
        if (current.historyError == null) {
            runCatching { persistHistory(next) }
        }
    }

    private suspend fun prependHistory(record: GhpicHistoryItem) {
        val current = _state.value
        val existing = current.items.firstOrNull { it.path == record.path }
        val mergedRecord = if (record.sha.isBlank() && existing != null && existing.sha.isNotBlank()) {
            record.copy(sha = existing.sha)
        } else {
            record
        }
        val next = (listOf(mergedRecord) + current.items.filterNot { it.path == mergedRecord.path })
            .take(GhpicConfig.MAX_HISTORY)
        _state.update { it.copy(items = next) }
        if (current.historyError == null) {
            runCatching { persistHistory(next) }
        }
    }

    private suspend fun persistHistory(items: List<GhpicHistoryItem>) {
        withContext(Dispatchers.IO) {
            historyStorage.saveItems(items)
        }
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
