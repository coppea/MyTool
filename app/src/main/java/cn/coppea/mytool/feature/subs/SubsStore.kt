package cn.coppea.mytool.feature.subs

import cn.coppea.mytool.core.network.BaseUrl
import cn.coppea.mytool.core.registry.FeatureId
import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.core.security.SecureStorageUnavailable
import cn.coppea.mytool.core.security.StoreCorrupt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate

class SubsStore(
    secretStore: SecretStore,
    private val api: SubsApi,
) {
    private val scoped = secretStore.scoped(FeatureId.SUBS.key)
    private val _state = MutableStateFlow(SubsUiState())
    val state: StateFlow<SubsUiState> = _state.asStateFlow()

    init {
        reloadConfig()
    }

    fun reloadConfig() {
        try {
            val base = scoped.get(KEY_BASE).orEmpty()
            val token = scoped.get(KEY_TOKEN).orEmpty()
            _state.update {
                it.copy(
                    config = SubsConfig(base = base, apiToken = token),
                    configError = null,
                )
            }
        } catch (e: StoreCorrupt) {
            _state.update { it.copy(configError = e.message) }
        } catch (e: SecureStorageUnavailable) {
            _state.update { it.copy(configError = e.message) }
        }
    }

    fun saveConfig(rawBase: String, rawToken: String): Result<SubsConfig> {
        val parsed = BaseUrl.parse(rawBase, strict = true)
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
            val next = SubsConfig(base = parsed.origin, apiToken = token)
            _state.value = SubsUiState(config = next)
            Result.success(next)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun clearConfig(): Result<Unit> = try {
        scoped.clear()
        _state.value = SubsUiState()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun loadInitialIfNeeded() {
        val cur = _state.value
        if (!cur.config.isReady || cur.loading) return
        if (cur.loaded && cur.error == null) return
        refresh()
    }

    suspend fun refresh(today: LocalDate = LocalDate.now()) {
        val cfg = _state.value.config
        if (!cfg.isReady || _state.value.loading) return
        _state.update { it.copy(loading = true, error = null) }
        try {
            val doc = api.getLedger(cfg)
            var items = doc.items
            var rev = doc.rev
            var updatedAt = doc.updatedAt

            // Advance past-due auto-renew items once on load; fail softly if write conflicts.
            val advanced = advanceAutoRenewItems(items, today)
            if (advanced.second) {
                items = advanced.first
                runCatching { api.putLedger(cfg, baseRev = rev, items = items) }
                    .onSuccess { res ->
                        rev = res.rev
                        updatedAt = res.updatedAt
                    }
            }

            _state.update {
                it.copy(
                    rev = rev,
                    updatedAt = updatedAt,
                    items = items,
                    loaded = true,
                    loading = false,
                    error = null,
                )
            }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    loading = false,
                    error = e.message ?: "加载失败",
                )
            }
        }
    }

    suspend fun upsert(rawItem: SubsItem): Result<SubsItem> {
        val cur = _state.value
        if (!cur.config.isReady) {
            return Result.failure(IllegalStateException("请先在设置中配置服务地址和 Token"))
        }
        val normalized = SubsCalculator.normalizeForSave(rawItem).getOrElse {
            return Result.failure(it)
        }
        val updated = if (cur.items.any { it.id == normalized.id }) {
            cur.items.map { if (it.id == normalized.id) normalized else it }
        } else {
            cur.items + normalized
        }
        return commitLedger(cur.config, cur.rev, updated).map { normalized }
    }

    suspend fun delete(id: String): Result<Unit> {
        val cur = _state.value
        if (!cur.config.isReady) {
            return Result.failure(IllegalStateException("请先配置订阅管理服务"))
        }
        val updated = cur.items.filterNot { it.id == id }
        return commitLedger(cur.config, cur.rev, updated)
    }

    suspend fun renewWithNextPrice(id: String): Result<SubsItem> {
        val target = _state.value.items.firstOrNull { it.id == id }
            ?: return Result.failure(IllegalArgumentException("未找到该订阅"))
        val nextPrice = target.nextPrice
        if (target.rateUntil.isBlank() || nextPrice == null) {
            return Result.failure(IllegalStateException("该订阅没有待生效的调价"))
        }
        return upsert(
            target.copy(
                price = nextPrice,
                rateFrom = target.rateUntil,
                rateUntil = "",
                nextPrice = null,
            ),
        )
    }

    private suspend fun commitLedger(
        cfg: SubsConfig,
        baseRev: Int,
        items: List<SubsItem>,
    ): Result<Unit> {
        _state.update { it.copy(saving = true) }
        return try {
            val res = api.putLedger(cfg, baseRev = baseRev, items = items)
            _state.update {
                it.copy(
                    rev = res.rev,
                    updatedAt = res.updatedAt,
                    items = items,
                    loaded = true,
                    saving = false,
                    error = null,
                )
            }
            Result.success(Unit)
        } catch (e: Exception) {
            _state.update { it.copy(saving = false) }
            Result.failure(e)
        }
    }

    private fun advanceAutoRenewItems(
        items: List<SubsItem>,
        today: LocalDate,
    ): Pair<List<SubsItem>, Boolean> {
        var changed = false
        val next = items.map { item ->
            val target = SubsCalculator.autoAdvanceTo(item, today)
            if (target != null) {
                changed = true
                item.copy(nextAt = SubsCalculator.formatYmd(target))
            } else {
                item
            }
        }
        return next to changed
    }

    private companion object {
        const val KEY_BASE = "base"
        const val KEY_TOKEN = "api_token"
    }
}
