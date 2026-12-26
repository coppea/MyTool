package cn.coppea.mytool.feature.bili

import android.content.Context
import cn.coppea.mytool.core.network.BaseUrl
import cn.coppea.mytool.core.registry.FeatureId
import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.core.security.SecureStorageUnavailable
import cn.coppea.mytool.core.security.StoreCorrupt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface BiliLocalStorage {
    fun loadTasks(): List<BiliTask>
    fun saveTasks(tasks: List<BiliTask>)
    fun loadResult(bv: String, p: Int): BiliSummaryResult?
    fun saveResult(result: BiliSummaryResult)
    fun removeResult(bv: String, p: Int)
    fun clearAll()
}

class SharedPrefsBiliLocalStorage(context: Context) : BiliLocalStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences("mytool_bili_local", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun loadTasks(): List<BiliTask> {
        val raw = prefs.getString(KEY_TASKS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<BiliTask>>(raw) }.getOrDefault(emptyList())
    }

    override fun saveTasks(tasks: List<BiliTask>) {
        prefs.edit()
            .putString(KEY_TASKS, json.encodeToString(tasks.take(BiliRefs.MAX_TASKS)))
            .apply()
    }

    override fun loadResult(bv: String, p: Int): BiliSummaryResult? {
        val map = loadResultMap()
        return map[BiliRefs.taskKey(bv, p)]
    }

    override fun saveResult(result: BiliSummaryResult) {
        val key = BiliRefs.taskKey(result.bv, result.p)
        val ordered = LinkedHashMap<String, BiliSummaryResult>()
        ordered[key] = result
        for ((k, v) in loadResultMap()) {
            if (k != key && ordered.size < BiliRefs.MAX_CACHED_RESULTS) {
                ordered[k] = v
            }
        }
        prefs.edit()
            .putString(KEY_RESULTS, json.encodeToString(ordered))
            .apply()
    }

    override fun removeResult(bv: String, p: Int) {
        val key = BiliRefs.taskKey(bv, p)
        val map = loadResultMap()
        if (key !in map) return
        val next = LinkedHashMap(map)
        next.remove(key)
        prefs.edit()
            .putString(KEY_RESULTS, json.encodeToString(next))
            .apply()
    }

    override fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun loadResultMap(): Map<String, BiliSummaryResult> {
        val raw = prefs.getString(KEY_RESULTS, null) ?: return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, BiliSummaryResult>>(raw)
        }.getOrDefault(emptyMap())
    }

    private companion object {
        const val KEY_TASKS = "tasks"
        const val KEY_RESULTS = "results"
    }
}

data class BiliUiState(
    val config: BiliConfig = BiliConfig(),
    val configError: String? = null,
    val skipAiSubtitle: Boolean = false,
    val submitting: Boolean = false,
    val submitProgress: String? = null,
    val submitError: String? = null,
    val tasks: List<BiliTask> = emptyList(),
    val checking: Boolean = false,
    val lastSyncAt: Long = 0L,
    val detailKey: String? = null,
    val detailLoading: Boolean = false,
    val detailStage: String? = null,
    val detailError: String? = null,
    val detailResult: BiliSummaryResult? = null,
)

data class BiliSubmitFeedback(
    val ok: Boolean,
    val message: String,
    val openDetail: Pair<String, Int>? = null,
)

data class BiliSyncFeedback(
    val changed: Boolean,
    val updatedCount: Int,
    val readyCount: Int,
)

class BiliStore(
    secretStore: SecretStore,
    private val api: BiliApi,
    private val storage: BiliLocalStorage,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val scoped = secretStore.scoped(FeatureId.BILI.key)
    private val _state = MutableStateFlow(BiliUiState(tasks = hydrateTasksFromCache(storage.loadTasks())))
    val state: StateFlow<BiliUiState> = _state.asStateFlow()

    private val shortCache = LinkedHashMap<String, Deferred<Result<BiliRef>>>()
    private var detailSeq = 0L
    private var pendingFreshCheck = false

    init {
        reloadConfig()
    }

    fun reloadConfig() {
        try {
            val base = scoped.get(KEY_BASE).orEmpty()
            val token = scoped.get(KEY_TOKEN).orEmpty()
            val sessdata = scoped.get(KEY_SESSDATA).orEmpty()
            _state.update {
                it.copy(
                    config = BiliConfig(base = base, apiToken = token, sessdata = sessdata),
                    configError = null,
                )
            }
        } catch (e: StoreCorrupt) {
            _state.update { it.copy(configError = e.message) }
        } catch (e: SecureStorageUnavailable) {
            _state.update { it.copy(configError = e.message) }
        }
    }

    fun saveConfig(rawBase: String, rawToken: String, rawSessdata: String): Result<BiliConfig> {
        val trimmedBase = rawBase.trim()
        val normalized = if (trimmedBase.isEmpty()) {
            ""
        } else {
            val parsed = BaseUrl.parse(trimmedBase)
            if (parsed.origin.isEmpty()) {
                return Result.failure(IllegalArgumentException(parsed.message))
            }
            parsed.origin
        }
        val token = rawToken.trim()
        val sessdata = rawSessdata.trim()
        return try {
            scoped.writeAtomic(
                mapOf(
                    KEY_BASE to normalized.ifEmpty { null },
                    KEY_TOKEN to token.ifEmpty { null },
                    KEY_SESSDATA to sessdata.ifEmpty { null },
                ),
            )
            val next = BiliConfig(base = normalized, apiToken = token, sessdata = sessdata)
            _state.update {
                it.copy(
                    config = next,
                    configError = null,
                    submitError = null,
                    skipAiSubtitle = if (sessdata.isEmpty()) false else it.skipAiSubtitle,
                )
            }
            Result.success(next)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun clearConfig(): Result<Unit> = try {
        scoped.clear()
        _state.update {
            it.copy(
                config = BiliConfig(),
                configError = null,
                submitError = null,
                skipAiSubtitle = false,
            )
        }
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun checkLogin(rawBase: String, rawToken: String, rawSessdata: String): Result<BiliLoginCheckResult> {
        val parsed = BaseUrl.parse(rawBase)
        if (parsed.origin.isEmpty()) {
            return Result.failure(IllegalArgumentException(parsed.message))
        }
        val sess = rawSessdata.trim()
        if (sess.isEmpty()) {
            return Result.failure(IllegalArgumentException("先填 SESSDATA"))
        }
        val tempCfg = BiliConfig(base = parsed.origin, apiToken = rawToken.trim(), sessdata = sess)
        return api.checkLogin(tempCfg, sess)
    }

    fun setSkipAiSubtitle(skip: Boolean) {
        _state.update { st ->
            st.copy(skipAiSubtitle = if (st.config.hasSessdata) skip else false)
        }
    }

    suspend fun submitFromText(
        rawText: String,
        emptyMessage: String = "剪贴板为空",
    ): BiliSubmitFeedback {
        val current = _state.value
        if (current.submitting) {
            return BiliSubmitFeedback(ok = false, message = "正在提交上一条任务")
        }
        if (!current.config.isReady) {
            return BiliSubmitFeedback(ok = false, message = "请先配置总结服务地址")
        }
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            _state.update { it.copy(submitError = null) }
            return BiliSubmitFeedback(ok = false, message = emptyMessage)
        }
        val refs = BiliRefs.refsOf(trimmed)
        if (refs.isEmpty()) {
            return BiliSubmitFeedback(ok = false, message = "未识别到 B 站链接")
        }
        val ref = refs.first()
        val hadMultiple = refs.size > 1
        val effectiveSkipAi = current.config.hasSessdata && current.skipAiSubtitle

        _state.update {
            it.copy(
                submitting = true,
                submitProgress = if (ref.isShort) "正在解析短链…" else "正在提交…",
                submitError = null,
            )
        }

        return try {
            submitSingle(current.config, ref, effectiveSkipAi, hadMultiple)
        } finally {
            _state.update {
                it.copy(
                    submitting = false,
                    submitProgress = null,
                )
            }
        }
    }

    private suspend fun submitSingle(
        config: BiliConfig,
        ref: BiliRef,
        skipAi: Boolean,
        hadMultiple: Boolean,
    ): BiliSubmitFeedback {
        val resolved = if (ref.isShort) {
            val r = resolveOnce(ref.shortUrl).getOrElse { err ->
                val msg = err.message ?: "短链解析失败"
                _state.update { it.copy(submitError = msg) }
                return BiliSubmitFeedback(ok = false, message = msg)
            }
            _state.update { it.copy(submitProgress = "正在提交…") }
            r
        } else {
            ref
        }
        if (resolved.bv.isEmpty()) {
            val msg = "链接里没有 BV 号"
            _state.update { it.copy(submitError = msg) }
            return BiliSubmitFeedback(ok = false, message = msg)
        }

        upsertTask(
            BiliTask(
                bv = resolved.bv,
                p = resolved.p,
                state = BiliTaskState.PENDING,
                at = nowMs(),
            ),
        )

        val outcome = api.submitAsync(config, resolved.bv, resolved.p, skipAi).getOrElse { err ->
            val msg = err.message ?: "提交失败"
            _state.update { it.copy(submitError = msg) }
            return BiliSubmitFeedback(ok = false, message = msg)
        }

        _state.update { it.copy(skipAiSubtitle = false) }
        val multiSuffix = if (hadMultiple) "（已取第 1 条链接）" else ""

        val result = outcome.result
        if (result != null) {
            storage.saveResult(result)
            upsertTask(
                BiliTask(
                    bv = result.bv,
                    p = result.p,
                    title = result.title,
                    uploader = result.uploader,
                    at = nowMs(),
                    state = BiliTaskState.SUMMARY_READY,
                    imaOk = result.imaOk,
                    duration = result.duration,
                ),
            )
            return BiliSubmitFeedback(
                ok = true,
                message = (if (result.cached) "已命中缓存" else "总结已生成") + multiSuffix,
                openDetail = result.bv to result.p,
            )
        }

        pendingFreshCheck = true
        upsertTask(
            BiliTask(
                bv = outcome.bv.ifBlank { resolved.bv },
                p = outcome.p,
                state = BiliTaskState.RUNNING,
                stage = outcome.stage.ifBlank { "已受理" },
                at = nowMs(),
            ),
        )
        return BiliSubmitFeedback(
            ok = true,
            message = (if (outcome.duplicate) "已在后台处理中" else "已受理，后台正在总结") + multiSuffix,
        )
    }

    suspend fun refreshStatus(force: Boolean = false): Result<BiliSyncFeedback> {
        val current = _state.value
        val pending = if (force) {
            current.tasks
        } else {
            current.tasks.filter { it.state != BiliTaskState.SUMMARY_READY }
        }
        if (!current.config.isReady || pending.isEmpty() || current.checking) {
            return Result.success(BiliSyncFeedback(changed = false, updatedCount = 0, readyCount = 0))
        }
        _state.update { it.copy(checking = true) }
        val now = nowMs()
        return try {
            val items = api.fetchStatus(current.config, pending).getOrElse { err ->
                return Result.failure(err)
            }
            val byKey = items.associateBy { BiliRefs.taskKey(it.bv, it.p) }
            var changed = false
            var updatedCount = 0
            var readyCount = 0
            val nextTasks = _state.value.tasks.map { task ->
                val remote = byKey[task.key] ?: return@map task
                if (remote.state == BiliTaskState.MISSING) {
                    val age = now - task.at
                    if (age < BiliRefs.MISSING_GRACE_MS) return@map task
                }
                val nextTitle = remote.title.ifBlank { task.title }
                val nextIma = remote.imaOk ?: task.imaOk
                val nextErr = if (remote.state == BiliTaskState.FAILED) remote.error else ""
                if (
                    task.state == remote.state &&
                    task.stage == remote.stage &&
                    task.title == nextTitle &&
                    task.imaOk == nextIma &&
                    task.error == nextErr
                ) {
                    return@map task
                }
                changed = true
                updatedCount++
                if (remote.state == BiliTaskState.SUMMARY_READY && task.state != BiliTaskState.SUMMARY_READY) {
                    readyCount++
                }
                task.copy(
                    title = nextTitle,
                    state = remote.state,
                    stage = remote.stage,
                    imaOk = nextIma,
                    error = nextErr,
                )
            }
            if (changed) {
                storage.saveTasks(nextTasks)
                _state.update { it.copy(tasks = nextTasks) }
            }
            Result.success(BiliSyncFeedback(changed = changed, updatedCount = updatedCount, readyCount = readyCount))
        } finally {
            _state.update { it.copy(checking = false, lastSyncAt = now) }
        }
    }

    fun onForeground(scope: CoroutineScope) {
        val current = _state.value
        if (!current.config.isReady || current.tasks.isEmpty() || current.checking) return
        val forceFresh = pendingFreshCheck
        if (!forceFresh && nowMs() - current.lastSyncAt < BiliRefs.FOREGROUND_SYNC_GAP_MS) return
        pendingFreshCheck = false
        scope.launch { refreshStatus() }
    }

    fun openTask(bv: String, p: Int, scope: CoroutineScope) {
        val targetKey = BiliRefs.taskKey(bv, p)
        val seq = ++detailSeq
        val task = _state.value.tasks.firstOrNull { it.key == targetKey }
        _state.update {
            it.copy(
                detailKey = targetKey,
                detailLoading = false,
                detailStage = null,
                detailError = null,
                detailResult = null,
            )
        }
        val cached = storage.loadResult(bv, p)
        if (cached != null) {
            hydrateTaskInPlace(targetKey, cached)
            _state.update { it.copy(detailResult = cached) }
            return
        }
        if (task?.state != BiliTaskState.SUMMARY_READY) {
            return
        }
        fetchDetailInternal(bv, p, seq, scope)
    }

    fun retryDetail(bv: String, p: Int, scope: CoroutineScope) {
        val seq = ++detailSeq
        _state.update {
            it.copy(
                detailKey = BiliRefs.taskKey(bv, p),
                detailError = null,
                detailResult = null,
            )
        }
        fetchDetailInternal(bv, p, seq, scope)
    }

    fun removeTask(taskKey: String) {
        val target = _state.value.tasks.firstOrNull { it.key == taskKey } ?: return
        val next = _state.value.tasks.filterNot { it.key == taskKey }
        storage.saveTasks(next)
        storage.removeResult(target.bv, target.p)
        _state.update { it.copy(tasks = next) }
    }

    fun clearTasks() {
        storage.clearAll()
        _state.update { it.copy(tasks = emptyList()) }
    }

    private fun fetchDetailInternal(bv: String, p: Int, seq: Long, scope: CoroutineScope) {
        val cfg = _state.value.config
        val skipAi = _state.value.config.hasSessdata && _state.value.skipAiSubtitle
        if (!cfg.isReady) {
            _state.update { it.copy(detailError = "请先配置总结服务地址") }
            return
        }
        _state.update { it.copy(detailLoading = true, detailStage = "正在读取总结…", detailError = null) }
        scope.launch {
            val res = api.fetchSummaryStream(cfg, bv, p, skipAi) { stage ->
                if (detailSeq == seq) {
                    _state.update { it.copy(detailStage = stage) }
                }
            }
            if (detailSeq != seq) return@launch
            res.onSuccess { result ->
                storage.saveResult(result)
                upsertTask(
                    BiliTask(
                        bv = result.bv,
                        p = result.p,
                        title = result.title,
                        uploader = result.uploader,
                        at = _state.value.tasks.firstOrNull { it.key == BiliRefs.taskKey(bv, p) }?.at ?: nowMs(),
                        state = BiliTaskState.SUMMARY_READY,
                        imaOk = result.imaOk,
                        duration = result.duration,
                    ),
                )
                _state.update {
                    it.copy(
                        detailLoading = false,
                        detailStage = null,
                        detailResult = result,
                        detailError = null,
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        detailLoading = false,
                        detailStage = null,
                        detailError = err.message ?: "读取失败",
                    )
                }
            }
        }
    }

    private suspend fun resolveOnce(token: String): Result<BiliRef> {
        val cached = shortCache[token]
        if (cached != null && !cached.isCancelled) {
            return try {
                cached.await()
            } catch (e: CancellationException) {
                shortCache.remove(token)
                throw e
            }
        }
        shortCache.remove(token)
        val deferred = backgroundScope.async { api.resolveShortUrl(token) }
        shortCache[token] = deferred
        if (shortCache.size > SHORT_CACHE_MAX) {
            shortCache.remove(shortCache.keys.first())
        }
        return try {
            val result = deferred.await()
            if (result.isFailure) {
                shortCache.remove(token)
            }
            result
        } catch (e: CancellationException) {
            shortCache.remove(token)
            throw e
        }
    }

    private fun hydrateTasksFromCache(rawTasks: List<BiliTask>): List<BiliTask> {
        var changed = false
        val hydrated = rawTasks.map { task ->
            if (task.uploader.isNotBlank() && task.duration > 0) return@map task
            val cached = storage.loadResult(task.bv, task.p) ?: return@map task
            val nextUploader = task.uploader.ifBlank { cached.uploader }
            val nextDuration = if (task.duration > 0) task.duration else cached.duration
            if (nextUploader == task.uploader && nextDuration == task.duration) {
                task
            } else {
                changed = true
                task.copy(uploader = nextUploader, duration = nextDuration)
            }
        }
        if (changed) {
            storage.saveTasks(hydrated)
        }
        return hydrated
    }

    private fun hydrateTaskInPlace(targetKey: String, cached: BiliSummaryResult) {
        var changed = false
        val nextTasks = _state.value.tasks.map { task ->
            if (task.key != targetKey) return@map task
            val nextUploader = task.uploader.ifBlank { cached.uploader }
            val nextDuration = if (task.duration > 0) task.duration else cached.duration
            if (nextUploader == task.uploader && nextDuration == task.duration) {
                task
            } else {
                changed = true
                task.copy(uploader = nextUploader, duration = nextDuration)
            }
        }
        if (changed) {
            storage.saveTasks(nextTasks)
            _state.update { it.copy(tasks = nextTasks) }
        }
    }

    private fun upsertTask(incoming: BiliTask) {
        val existingList = _state.value.tasks
        val old = existingList.firstOrNull { it.key == incoming.key }
        val merged = incoming.copy(
            title = incoming.title.ifBlank { old?.title.orEmpty() },
            uploader = incoming.uploader.ifBlank { old?.uploader.orEmpty() },
            imaOk = incoming.imaOk ?: old?.imaOk,
            duration = if (incoming.duration > 0) incoming.duration else (old?.duration ?: 0),
        )
        val next = (listOf(merged) + existingList.filterNot { it.key == incoming.key })
            .take(BiliRefs.MAX_TASKS)
        storage.saveTasks(next)
        _state.update { it.copy(tasks = next) }
    }

    private companion object {
        const val KEY_BASE = "base"
        const val KEY_TOKEN = "api_token"
        const val KEY_SESSDATA = "sessdata"
        const val SHORT_CACHE_MAX = 20
    }
}
