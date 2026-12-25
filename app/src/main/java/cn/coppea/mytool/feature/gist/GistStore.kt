package cn.coppea.mytool.feature.gist

import cn.coppea.mytool.core.security.SecretStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class GistUiState(
    val config: GistConfig = GistConfig(),
    val configError: String? = null,
    val doc: GistDoc? = null,
    val activeFileName: String = "",
    val draftContent: String = "",
    val mode: GistEditorMode = GistEditorMode.SOURCE,
    val gists: List<GistListItem> = emptyList(),
    val loadingDoc: Boolean = false,
    val loadingList: Boolean = false,
    val triedDoc: Boolean = false,
    val triedList: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
    val listError: String? = null,
    val conflictDoc: GistDoc? = null,
) {
    val activeFile: GistFile?
        get() = doc?.files?.firstOrNull { it.name == activeFileName }

    val isMihomoFile: Boolean
        get() = activeFile != null && MihomoConfigPatcher.isMihomoConfig(draftContent)

    val isReadOnly: Boolean
        get() = activeFile == null || activeFile?.truncated == true

    val isDirty: Boolean
        get() {
            val file = activeFile ?: return false
            if (file.truncated) return false
            return draftContent != file.content
        }

    val isOverLimit: Boolean
        get() = GistRefs.isOverLimit(draftContent)

    val utf8Bytes: Int
        get() = GistRefs.utf8ByteLength(draftContent)
}

class GistStore(
    secretStore: SecretStore,
    private val api: GistApi,
) {
    private val scoped = secretStore.scoped(SCOPE_NAME)
    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<GistUiState> = _state.asStateFlow()

    private fun loadInitialState(): GistUiState {
        return try {
            val token = scoped.get(KEY_TOKEN).orEmpty()
            val gistId = scoped.get(KEY_GIST_ID).orEmpty()
            GistUiState(config = GistConfig(token = token, gistId = gistId))
        } catch (e: Exception) {
            GistUiState(configError = e.message ?: "无法读取安全存储中的 Gist 配置")
        }
    }

    fun saveConfig(tokenRaw: String, gistRefRaw: String): Result<GistConfig> {
        val token = tokenRaw.trim()
        val refTrim = gistRefRaw.trim()
        if (token.isEmpty()) {
            return Result.failure(IllegalArgumentException("请填写 GitHub Token"))
        }
        val parsedId = if (refTrim.isEmpty()) {
            ""
        } else {
            GistRefs.parseGistRef(refTrim).ifEmpty {
                return Result.failure(IllegalArgumentException("Gist 地址或 ID 无法识别"))
            }
        }
        return runCatching {
            scoped.set(KEY_TOKEN, token)
            if (parsedId.isNotEmpty()) {
                scoped.set(KEY_GIST_ID, parsedId)
            } else {
                scoped.remove(KEY_GIST_ID)
            }
            val next = GistConfig(token = token, gistId = parsedId)
            val targetChanged = next.normalizedGistId != _state.value.config.normalizedGistId ||
                next.normalizedToken != _state.value.config.normalizedToken
            _state.update {
                if (targetChanged) {
                    it.copy(
                        config = next,
                        configError = null,
                        doc = null,
                        activeFileName = "",
                        draftContent = "",
                        gists = emptyList(),
                        triedDoc = false,
                        triedList = false,
                        error = null,
                        listError = null,
                        conflictDoc = null,
                    )
                } else {
                    it.copy(config = next, configError = null)
                }
            }
            next
        }
    }

    fun clearConfig(): Result<Unit> = runCatching {
        scoped.clear()
        _state.value = GistUiState()
    }

    suspend fun loadInitialIfNeeded() {
        val snapshot = _state.value
        if (!snapshot.config.isReady) return
        if (snapshot.config.hasGistId) {
            if (!snapshot.triedDoc && !snapshot.loadingDoc && snapshot.doc == null) {
                loadGist(snapshot.config.normalizedGistId, rememberAsDefault = false)
            }
        } else if (!snapshot.triedList && !snapshot.loadingList && snapshot.gists.isEmpty()) {
            loadGistList()
        }
    }

    suspend fun loadGistList(tokenOverride: String? = null): Result<List<GistListItem>> {
        val cfg = if (!tokenOverride.isNullOrBlank()) {
            GistConfig(token = tokenOverride.trim())
        } else {
            _state.value.config
        }
        if (!cfg.hasToken) {
            return Result.failure(GistApiException("请先填写 GitHub Token"))
        }
        val updatingStore = tokenOverride == null
        if (updatingStore) {
            _state.update { it.copy(loadingList = true, listError = null) }
        }
        return runCatching { api.listGists(cfg) }
            .onSuccess { list ->
                if (updatingStore) {
                    _state.update {
                        it.copy(
                            gists = list,
                            loadingList = false,
                            triedList = true,
                            listError = null,
                        )
                    }
                }
            }
            .onFailure { err ->
                if (updatingStore) {
                    _state.update {
                        it.copy(
                            loadingList = false,
                            triedList = true,
                            listError = err.message ?: "读取 Gist 列表失败",
                        )
                    }
                }
            }
    }

    suspend fun loadGist(gistId: String, rememberAsDefault: Boolean = true): Result<GistDoc> {
        val cfg = _state.value.config
        val cleanId = GistRefs.parseGistRef(gistId)
        if (!cfg.hasToken) return Result.failure(GistApiException("请先配置 GitHub Token"))
        if (cleanId.isEmpty()) return Result.failure(GistApiException("Gist 地址或 ID 无法识别"))

        _state.update { it.copy(loadingDoc = true, error = null, conflictDoc = null) }
        return runCatching { api.getGist(cfg, cleanId) }
            .onSuccess { doc ->
                if (rememberAsDefault) {
                    runCatching { scoped.set(KEY_GIST_ID, doc.id) }
                }
                applyDoc(doc, preserveFileName = _state.value.activeFileName.takeIf { _state.value.doc?.id == doc.id })
                if (rememberAsDefault) {
                    _state.update { it.copy(config = it.config.copy(gistId = doc.id)) }
                }
            }
            .onFailure { err ->
                _state.update {
                    it.copy(
                        loadingDoc = false,
                        triedDoc = true,
                        error = err.message ?: "读取 Gist 失败",
                    )
                }
            }
    }

    suspend fun refreshCurrentDoc(): Result<GistDoc> {
        val docId = _state.value.doc?.id?.ifBlank { _state.value.config.normalizedGistId }
            ?: _state.value.config.normalizedGistId
        if (docId.isBlank()) {
            return Result.failure(GistApiException("尚未选定 Gist"))
        }
        return loadGist(docId, rememberAsDefault = false)
    }

    fun selectFile(fileName: String) {
        val file = _state.value.doc?.files?.firstOrNull { it.name == fileName } ?: return
        val nextMode = if (MihomoConfigPatcher.isMihomoConfig(file.content)) {
            GistEditorMode.VISUAL
        } else {
            GistEditorMode.SOURCE
        }
        _state.update {
            it.copy(
                activeFileName = file.name,
                draftContent = file.content,
                mode = nextMode,
                error = null,
            )
        }
    }

    fun updateDraft(content: String) {
        val current = _state.value
        if (current.isReadOnly) return
        _state.update { it.copy(draftContent = content, error = null) }
    }

    fun setMode(mode: GistEditorMode) {
        _state.update { state ->
            if (mode == GistEditorMode.VISUAL && !state.isMihomoFile) state
            else state.copy(mode = mode)
        }
    }

    fun backToGistList() {
        _state.update {
            it.copy(
                doc = null,
                activeFileName = "",
                draftContent = "",
                error = null,
                conflictDoc = null,
            )
        }
    }

    suspend fun saveCurrent(force: Boolean = false): Result<GistDoc> {
        val snapshot = _state.value
        val doc = snapshot.doc ?: return Result.failure(GistApiException("尚未打开 Gist"))
        val file = snapshot.activeFile ?: return Result.failure(GistApiException("尚未选定文件"))
        if (file.truncated) {
            return Result.failure(GistApiException("文件超过 1 MB 被截断，禁止保存以防丢失内容"))
        }
        if (snapshot.isOverLimit) {
            val sizeLabel = GistRefs.formatBytes(snapshot.utf8Bytes.toLong())
            return Result.failure(GistApiException("内容 $sizeLabel 超过 GitHub API 单文件 1 MB 上限"))
        }
        if (!snapshot.isDirty && !force) {
            return Result.success(doc)
        }

        _state.update { it.copy(saving = true, error = null) }
        return try {
            val saved = api.saveFile(
                config = snapshot.config,
                gistId = doc.id,
                fileName = file.name,
                content = snapshot.draftContent,
                baseVersion = doc.version,
                force = force,
            )
            applyDoc(saved, preserveFileName = file.name, keepMode = true)
            Result.success(saved)
        } catch (conflict: GistConflictException) {
            _state.update {
                it.copy(
                    saving = false,
                    conflictDoc = conflict.remote,
                )
            }
            Result.failure(conflict)
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    saving = false,
                    error = e.message ?: "保存失败",
                )
            }
            Result.failure(e)
        }
    }

    fun applyRemoteConflict() {
        val remote = _state.value.conflictDoc ?: return
        applyDoc(remote, preserveFileName = _state.value.activeFileName, keepMode = true)
    }

    fun dismissConflict() {
        _state.update { it.copy(conflictDoc = null) }
    }

    private fun applyDoc(
        doc: GistDoc,
        preserveFileName: String? = null,
        keepMode: Boolean = false,
    ) {
        val picked = preserveFileName
            ?.let { name -> doc.files.firstOrNull { it.name == name } }
            ?: doc.files.firstOrNull()
        val content = picked?.content.orEmpty()
        val isMihomo = picked != null && MihomoConfigPatcher.isMihomoConfig(content)
        _state.update { prev ->
            val mode = when {
                !isMihomo -> GistEditorMode.SOURCE
                keepMode -> prev.mode
                else -> GistEditorMode.VISUAL
            }
            prev.copy(
                doc = doc,
                activeFileName = picked?.name.orEmpty(),
                draftContent = content,
                mode = mode,
                loadingDoc = false,
                triedDoc = true,
                saving = false,
                error = null,
                conflictDoc = null,
            )
        }
    }

    companion object {
        const val SCOPE_NAME = "gist"
        const val KEY_TOKEN = "token"
        const val KEY_GIST_ID = "gist_id"
    }
}
