package cn.coppea.mytool.feature.surl

import cn.coppea.mytool.core.network.BaseUrl
import cn.coppea.mytool.core.registry.FeatureId
import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.core.security.SecureStorageUnavailable
import cn.coppea.mytool.core.security.StoreCorrupt
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class SurlStore(
    secretStore: SecretStore,
    private val api: SurlApi,
) {
    private val scoped = secretStore.scoped(FeatureId.SURL.key)
    private val _state = MutableStateFlow(SurlUiState())
    val state: StateFlow<SurlUiState> = _state.asStateFlow()
    private val configGen = AtomicLong(0L)
    private val listGen = AtomicLong(0L)

    init {
        reloadConfig()
    }

    fun reloadConfig() {
        try {
            val base = scoped.get(KEY_BASE).orEmpty()
            val token = scoped.get(KEY_TOKEN).orEmpty()
            _state.update {
                it.copy(
                    config = SurlConfig(base = base, apiToken = token),
                    configError = null,
                )
            }
        } catch (e: StoreCorrupt) {
            _state.update { it.copy(configError = e.message) }
        } catch (e: SecureStorageUnavailable) {
            _state.update { it.copy(configError = e.message) }
        }
    }

    fun saveConfig(rawBase: String, rawToken: String): Result<SurlConfig> {
        val parsed = BaseUrl.parse(rawBase)
        if (parsed.origin.isBlank()) {
            return Result.failure(IllegalArgumentException(parsed.message))
        }
        val token = rawToken.trim()
        if (token.isBlank()) {
            return Result.failure(IllegalArgumentException("请填写 API Token"))
        }

        return try {
            scoped.writeAtomic(
                mapOf(
                    KEY_BASE to parsed.origin,
                    KEY_TOKEN to token,
                ),
            )
            configGen.incrementAndGet()
            listGen.incrementAndGet()
            val next = SurlConfig(base = parsed.origin, apiToken = token)
            _state.value = SurlUiState(config = next)
            Result.success(next)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun clearConfig(): Result<Unit> = try {
        scoped.clear()
        configGen.incrementAndGet()
        listGen.incrementAndGet()
        _state.value = SurlUiState()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun loadInitialIfNeeded() {
        val current = _state.value
        if (!current.config.isReady || current.loading) return
        if (current.loaded && current.listError == null) return
        refresh()
    }

    suspend fun refresh() {
        val cfg = _state.value.config
        if (!cfg.isReady || _state.value.loading) return
        val gen = listGen.incrementAndGet()
        _state.update { it.copy(loading = true, loadingMore = false, listError = null) }
        try {
            val page = api.listShort(cfg, limit = PAGE_SIZE)
            if (listGen.get() != gen) return
            _state.update {
                it.copy(
                    items = page.items,
                    nextCursor = page.nextCursor?.takeIf { c -> c.isNotBlank() },
                    loaded = true,
                    loading = false,
                    loadingMore = false,
                    listError = null,
                )
            }
        } catch (e: Exception) {
            if (listGen.get() != gen) return
            _state.update {
                it.copy(
                    loading = false,
                    loadingMore = false,
                    listError = e.message ?: "加载失败",
                )
            }
        }
    }

    suspend fun loadMore(): Result<Unit> {
        val current = _state.value
        val cursor = current.nextCursor
        if (!current.config.isReady || cursor.isNullOrBlank() || current.loadingMore || current.loading) {
            return Result.success(Unit)
        }
        val gen = listGen.get()
        _state.update { it.copy(loadingMore = true) }
        return try {
            val page = api.listShort(current.config, limit = PAGE_SIZE, cursor = cursor)
            if (listGen.get() != gen) return Result.success(Unit)
            _state.update { st ->
                val seen = st.items.mapTo(HashSet()) { it.slug }
                val merged = st.items + page.items.filter { seen.add(it.slug) }
                st.copy(
                    items = merged,
                    nextCursor = page.nextCursor?.takeIf { c -> c.isNotBlank() },
                    loadingMore = false,
                )
            }
            Result.success(Unit)
        } catch (e: Exception) {
            if (listGen.get() != gen) return Result.success(Unit)
            _state.update { it.copy(loadingMore = false) }
            Result.failure(e)
        }
    }

    suspend fun create(rawUrl: String, rawSlug: String, rawNote: String): Result<SurlLink> {
        val cfg = _state.value.config
        if (!cfg.isReady) {
            return Result.failure(IllegalStateException("请先在设置中配置服务地址和 Token"))
        }
        val url = rawUrl.trim()
        validateUrl(url, cfg)?.let { return Result.failure(IllegalArgumentException(it)) }

        val slug = rawSlug.trim().lowercase(Locale.ROOT)
        if (slug.isNotEmpty() && (!SLUG_RE.matches(slug) || slug in RESERVED_SLUGS)) {
            return Result.failure(
                IllegalArgumentException("短码仅限小写字母、数字和下划线（1–32 位），且不能为 api"),
            )
        }

        val note = rawNote.trim()
        if (note.length > MAX_NOTE_LEN) {
            return Result.failure(IllegalArgumentException("备注最多 $MAX_NOTE_LEN 字符"))
        }

        val cGen = configGen.get()
        _state.update { it.copy(creating = true) }
        return try {
            val created = api.createShort(cfg, url = url, slug = slug, note = note)
            if (configGen.get() == cGen) {
                _state.update { st ->
                    val filtered = st.items.filterNot { it.slug == created.slug }
                    st.copy(
                        creating = false,
                        items = listOf(created) + filtered,
                    )
                }
            }
            Result.success(created)
        } catch (e: SurlApiException) {
            if (configGen.get() == cGen) {
                _state.update { it.copy(creating = false) }
            }
            val friendly = if (e.status == 409) {
                SurlApiException("短码已被占用，换一个再试", code = e.code, status = e.status)
            } else {
                e
            }
            Result.failure(friendly)
        } catch (e: Exception) {
            if (configGen.get() == cGen) {
                _state.update { it.copy(creating = false) }
            }
            Result.failure(e)
        }
    }

    suspend fun update(slug: String, rawUrl: String, rawNote: String): Result<SurlLink> {
        val cfg = _state.value.config
        if (!cfg.isReady) {
            return Result.failure(IllegalStateException("请先在设置中配置服务地址和 Token"))
        }
        val url = rawUrl.trim()
        validateUrl(url, cfg)?.let { return Result.failure(IllegalArgumentException(it)) }

        val note = rawNote.trim()
        if (note.length > MAX_NOTE_LEN) {
            return Result.failure(IllegalArgumentException("备注最多 $MAX_NOTE_LEN 字符"))
        }

        val cGen = configGen.get()
        _state.update { it.copy(updating = true) }
        return try {
            val updated = api.updateShort(cfg, slug = slug, url = url, note = note)
            if (configGen.get() == cGen) {
                _state.update { st ->
                    st.copy(
                        updating = false,
                        items = st.items.map { if (it.slug == updated.slug) updated else it },
                    )
                }
            }
            Result.success(updated)
        } catch (e: SurlApiException) {
            val friendly = when (e.status) {
                404 -> {
                    if (configGen.get() == cGen) {
                        _state.update { st ->
                            st.copy(
                                updating = false,
                                items = st.items.filterNot { it.slug == slug },
                            )
                        }
                    }
                    SurlApiException("短链不存在或已被删除", code = e.code, status = e.status)
                }

                405 -> {
                    if (configGen.get() == cGen) {
                        _state.update { it.copy(updating = false) }
                    }
                    SurlApiException("当前短链后端暂不支持编辑，请先更新服务端", code = e.code, status = e.status)
                }

                else -> {
                    if (configGen.get() == cGen) {
                        _state.update { it.copy(updating = false) }
                    }
                    e
                }
            }
            Result.failure(friendly)
        } catch (e: Exception) {
            if (configGen.get() == cGen) {
                _state.update { it.copy(updating = false) }
            }
            Result.failure(e)
        }
    }

    suspend fun delete(slug: String): Result<Unit> {
        val cfg = _state.value.config
        if (!cfg.isReady) {
            return Result.failure(IllegalStateException("请先配置短链服务"))
        }
        val cGen = configGen.get()
        return try {
            api.deleteShort(cfg, slug)
            if (configGen.get() == cGen) {
                _state.update { st ->
                    st.copy(items = st.items.filterNot { it.slug == slug })
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun validateUrl(url: String, cfg: SurlConfig): String? {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return "请输入以 http:// 或 https:// 开头的链接"
        }
        if (url.length > MAX_URL_LEN) {
            return "链接最多 $MAX_URL_LEN 字符"
        }
        val selfHost = SurlVisuals.extractRawHost(cfg.normalizedBase)
        val targetHost = SurlVisuals.extractRawHost(url)
        if (selfHost.isNotBlank() && targetHost.isNotBlank() && selfHost == targetHost) {
            return "长链接不能指向短链服务自身域名"
        }
        return null
    }

    private companion object {
        const val KEY_BASE = "base"
        const val KEY_TOKEN = "api_token"
        const val PAGE_SIZE = 50
        const val MAX_URL_LEN = 2048
        const val MAX_SLUG_LEN = 32
        const val MAX_NOTE_LEN = 200
        val SLUG_RE = Regex("^[a-z0-9_]{1,$MAX_SLUG_LEN}$")
        val RESERVED_SLUGS = setOf("api")
    }
}
