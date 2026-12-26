package cn.coppea.mytool.feature.gist

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.core.ui.MochiPalette
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.mochiSheetBackdrop
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GistScreen(
    store: GistStore,
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onOpenSettings: () -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()

    val pasteSheet = rememberMochiSheetState()
    val editProxySheet = rememberMochiSheetState()
    val anchorPickerSheet = rememberMochiSheetState()
    val addAnchorSheet = rememberMochiSheetState()
    val groupSheet = rememberMochiSheetState()
    val switcherSheet = rememberMochiSheetState()

    var editingProxy by remember { mutableStateOf<MihomoProxyItem?>(null) }
    var editingAnchor by remember { mutableStateOf<MihomoAnchorItem?>(null) }
    var editingGroupLine by remember { mutableStateOf<Int?>(null) }
    var regionalExpanded by remember { mutableStateOf(false) }

    var preflightIssues by remember { mutableStateOf<List<MihomoPreflightIssue>?>(null) }
    var wordWrap by remember { mutableStateOf(false) }
    var activeJumpKey by remember { mutableStateOf("proxies") }

    LaunchedEffect(state.config.normalizedToken, state.config.normalizedGistId) {
        if (state.config.isReady) {
            store.loadInitialIfNeeded()
        }
    }

    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val isDark = cs.isDark

    val mihomoDoc = remember(state.draftContent, state.isMihomoFile) {
        if (state.isMihomoFile) MihomoConfigPatcher.parse(state.draftContent) else null
    }
    val sectionJumps = remember(state.draftContent, state.isMihomoFile) {
        if (state.isMihomoFile) MihomoConfigPatcher.findSectionLines(state.draftContent) else emptyList()
    }
    val liveIssues = remember(state.draftContent, state.isMihomoFile) {
        if (state.isMihomoFile) MihomoConfigPatcher.validate(state.draftContent) else emptyList()
    }

    val performSave: (Boolean) -> Unit = { force ->
        scope.launch {
            store.saveCurrent(force = force)
                .onSuccess { toast.show("已保存至 Gist") }
                .onFailure { err ->
                    if (err !is GistConflictException) {
                        toast.show("保存失败", subtitle = err.message)
                    }
                }
        }
    }

    val requestSave: () -> Unit = {
        when {
            state.saving || state.isReadOnly -> Unit
            state.isOverLimit -> toast.show("超过 1 MB 上限", subtitle = "请精简后再保存")
            !state.isDirty -> toast.show("没有未保存改动")
            state.isMihomoFile -> {
                val issues = MihomoConfigPatcher.validate(state.draftContent)
                if (issues.isNotEmpty()) {
                    preflightIssues = issues
                } else {
                    performSave(false)
                }
            }
            else -> performSave(false)
        }
    }

    val topSubtitle = when {
        state.activeFile?.truncated == true -> "只读 · 超过 1 MB"
        state.isOverLimit -> "超过 1 MB 上限"
        state.isDirty -> "未保存改动"
        else -> null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .mochiSheetBackdrop(pasteSheet)
            .mochiSheetBackdrop(editProxySheet)
            .mochiSheetBackdrop(anchorPickerSheet)
            .mochiSheetBackdrop(addAnchorSheet)
            .mochiSheetBackdrop(groupSheet)
            .mochiSheetBackdrop(switcherSheet),
    ) {
        when {
            // 1. Unconfigured
            !state.config.isReady -> {
                MochiLazyCompactTitleScaffold(
                    title = "Gist",
                    navigationIcon = { MochiBackButton(history = backTitle) },
                    actions = {
                        MochiBarIconButton(
                            onClick = onOpenSettings,
                            navId = "feature.settings",
                            contentKey = "settings",
                            modifier = Modifier.semantics { contentDescription = "设置" },
                        ) {
                            MochiLucideIcon("settings")
                        }
                    },
                ) {
                    item(key = "unconfigured") {
                        MochiEmptyState(
                            title = state.configError ?: "尚未配置 GitHub Token",
                            message = "在设置中填写具备 gist 权限的 Token，直连 api.github.com 读写 Gist 与 Mihomo 配置。",
                            icon = { MochiLucideIcon("code", size = 34.dp, tint = cs.primary) },
                            action = {
                                MochiButton(onClick = onOpenSettings) {
                                    Text("前往设置")
                                }
                            },
                            modifier = Modifier.padding(top = 48.dp),
                        )
                    }
                }
            }

            // 2. Loading doc or no doc selected yet (show Gist list)
            state.doc == null -> {
                MochiLazyCompactTitleScaffold(
                    title = "Gist",
                    navigationIcon = { MochiBackButton(history = backTitle) },
                    actions = {
                        MochiBarGroup(navId = "gist.list.actions") {
                            MochiBarGroupItem(
                                onClick = { scope.launch { store.loadGistList() } },
                                enabled = !state.loadingList,
                                navId = "gist.refresh",
                                contentKey = "refresh-cw",
                                modifier = Modifier.semantics { contentDescription = "刷新列表" },
                            ) {
                                MochiLucideIcon("refresh-cw", size = 20.dp)
                            }
                            MochiBarGroupItem(
                                onClick = onOpenSettings,
                                navId = "feature.settings",
                                contentKey = "settings",
                                modifier = Modifier.semantics { contentDescription = "设置" },
                            ) {
                                MochiLucideIcon("settings", size = 20.dp)
                            }
                        }
                    },
                    onRefresh = {
                        if (state.config.hasGistId && state.doc == null && state.error != null) {
                            store.loadGist(state.config.normalizedGistId, rememberAsDefault = false)
                        } else {
                            store.loadGistList()
                        }
                    },
                ) {
                    if (state.loadingDoc || (state.loadingList && state.gists.isEmpty())) {
                        item(key = "loading") {
                            MochiListSection {
                                MochiListRow(title = "正在连接 api.github.com…", loading = true)
                            }
                        }
                    } else if (!state.error.isNullOrBlank()) {
                        item(key = "doc-error") {
                            MochiListSection(header = "打开失败") {
                                MochiListRow(title = "读取 Gist 失败", subtitle = state.error)
                                MochiListButton(
                                    text = "重试",
                                    centered = true,
                                    onClick = { scope.launch { store.refreshCurrentDoc() } },
                                )
                                MochiListButton(
                                    text = "改从账号列表选择",
                                    centered = true,
                                    onClick = { scope.launch { store.loadGistList() } },
                                )
                            }
                        }
                    } else if (!state.listError.isNullOrBlank() && state.gists.isEmpty()) {
                        item(key = "list-error") {
                            MochiListSection(header = "读取失败") {
                                MochiListRow(title = "无法读取 Gist 列表", subtitle = state.listError)
                                MochiListButton(
                                    text = "重试",
                                    centered = true,
                                    onClick = { scope.launch { store.loadGistList() } },
                                )
                            }
                        }
                    } else if (state.gists.isEmpty()) {
                        item(key = "empty-list") {
                            MochiEmptyState(
                                title = "暂无 Gist",
                                message = "你的 GitHub 账号下还没有可用的 Gist。",
                                icon = { MochiLucideIcon("code", size = 34.dp, tint = cs.primary) },
                                modifier = Modifier.padding(top = 48.dp),
                            )
                        }
                    } else {
                        mochiListSection(
                            key = "gists",
                            header = "选择要编辑的 Gist（${state.gists.size}）",
                            footer = "打开后自动记为默认 Gist；含 proxies: 或 proxy-groups: 的文件自动进入双模编辑。",
                        ) {
                            rows(state.gists, key = { it.id }) { item ->
                                val title = item.files.firstOrNull()?.name
                                    ?: item.description.ifBlank { item.id.take(8) }
                                val sub = buildString {
                                    if (item.description.isNotBlank()) append(item.description)
                                    val time = GistRefs.formatShortTime(item.updatedAt)
                                    if (time.isNotBlank()) {
                                        if (isNotEmpty()) append(" · ")
                                        append(time)
                                    }
                                }.ifBlank { item.id.take(12) }
                                MochiListRow(
                                    title = title,
                                    subtitle = sub,
                                    value = if (item.files.size > 1) "${item.files.size} 文件" else null,
                                    onClick = {
                                        scope.launch {
                                            store.loadGist(item.id, rememberAsDefault = true)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 3. Document open — SOURCE mode (native monospace multiline editor)
            state.mode == GistEditorMode.SOURCE || !state.isMihomoFile -> {
                val docKey = state.doc?.id to state.activeFileName
                var fieldValue by remember(docKey) { mutableStateOf(TextFieldValue(state.draftContent)) }
                val undoStack = remember(docKey) { mutableStateListOf<String>() }
                val redoStack = remember(docKey) { mutableStateListOf<String>() }
                var lastEditMs by remember(docKey) { mutableLongStateOf(0L) }
                val vScroll = rememberScrollState()
                val hScroll = rememberScrollState()
                val density = LocalDensity.current

                LaunchedEffect(state.draftContent) {
                    if (fieldValue.text != state.draftContent) {
                        fieldValue = TextFieldValue(state.draftContent)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MochiDefaults.groupedBackground())
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    MochiTitleBar(
                        title = state.activeFileName.ifBlank { "Gist" },
                        subtitle = topSubtitle,
                        navigationIcon = { MochiBackButton(history = backTitle) },
                        actions = {
                            if (!state.isReadOnly) {
                                MochiBarButton(
                                    text = if (state.saving) "保存中" else "保存",
                                    onClick = requestSave,
                                    enabled = !state.saving && state.isDirty && !state.isOverLimit,
                                    navId = "gist.save",
                                )
                            }
                            MochiBarGroup(navId = "gist.actions") {
                                MochiBarGroupItem(
                                    onClick = {
                                        if (state.gists.isEmpty()) scope.launch { store.loadGistList() }
                                        switcherSheet.show()
                                    },
                                    navId = "gist.switch",
                                    contentKey = "list",
                                    modifier = Modifier.semantics { contentDescription = "切换 Gist" },
                                ) {
                                    MochiLucideIcon("list", size = 20.dp)
                                }
                                MochiBarGroupItem(
                                    onClick = onOpenSettings,
                                    navId = "feature.settings",
                                    contentKey = "settings",
                                    modifier = Modifier.semantics { contentDescription = "设置" },
                                ) {
                                    MochiLucideIcon("settings", size = 20.dp)
                                }
                            }
                        },
                    )

                    if (state.isMihomoFile) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            MochiSegmentedControl(
                                selectedIndex = 1,
                                onSelect = { idx ->
                                    store.setMode(if (idx == 0) GistEditorMode.VISUAL else GistEditorMode.SOURCE)
                                },
                                items = persistentListOf("可视化", "源码"),
                                behavior = MochiSegmentedDefaults.behavior(height = 32.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (sectionJumps.isNotEmpty()) {
                                MochiChipGroup(
                                    wrap = false,
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    sectionJumps.forEach { jump ->
                                        MochiChip(
                                            label = jump.label,
                                            selected = activeJumpKey == jump.key,
                                            onClick = {
                                                activeJumpKey = jump.key
                                                val offset = lineStartOffset(fieldValue.text, jump.lineIndex)
                                                fieldValue = fieldValue.copy(selection = TextRange(offset))
                                                val targetY = with(density) {
                                                    (19.sp.toPx() * jump.lineIndex).roundToInt()
                                                }
                                                scope.launch {
                                                    vScroll.animateScrollTo(targetY.coerceIn(0, vScroll.maxValue))
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(if (isDark) cs.background else cs.surfaceContainerLowest),
                    ) {
                        BasicTextField(
                            value = fieldValue,
                            onValueChange = { next ->
                                val prevText = fieldValue.text
                                fieldValue = next
                                if (next.text != prevText) {
                                    val now = System.currentTimeMillis()
                                    val coalesce = undoStack.isNotEmpty() &&
                                        now - lastEditMs < 600L &&
                                        abs(next.text.length - prevText.length) <= 1
                                    if (!coalesce) {
                                        if (undoStack.size >= 80) {
                                            undoStack.removeAt(0)
                                        }
                                        undoStack.add(prevText)
                                    }
                                    lastEditMs = now
                                    redoStack.clear()
                                    store.updateDraft(next.text)
                                }
                            },
                            readOnly = state.isReadOnly,
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = cs.onSurface,
                            ),
                            cursorBrush = SolidColor(cs.primary),
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(vScroll)
                                .then(
                                    if (wordWrap) {
                                        Modifier.fillMaxWidth()
                                    } else {
                                        Modifier
                                            .horizontalScroll(hScroll)
                                            .widthIn(min = maxWidth)
                                    },
                                )
                                .heightIn(min = maxHeight)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }

                    // Compact status & quick actions bar
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isDark) cs.surfaceContainer else cs.surfaceContainerLowest)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = "${GistRefs.formatBytes(state.utf8Bytes.toLong())} / 1 MB",
                                style = ts.footnote,
                                color = if (state.isOverLimit) cs.error else cs.onSurfaceVariant,
                            )
                            if (state.isMihomoFile) {
                                val warnTone = MochiPalette.Amber.resolve(isDark)
                                val okTone = MochiPalette.Green.resolve(isDark)
                                val tone = if (liveIssues.isNotEmpty()) warnTone else okTone
                                MochiListStatusChip(
                                    text = if (liveIssues.isNotEmpty()) "${liveIssues.size} 提醒" else "就绪",
                                    containerColor = tone.copy(alpha = if (isDark) 0.20f else 0.12f),
                                    contentColor = tone,
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MochiIconButton(
                                onClick = {
                                    if (undoStack.isNotEmpty()) {
                                        if (redoStack.size >= 80) {
                                            redoStack.removeAt(0)
                                        }
                                        redoStack.add(fieldValue.text)
                                        val prev = undoStack.removeAt(undoStack.lastIndex)
                                        lastEditMs = 0L
                                        fieldValue = TextFieldValue(prev, selection = TextRange(prev.length))
                                        store.updateDraft(prev)
                                    }
                                },
                                enabled = !state.isReadOnly && undoStack.isNotEmpty(),
                                style = MochiButtonStyle.Tonal,
                                size = 30.dp,
                                modifier = Modifier.semantics { contentDescription = "撤销" },
                            ) {
                                MochiLucideIcon("undo-2", size = 16.dp)
                            }
                            MochiIconButton(
                                onClick = {
                                    if (redoStack.isNotEmpty()) {
                                        if (undoStack.size >= 80) {
                                            undoStack.removeAt(0)
                                        }
                                        undoStack.add(fieldValue.text)
                                        val next = redoStack.removeAt(redoStack.lastIndex)
                                        lastEditMs = 0L
                                        fieldValue = TextFieldValue(next, selection = TextRange(next.length))
                                        store.updateDraft(next)
                                    }
                                },
                                enabled = !state.isReadOnly && redoStack.isNotEmpty(),
                                style = MochiButtonStyle.Tonal,
                                size = 30.dp,
                                modifier = Modifier.semantics { contentDescription = "重做" },
                            ) {
                                MochiLucideIcon("redo-2", size = 16.dp)
                            }
                            MochiChip(
                                label = "换行",
                                selected = wordWrap,
                                onClick = { wordWrap = !wordWrap },
                            )
                        }
                    }
                }
            }

            // 4. Document open — VISUAL mode (Option A: single-page 3-section scroll)
            else -> {
                val parsed = mihomoDoc ?: MihomoConfigPatcher.parse(state.draftContent)
                val anchorByAlias = remember(parsed.anchors) { parsed.anchors.associateBy { it.alias } }
                val proxyByName = remember(parsed.proxies) { parsed.proxies.associateBy { it.name } }
                val activeProxyCount = remember(parsed.proxies) { parsed.proxies.count { it.enabled } }
                val mainGroups = remember(parsed.groups) { parsed.groups.filter { !it.isRegional || it.enabled } }
                val collapsedRegional = remember(parsed.groups) { parsed.groups.filter { it.isRegional && !it.enabled } }

                MochiLazyCompactTitleScaffold(
                    title = state.activeFileName.ifBlank { "mihomo.yaml" },
                    subtitle = topSubtitle,
                    navigationIcon = { MochiBackButton(history = backTitle) },
                    actions = {
                        if (!state.isReadOnly) {
                            MochiBarButton(
                                text = if (state.saving) "保存中" else "保存",
                                onClick = requestSave,
                                enabled = !state.saving && state.isDirty && !state.isOverLimit,
                                navId = "gist.save",
                            )
                        }
                        MochiBarGroup(navId = "gist.actions") {
                            MochiBarGroupItem(
                                onClick = {
                                    if (state.gists.isEmpty()) scope.launch { store.loadGistList() }
                                    switcherSheet.show()
                                },
                                navId = "gist.switch",
                                contentKey = "list",
                                modifier = Modifier.semantics { contentDescription = "切换 Gist" },
                            ) {
                                MochiLucideIcon("list", size = 20.dp)
                            }
                            MochiBarGroupItem(
                                onClick = onOpenSettings,
                                navId = "feature.settings",
                                contentKey = "settings",
                                modifier = Modifier.semantics { contentDescription = "设置" },
                            ) {
                                MochiLucideIcon("settings", size = 20.dp)
                            }
                        }
                    },
                    onRefresh = {
                        store.refreshCurrentDoc()
                            .onFailure { err -> toast.show("刷新失败", subtitle = err.message) }
                    },
                ) {
                    item(key = "mode-switch") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MochiSegmentedControl(
                                selectedIndex = 0,
                                onSelect = { idx ->
                                    store.setMode(if (idx == 0) GistEditorMode.VISUAL else GistEditorMode.SOURCE)
                                },
                                items = persistentListOf("可视化", "源码"),
                                behavior = MochiSegmentedDefaults.behavior(height = 34.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (state.isReadOnly) {
                                Text(
                                    text = "文件超过 1 MB 被 GitHub 截断，已切换为只读模式以防误覆盖。",
                                    style = ts.footnote,
                                    color = MochiPalette.Amber.resolve(isDark),
                                )
                            } else if (!state.error.isNullOrBlank()) {
                                Text(
                                    text = state.error.orEmpty(),
                                    style = ts.footnote,
                                    color = cs.error,
                                )
                            }
                        }
                    }

                    // Section 1: proxies
                    mochiListSection(
                        key = "proxies",
                        header = "节点 proxies（$activeProxyCount/${parsed.proxies.size} 启用）",
                        footer = "点击节点可编辑参数、改名联动锚点或原位换链；右滑切换无损，左滑可删除。",
                    ) {
                        rows(
                            parsed.proxies,
                            key = { "p-${it.lineIndex}-${it.name}" },
                        ) { proxy ->
                            val red = MochiPalette.Red.resolve(isDark)
                            val tone = when {
                                !proxy.enabled -> MochiPalette.Slate.resolve(isDark)
                                proxy.type == "vless" -> MochiPalette.Purple.resolve(isDark)
                                else -> MochiPalette.Blue.resolve(isDark)
                            }
                            val sub = listOfNotNull(
                                proxy.comment.takeIf { it.isNotBlank() },
                                "${proxy.server}:${proxy.port ?: ""}".takeIf { proxy.server.isNotBlank() },
                            ).joinToString(" · ")
                            val deleteAction = MochiSwipeAction(
                                label = "删除",
                                color = red,
                                onClick = {
                                    store.updateDraft(MihomoConfigPatcher.deleteProxy(state.draftContent, proxy))
                                    toast.show("已删除节点：${proxy.name}")
                                },
                                removesRow = true,
                                icon = { tint -> MochiLucideIcon("trash-2", size = 18.dp, tint = tint) },
                            )
                            MochiSwipeRow(actions = if (state.isReadOnly) emptyList() else listOf(deleteAction)) {
                                MochiListRow(
                                    title = proxy.name.ifBlank { "未命名节点" },
                                    subtitle = sub.ifBlank { null },
                                    status = {
                                        MochiListStatusChip(
                                            text = if (proxy.enabled) proxy.type.uppercase() else "已注释",
                                            containerColor = tone.copy(alpha = if (isDark) 0.20f else 0.12f),
                                            contentColor = tone,
                                        )
                                    },
                                    trailing = {
                                        MochiSwitch(
                                            checked = proxy.enabled,
                                            enabled = !state.isReadOnly,
                                            onCheckedChange = { checked ->
                                                store.updateDraft(
                                                    MihomoConfigPatcher.toggleProxyEnabled(state.draftContent, proxy, checked),
                                                )
                                            },
                                        )
                                    },
                                    onClick = if (!state.isReadOnly) {
                                        {
                                            editingProxy = proxy
                                            editProxySheet.show()
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                        if (!state.isReadOnly) {
                            row(key = "add-proxy-btn") {
                                MochiListButton(
                                    text = "粘贴 vless:// 或 ss:// 链接新增节点",
                                    onClick = { pasteSheet.show() },
                                )
                            }
                        }
                    }

                    // Section 2: scalar anchors (&nameN)
                    mochiListSection(
                        key = "anchors",
                        header = "名称锚点 &name（${parsed.anchors.size}）",
                        footer = "仅管理顶层标量锚点，不改动 pp / pr / pg / pf 策略模板锚点。",
                    ) {
                        rows(
                            parsed.anchors,
                            key = { "a-${it.lineIndex}-${it.alias}" },
                        ) { anchor ->
                            val targetProxy = proxyByName[anchor.target]
                            val (badgeText, badgeTone) = when {
                                !anchor.enabled -> "已注释" to MochiPalette.Slate.resolve(isDark)
                                targetProxy == null -> "未匹配" to MochiPalette.Amber.resolve(isDark)
                                !targetProxy.enabled -> "已停用" to MochiPalette.Amber.resolve(isDark)
                                else -> targetProxy.type.uppercase() to MochiPalette.Green.resolve(isDark)
                            }
                            MochiListRow(
                                title = "*${anchor.alias} → ${anchor.target}",
                                subtitle = "${anchor.key}: &${anchor.alias}",
                                status = {
                                    MochiListStatusChip(
                                        text = badgeText,
                                        containerColor = badgeTone.copy(alpha = if (isDark) 0.20f else 0.12f),
                                        contentColor = badgeTone,
                                    )
                                },
                                trailing = {
                                    MochiSwitch(
                                        checked = anchor.enabled,
                                        enabled = !state.isReadOnly,
                                        onCheckedChange = { checked ->
                                            store.updateDraft(
                                                MihomoConfigPatcher.toggleAnchorEnabled(state.draftContent, anchor, checked),
                                            )
                                        },
                                    )
                                },
                                onClick = if (!state.isReadOnly) {
                                    {
                                        editingAnchor = anchor
                                        anchorPickerSheet.show()
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                        if (!state.isReadOnly) {
                            row(key = "add-anchor-btn") {
                                MochiListButton(
                                    text = "新增名称锚点",
                                    onClick = { addAnchorSheet.show() },
                                )
                            }
                        }
                    }

                    // Section 3: proxy-groups
                    mochiListSection(
                        key = "groups",
                        header = "策略组 proxy-groups（${mainGroups.size}）",
                        footer = "成员胶囊自动反查锚点目标节点；点进分组可调整故障转移顺序。",
                    ) {
                        rows(
                            mainGroups,
                            key = { "g-${it.lineIndex}-${it.name}" },
                        ) { group ->
                            val badgeTone = when {
                                group.modeDetail.contains("*pf") -> MochiPalette.Blue.resolve(isDark)
                                group.modeDetail.contains("*pg") -> MochiPalette.Green.resolve(isDark)
                                else -> MochiPalette.Slate.resolve(isDark)
                            }
                            val memberSummary = group.members?.joinToString("  ") { token ->
                                resolveMemberDisplay(token, anchorByAlias, proxyByName).first
                            } ?: if (group.modeDetail.contains("*pr")) {
                                "继承 *pr 模板默认列表"
                            } else {
                                "自动筛选 / 模板配置"
                            }
                            val hasMemberWarning = group.members?.any { token ->
                                resolveMemberDisplay(token, anchorByAlias, proxyByName).second
                            } == true

                            MochiListRow(
                                title = group.name,
                                subtitle = memberSummary,
                                status = {
                                    MochiListStatusChip(
                                        text = if (hasMemberWarning) "${group.modeBadge} · 需检查" else group.modeBadge,
                                        containerColor = (if (hasMemberWarning) MochiPalette.Amber.resolve(isDark) else badgeTone)
                                            .copy(alpha = if (isDark) 0.20f else 0.12f),
                                        contentColor = if (hasMemberWarning) MochiPalette.Amber.resolve(isDark) else badgeTone,
                                    )
                                },
                                trailing = if (group.isRegional) {
                                    {
                                        MochiSwitch(
                                            checked = group.enabled,
                                            enabled = !state.isReadOnly,
                                            onCheckedChange = { checked ->
                                                store.updateDraft(
                                                    MihomoConfigPatcher.toggleGroupEnabled(state.draftContent, group, checked),
                                                )
                                            },
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = when {
                                    state.isReadOnly -> null
                                    group.members != null -> {
                                        {
                                            editingGroupLine = group.lineIndex
                                            groupSheet.show()
                                        }
                                    }
                                    else -> {
                                        { toast.show("该分组使用模板/筛选，精调请切至源码模式") }
                                    }
                                },
                            )
                        }
                    }

                    if (collapsedRegional.isNotEmpty()) {
                        mochiListSection(
                            key = "regional",
                            footer = "仅局部回写改动行，rules / rule-providers / tun / dns / sniffer 原样保留。",
                        ) {
                            row(key = "regional-toggle") {
                                MochiListRow(
                                    title = "已注释的地区分组（${collapsedRegional.size}）",
                                    trailing = {
                                        MochiLucideIcon(
                                            name = if (regionalExpanded) "chevron-up" else "chevron-down",
                                            size = 18.dp,
                                            tint = cs.onSurfaceVariant,
                                        )
                                    },
                                    onClick = { regionalExpanded = !regionalExpanded },
                                )
                            }
                            if (regionalExpanded) {
                                rows(
                                    collapsedRegional,
                                    key = { "rg-${it.lineIndex}-${it.name}" },
                                ) { group ->
                                    MochiListRow(
                                        title = group.name,
                                        subtitle = group.modeBadge,
                                        trailing = {
                                            MochiSwitch(
                                                checked = group.enabled,
                                                enabled = !state.isReadOnly,
                                                onCheckedChange = { checked ->
                                                    store.updateDraft(
                                                        MihomoConfigPatcher.toggleGroupEnabled(state.draftContent, group, checked),
                                                    )
                                                },
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sheets
        PasteShareLinkSheet(
            state = pasteSheet,
            clipboardHelper = clipboardHelper,
            toast = toast,
            onInsert = { linkText, comment ->
                MihomoConfigPatcher.insertProxiesFromShareLinks(state.draftContent, linkText, comment)
                    .map { (patched, count) ->
                        store.updateDraft(patched)
                        count
                    }
            },
        )

        val currentProxies = mihomoDoc?.proxies.orEmpty()
        val currentAnchors = mihomoDoc?.anchors.orEmpty()
        val currentGroups = mihomoDoc?.groups.orEmpty()
        val proxyToEdit = editingProxy
        EditProxySheet(
            state = editProxySheet,
            proxy = proxyToEdit,
            boundAnchors = remember(proxyToEdit, currentAnchors) {
                if (proxyToEdit == null) emptyList()
                else currentAnchors.filter { it.target == proxyToEdit.name }
            },
            clipboardHelper = clipboardHelper,
            toast = toast,
            onSave = { newName, newServer, newPort, newComment, syncAnchors ->
                val p = proxyToEdit ?: return@EditProxySheet
                store.updateDraft(
                    MihomoConfigPatcher.updateProxy(
                        content = state.draftContent,
                        item = p,
                        newName = newName,
                        newServer = newServer,
                        newPort = newPort,
                        newComment = newComment,
                        syncAnchors = syncAnchors,
                    ),
                )
            },
            onReplaceFromLink = { link ->
                val p = proxyToEdit ?: return@EditProxySheet Result.failure(IllegalArgumentException("未选中节点"))
                MihomoConfigPatcher.replaceProxyFromShareLink(state.draftContent, p, link)
                    .map { (patched, keptName) ->
                        store.updateDraft(patched)
                        keptName
                    }
            },
            onDelete = {
                val p = proxyToEdit ?: return@EditProxySheet
                store.updateDraft(MihomoConfigPatcher.deleteProxy(state.draftContent, p))
                toast.show("已删除节点：${p.name}")
            },
        )

        val anchorToEdit = editingAnchor
        AnchorTargetPickerSheet(
            state = anchorPickerSheet,
            anchor = anchorToEdit,
            proxies = currentProxies,
            onPick = { target ->
                val a = anchorToEdit ?: return@AnchorTargetPickerSheet
                store.updateDraft(MihomoConfigPatcher.updateAnchorTarget(state.draftContent, a, target))
                toast.show("*${a.alias} 已改绑 → $target")
            },
        )

        AddAnchorSheet(
            state = addAnchorSheet,
            defaultIndex = currentAnchors.size + 1,
            proxies = currentProxies,
            onAdd = { key, alias, target ->
                store.updateDraft(MihomoConfigPatcher.addAnchor(state.draftContent, key, alias, target))
                toast.show("已新增锚点 *$alias → $target")
            },
        )

        val liveEditingGroup = remember(editingGroupLine, currentGroups) {
            editingGroupLine?.let { line -> currentGroups.firstOrNull { it.lineIndex == line } }
        }
        EditGroupMembersSheet(
            state = groupSheet,
            group = liveEditingGroup,
            anchors = currentAnchors,
            proxies = currentProxies,
            allGroups = currentGroups,
            onUpdateMembers = { nextMembers ->
                val g = liveEditingGroup ?: return@EditGroupMembersSheet
                store.updateDraft(MihomoConfigPatcher.updateGroupMembers(state.draftContent, g, nextMembers))
            },
        )

        GistSwitcherSheet(
            state = switcherSheet,
            doc = state.doc,
            activeFileName = state.activeFileName,
            gists = state.gists,
            loadingList = state.loadingList,
            onSelectFile = { store.selectFile(it) },
            onReloadDoc = {
                scope.launch {
                    store.refreshCurrentDoc()
                        .onSuccess { toast.show("已重新拉取远端内容") }
                        .onFailure { err -> toast.show("拉取失败", subtitle = err.message) }
                }
            },
            onLoadGistList = { scope.launch { store.loadGistList() } },
            onPickGist = { id ->
                scope.launch {
                    store.loadGist(id, rememberAsDefault = true)
                        .onFailure { err -> toast.show("打开失败", subtitle = err.message) }
                }
            },
            onBackToList = {
                store.backToGistList()
                if (state.gists.isEmpty()) scope.launch { store.loadGistList() }
            },
        )
    }

    // Preflight warning dialog
    val issues = preflightIssues
    MochiDialog(
        visible = issues != null,
        onDismissRequest = { preflightIssues = null },
        title = "保存前发现 ${issues?.size ?: 0} 项提醒",
        message = issues?.take(6)?.joinToString("\n") { "• $it" }.orEmpty() +
            if ((issues?.size ?: 0) > 6) "\n… 等共 ${issues?.size} 项" else "",
        actions = persistentListOf(
            MochiDialogAction("返回修改", MochiDialogActionRole.Cancel) {
                preflightIssues = null
            },
            MochiDialogAction("仍要保存", MochiDialogActionRole.Default) {
                preflightIssues = null
                performSave(false)
            },
        ),
    )

    // Optimistic-lock conflict dialog
    MochiDialog(
        visible = state.conflictDoc != null,
        onDismissRequest = { store.dismissConflict() },
        title = "远端 Gist 已更新",
        message = "PATCH 前比对版本哈希不一致，另一台设备可能刚改过这份配置。请选择处理方式：",
        actions = persistentListOf(
            MochiDialogAction("拉取远端", MochiDialogActionRole.Cancel) {
                store.applyRemoteConflict()
                toast.show("已更新为远端最新版本")
            },
            MochiDialogAction("覆盖远端", MochiDialogActionRole.Destructive) {
                store.dismissConflict()
                performSave(true)
            },
        ),
    )
}

private fun lineStartOffset(text: String, targetLine: Int): Int {
    if (targetLine <= 0) return 0
    var line = 0
    var idx = 0
    while (idx < text.length) {
        if (text[idx] == '\n') {
            line++
            if (line == targetLine) return idx + 1
        }
        idx++
    }
    return text.length
}
