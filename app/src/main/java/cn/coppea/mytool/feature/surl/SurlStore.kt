package cn.coppea.mytool.feature.surl

import cn.coppea.mytool.core.network.BaseUrl
import cn.coppea.mytool.core.registry.FeatureId
import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.core.security.SecureStorageUnavailable
import cn.coppea.mytool.core.security.StoreCorrupt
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
            val next = SurlConfig(base = parsed.origin, apiToken = token)
            _state.update {
                SurlUiState(config = next)
            }
            Result.success(next)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun clearConfig(): Result<Unit> = try {
        scoped.clear()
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
        _state.update { it.copy(loading = true, listError = null) }
        try {
            val page = api.listShort(cfg, limit = PAGE_SIZE)
            _state.update {
                it.copy(
                    items = page.items,
                    nextCursor = page.nextCursor?.takeIf { c -> c.isNotBlank() },
                    loaded = true,
                    loading = false,
                    listError = null,
                )
            }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    loading = false,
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
        _state.update { it.copy(loadingMore = true) }
        return try {
            val page = api.listShort(current.config, limit = PAGE_SIZE, cursor = cursor)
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
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("请输入以 http:// 或 https:// 开头的链接"))
        }
        val slug = rawSlug.trim()
        val note = rawNote.trim()

        _state.update { it.copy(creating = true) }
        return try {
            val created = api.createShort(cfg, url = url, slug = slug, note = note)
            _state.update { st ->
                val filtered = st.items.filterNot { it.slug == created.slug }
                st.copy(
                    creating = false,
                    items = listOf(created) + filtered,
                    lastCreated = created,
                )
            }
            Result.success(created)
        } catch (e: SurlApiException) {
            _state.update { it.copy(creating = false) }
            val friendly = if (e.status == 409) {
                SurlApiException("短码已被占用，换一个再试", code = e.code, status = e.status)
            } else {
                e
            }
            Result.failure(friendly)
        } catch (e: Exception) {
            _state.update { it.copy(creating = false) }
            Result.failure(e)
        }
    }

    suspend fun update(slug: String, rawUrl: String, rawNote: String): Result<SurlLink> {
        val cfg = _state.value.config
        if (!cfg.isReady) {
            return Result.failure(IllegalStateException("请先在设置中配置服务地址和 Token"))
        }
        val url = rawUrl.trim()
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("请输入以 http:// 或 https:// 开头的链接"))
        }
        val note = rawNote.trim()

        _state.update { it.copy(updating = true) }
        return try {
            val updated = api.updateShort(cfg, slug = slug, url = url, note = note)
            _state.update { st ->
                st.copy(
                    updating = false,
                    items = st.items.map { if (it.slug == updated.slug) updated else it },
                )
            }
            Result.success(updated)
        } catch (e: SurlApiException) {
            val friendly = when (e.status) {
                404 -> {
                    _state.update { st ->
                        st.copy(
                            updating = false,
                            items = st.items.filterNot { it.slug == slug },
                        )
                    }
                    SurlApiException("短链不存在或已被删除", code = e.code, status = e.status)
                }

                405 -> {
                    _state.update { it.copy(updating = false) }
                    SurlApiException("当前短链后端暂不支持编辑，请先更新服务端", code = e.code, status = e.status)
                }

                else -> {
                    _state.update { it.copy(updating = false) }
                    e
                }
            }
            Result.failure(friendly)
        } catch (e: Exception) {
            _state.update { it.copy(updating = false) }
            Result.failure(e)
        }
    }

    suspend fun delete(slug: String): Result<Unit> {
        val cfg = _state.value.config
        if (!cfg.isReady) {
            return Result.failure(IllegalStateException("请先配置短链服务"))
        }
        return try {
            api.deleteShort(cfg, slug)
            _state.update { st ->
                st.copy(items = st.items.filterNot { it.slug == slug })
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private companion object {
        const val KEY_BASE = "base"
        const val KEY_TOKEN = "api_token"
        const val PAGE_SIZE = 50
    }
}
