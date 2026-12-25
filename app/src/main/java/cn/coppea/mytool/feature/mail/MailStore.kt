package cn.coppea.mytool.feature.mail

import cn.coppea.mytool.core.network.BaseUrl
import cn.coppea.mytool.core.registry.FeatureId
import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.core.security.SecureStorageUnavailable
import cn.coppea.mytool.core.security.StoreCorrupt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class MailStore(
    secretStore: SecretStore,
    private val api: MailApi,
) {
    private val scoped = secretStore.scoped(FeatureId.MAIL.key)
    private val _state = MutableStateFlow(MailUiState())
    val state: StateFlow<MailUiState> = _state.asStateFlow()

    init {
        reloadConfig()
    }

    fun reloadConfig() {
        try {
            val base = scoped.get(KEY_BASE).orEmpty()
            val token = scoped.get(KEY_TOKEN).orEmpty()
            _state.update {
                it.copy(
                    config = MailConfig(base = base, apiToken = token),
                    configError = null,
                )
            }
        } catch (e: StoreCorrupt) {
            _state.update { it.copy(configError = e.message) }
        } catch (e: SecureStorageUnavailable) {
            _state.update { it.copy(configError = e.message) }
        }
    }

    fun saveConfig(rawBase: String, rawToken: String): Result<MailConfig> {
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
            val next = MailConfig(base = parsed.origin, apiToken = token)
            _state.value = MailUiState(config = next)
            Result.success(next)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun clearConfig(): Result<Unit> = try {
        scoped.clear()
        _state.value = MailUiState()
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
            val res = api.listMail(cfg)
            _state.update {
                it.copy(
                    items = res.items,
                    loaded = true,
                    loading = false,
                    listError = null,
                )
            }
        } catch (e: Exception) {
            // Preserve previously loaded items on refresh failure (stale-while-error invariant).
            _state.update { st ->
                st.copy(
                    loading = false,
                    listError = e.message ?: "加载失败",
                )
            }
        }
    }

    suspend fun create(
        rawTo: String,
        rawSubject: String,
        rawNote: String,
        sameOffice: Boolean,
    ): Result<MailCreateResponse> {
        val cfg = _state.value.config
        if (!cfg.isReady) {
            return Result.failure(IllegalStateException("请先在设置中配置后端地址和 Token"))
        }
        val err = MailValidator.recipientError(rawTo)
        if (err != null) {
            return Result.failure(IllegalArgumentException(err))
        }

        _state.update { it.copy(creating = true) }
        return try {
            val created = api.createMail(
                config = cfg,
                to = rawTo.trim(),
                subject = rawSubject.trim(),
                note = rawNote.trim(),
                sameOffice = sameOffice,
            )
            _state.update { st ->
                st.copy(
                    creating = false,
                    createdArtifacts = if (created.id.isNotBlank()) {
                        st.createdArtifacts + (created.id to created)
                    } else {
                        st.createdArtifacts
                    },
                )
            }
            // Refresh board silently so a transient list failure never turns a succeeded create into an error.
            runCatching { api.listMail(cfg) }.onSuccess { listRes ->
                _state.update { st ->
                    st.copy(
                        items = listRes.items,
                        loaded = true,
                        listError = null,
                    )
                }
            }
            Result.success(created)
        } catch (e: Exception) {
            _state.update { it.copy(creating = false) }
            Result.failure(e)
        }
    }

    suspend fun delete(id: String): Result<Unit> {
        val cfg = _state.value.config
        if (!cfg.isReady) {
            return Result.failure(IllegalStateException("请先配置邮件追踪服务"))
        }
        val exactId = id.trim()
        return try {
            api.deleteMail(cfg, exactId)
            _state.update { st ->
                st.copy(
                    items = st.items.filterNot { it.id == exactId },
                    createdArtifacts = st.createdArtifacts - exactId,
                )
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private companion object {
        const val KEY_BASE = "base"
        const val KEY_TOKEN = "api_token"
    }
}
