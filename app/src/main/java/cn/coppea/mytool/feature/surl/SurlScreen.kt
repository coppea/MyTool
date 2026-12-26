package cn.coppea.mytool.feature.surl

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.core.ui.MochiPalette
import cn.coppea.mytool.core.ui.MochiPill
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.MochiTextFieldDefaults
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.mochiSheetBackdrop
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
fun SurlScreen(
    store: SurlStore,
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onOpenSettings: () -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val createSheet = rememberMochiSheetState()
    val editSheet = rememberMochiSheetState()

    var urlInput by rememberSaveable { mutableStateOf("") }
    var slugInput by rememberSaveable { mutableStateOf("") }
    var noteInput by rememberSaveable { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    var editingLink by remember { mutableStateOf<SurlLink?>(null) }
    var editUrlInput by rememberSaveable { mutableStateOf("") }
    var editNoteInput by rememberSaveable { mutableStateOf("") }
    var editFormError by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<SurlLink?>(null) }
    var expandedSlugs by remember { mutableStateOf(setOf<String>()) }

    LaunchedEffect(state.config.normalizedBase, state.config.apiToken) {
        if (state.config.isReady) {
            store.loadInitialIfNeeded()
        }
    }

    val filteredItems = remember(state.items, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            state.items
        } else {
            state.items.filter {
                it.slug.lowercase().contains(q) ||
                    it.url.lowercase().contains(q) ||
                    it.note.lowercase().contains(q)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .mochiSheetBackdrop(createSheet)
            .mochiSheetBackdrop(editSheet),
    ) {
        MochiCompactTitleScaffold(
            title = "短链",
            navigationIcon = { MochiBackButton(history = backTitle) },
            actions = {
                if (state.config.isReady) {
                    MochiBarGroup(navId = "surl.actions") {
                        MochiBarGroupItem(
                            onClick = {
                                formError = null
                                createSheet.show()
                            },
                            navId = "surl.add",
                            contentKey = "plus",
                            modifier = Modifier.semantics { contentDescription = "新建短链" },
                        ) {
                            MochiLucideIcon("plus", size = 20.dp)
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
                } else {
                    MochiBarIconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.semantics { contentDescription = "设置" },
                        navId = "feature.settings",
                        contentKey = "settings",
                    ) {
                        MochiLucideIcon("settings")
                    }
                }
            },
            searchBar = if (state.config.isReady && state.items.isNotEmpty()) {
                {
                    MochiSearchBar(
                        query = query,
                        onQueryChange = { query = it },
                        placeholder = "搜索备注、网址或短码",
                    )
                }
            } else {
                null
            },
            onRefresh = if (state.config.isReady) {
                { store.refresh() }
            } else {
                null
            },
        ) {
            val cs = MochiTheme.colorScheme
            if (!state.config.isReady) {
                MochiEmptyState(
                    title = state.configError ?: "尚未配置短链服务",
                    message = "在设置中填写服务地址与 API Token 后即可生成和管理短链。",
                    icon = { MochiLucideIcon("link", size = 34.dp, tint = cs.primary) },
                    action = {
                        MochiButton(onClick = onOpenSettings) {
                            Text("前往设置")
                        }
                    },
                    modifier = Modifier.padding(top = 48.dp),
                )
                return@MochiCompactTitleScaffold
            }

            if (state.loaded && state.listError != null && state.items.isNotEmpty()) {
                Text(
                    text = "刷新失败（${state.listError}），以下为上次读取的结果。",
                    style = MochiTheme.textStyles.footnote,
                    color = MochiPalette.Amber.resolve(cs.isDark),
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }

            MochiListSection(
                header = if (state.items.isNotEmpty()) "历史记录（${filteredItems.size}）" else "历史记录",
                footer = when {
                    filteredItems.isNotEmpty() && state.nextCursor != null && query.isNotBlank() ->
                        "当前仅搜索已加载的 ${state.items.size} 条记录"
                    filteredItems.isNotEmpty() ->
                        "点击复制短链，点 ⌄ 或长按展开完整网址，左滑编辑或删除。"
                    else -> null
                },
            ) {
                when {
                    state.loading && state.items.isEmpty() -> {
                        MochiListRow(title = "正在加载短链…", loading = true)
                    }

                    state.listError != null && state.items.isEmpty() -> {
                        MochiListRow(
                            title = "加载失败",
                            subtitle = state.listError,
                        )
                        MochiListButton(
                            text = "重试",
                            centered = true,
                            onClick = { scope.launch { store.refresh() } },
                        )
                    }

                    filteredItems.isEmpty() -> {
                        MochiListRow(
                            title = if (query.isNotBlank()) "没有匹配的短链" else "暂无短链记录",
                            subtitle = if (query.isNotBlank()) "换个关键词试试" else "点击右上角 + 生成第一条短链",
                        )
                    }

                    else -> {
                        val blue = MochiPalette.Blue.resolve(cs.isDark)
                        val red = MochiPalette.Red.resolve(cs.isDark)
                        filteredItems.forEach { link ->
                            val shortUrl = state.config.shortUrlOf(link.slug)
                            val isExpanded = link.slug in expandedSlugs
                            val toggleExpand = {
                                expandedSlugs = if (isExpanded) {
                                    expandedSlugs - link.slug
                                } else {
                                    expandedSlugs + link.slug
                                }
                            }
                            val editAction = MochiSwipeAction(
                                label = "编辑",
                                color = blue,
                                onClick = {
                                    editingLink = link
                                    editUrlInput = link.url
                                    editNoteInput = link.note
                                    editFormError = null
                                    editSheet.show()
                                },
                                icon = { tint -> MochiLucideIcon("pencil", size = 18.dp, tint = tint) },
                            )
                            val deleteAction = MochiSwipeAction(
                                label = "删除",
                                color = red,
                                onClick = { pendingDelete = link },
                                icon = { tint -> MochiLucideIcon("trash-2", size = 18.dp, tint = tint) },
                            )
                            MochiSwipeRow(actions = listOf(editAction, deleteAction)) {
                                SurlLinkRow(
                                    link = link,
                                    expanded = isExpanded,
                                    onCopyShort = {
                                        if (shortUrl.isNotBlank()) {
                                            clipboardHelper.copy("short_url", shortUrl)
                                            toast.show("已复制", subtitle = shortUrl)
                                        }
                                    },
                                    onCopyOriginal = {
                                        clipboardHelper.copy("original_url", link.url)
                                        toast.show("已复制原链", subtitle = link.url)
                                    },
                                    onToggleExpand = toggleExpand,
                                )
                            }
                        }

                        if (state.nextCursor != null && query.isBlank()) {
                            MochiListButton(
                                text = if (state.loadingMore) "正在加载更多…" else "加载更多",
                                centered = true,
                                onClick = {
                                    scope.launch {
                                        store.loadMore()
                                            .onFailure { err ->
                                                toast.show("加载更多失败", subtitle = err.message)
                                            }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        MochiSheet(state = createSheet) {
            val cs = MochiTheme.colorScheme
            val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
            val sheetListColors = MochiListDefaults.colors(container = cardBg)

            MochiSheetHeader(
                title = "新建短链",
                actions = {
                    MochiBarIconButton(
                        onClick = { createSheet.hide() },
                        modifier = Modifier.semantics { contentDescription = "关闭" },
                    ) {
                        MochiLucideIcon("x")
                    }
                },
            )
            MochiSheetContent {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(bottom = 16.dp),
                ) {
                    MochiTextField(
                        value = urlInput,
                        onValueChange = {
                            urlInput = it
                            formError = null
                        },
                        placeholder = "输入或粘贴 https:// 长链接",
                        error = formError,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done,
                        ),
                        trailing = {
                            MochiIconButton(
                                onClick = {
                                    val pasted = clipboardHelper.readText()?.trim().orEmpty()
                                    if (pasted.isNotEmpty()) {
                                        urlInput = pasted
                                        formError = null
                                    } else {
                                        toast.show("剪贴板为空")
                                    }
                                },
                                style = MochiButtonStyle.Tonal,
                                size = MochiTextFieldDefaults.TrailingButtonSize,
                                modifier = Modifier.semantics { contentDescription = "粘贴链接" },
                            ) {
                                MochiLucideIcon("clipboard", size = 18.dp)
                            }
                        },
                    )

                    MochiListSection(
                        header = "可选信息",
                        colors = sheetListColors,
                    ) {
                        MochiListTextFieldRow(
                            label = "短码",
                            value = slugInput,
                            onValueChange = {
                                slugInput = it
                                formError = null
                            },
                            placeholder = "留空自动生成",
                        )
                        MochiListTextFieldRow(
                            label = "备注",
                            value = noteInput,
                            onValueChange = { noteInput = it },
                            placeholder = "方便日后检索",
                        )
                    }

                    MochiButton(
                        onClick = {
                            if (state.creating) return@MochiButton
                            scope.launch {
                                val result = store.create(urlInput, slugInput, noteInput)
                                result.onSuccess { link ->
                                    val fullShort = state.config.shortUrlOf(link.slug)
                                    if (fullShort.isNotBlank()) {
                                        clipboardHelper.copy("short_url", fullShort)
                                    }
                                    urlInput = ""
                                    slugInput = ""
                                    noteInput = ""
                                    formError = null
                                    createSheet.hide()
                                    toast.show("已生成并复制", subtitle = fullShort.ifBlank { link.slug })
                                }.onFailure { err ->
                                    formError = err.message ?: "生成失败"
                                }
                            }
                        },
                        enabled = !state.creating && urlInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.creating) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MochiActivityIndicator(size = 18.dp, color = cs.onPrimary)
                                Text("正在生成…")
                            }
                        } else {
                            Text("生成并复制")
                        }
                    }
                }
            }
        }

        val editing = editingLink
        MochiSheet(state = editSheet) {
            if (editing != null) {
                val cs = MochiTheme.colorScheme
                val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
                val sheetListColors = MochiListDefaults.colors(container = cardBg)
                val hasChanges = editUrlInput.trim() != editing.url || editNoteInput.trim() != editing.note

                MochiSheetHeader(
                    title = "编辑短链",
                    actions = {
                        MochiBarIconButton(
                            onClick = { editSheet.hide() },
                            modifier = Modifier.semantics { contentDescription = "关闭" },
                        ) {
                            MochiLucideIcon("x")
                        }
                    },
                )
                MochiSheetContent {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.padding(bottom = 16.dp),
                    ) {
                        MochiTextField(
                            value = editUrlInput,
                            onValueChange = {
                                editUrlInput = it
                                editFormError = null
                            },
                            placeholder = "输入或粘贴 https:// 长链接",
                            error = editFormError,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Done,
                            ),
                            trailing = {
                                MochiIconButton(
                                    onClick = {
                                        val pasted = clipboardHelper.readText()?.trim().orEmpty()
                                        if (pasted.isNotEmpty()) {
                                            editUrlInput = pasted
                                            editFormError = null
                                        } else {
                                            toast.show("剪贴板为空")
                                        }
                                    },
                                    style = MochiButtonStyle.Tonal,
                                    size = MochiTextFieldDefaults.TrailingButtonSize,
                                    modifier = Modifier.semantics { contentDescription = "粘贴链接" },
                                ) {
                                    MochiLucideIcon("clipboard", size = 18.dp)
                                }
                            },
                        )

                        MochiListSection(
                            header = "短链信息",
                            colors = sheetListColors,
                        ) {
                            MochiListRow(
                                title = "短码",
                                subtitle = "创建后不可修改",
                                trailing = {
                                    MochiPill(
                                        text = "/${editing.slug}",
                                        tint = cs.primary,
                                        maxWidth = 148.dp,
                                    )
                                },
                            )
                            MochiListTextFieldRow(
                                label = "备注",
                                value = editNoteInput,
                                onValueChange = {
                                    editNoteInput = it
                                    editFormError = null
                                },
                                placeholder = "方便日后检索",
                            )
                        }

                        MochiButton(
                            onClick = {
                                if (state.updating || !hasChanges) return@MochiButton
                                scope.launch {
                                    val result = store.update(editing.slug, editUrlInput, editNoteInput)
                                    result.onSuccess { updated ->
                                        editFormError = null
                                        editSheet.hide()
                                        toast.show("已更新", subtitle = "/${updated.slug}")
                                    }.onFailure { err ->
                                        if (err is SurlApiException && err.status == 404) {
                                            editFormError = null
                                            editSheet.hide()
                                            toast.show("更新失败", subtitle = err.message)
                                        } else {
                                            editFormError = err.message ?: "保存失败"
                                        }
                                    }
                                }
                            },
                            enabled = !state.updating && editUrlInput.isNotBlank() && hasChanges,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.updating) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MochiActivityIndicator(size = 18.dp, color = cs.onPrimary)
                                    Text("正在保存…")
                                }
                            } else {
                                Text("保存修改")
                            }
                        }
                    }
                }
            }
        }
    }

    val target = pendingDelete
    MochiDialog(
        visible = target != null,
        onDismissRequest = { pendingDelete = null },
        title = "删除短链 ${target?.slug.orEmpty()}？",
        message = "删除后该短码将无法跳转，且不可恢复。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                pendingDelete = null
            },
            MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                val slug = target?.slug ?: return@MochiDialogAction
                pendingDelete = null
                scope.launch {
                    store.delete(slug)
                        .onSuccess {
                            expandedSlugs = expandedSlugs - slug
                            toast.show("已删除 · $slug")
                        }
                        .onFailure { err -> toast.show("删除失败", subtitle = err.message) }
                }
            },
        ),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SurlLinkRow(
    link: SurlLink,
    expanded: Boolean,
    onCopyShort: () -> Unit,
    onCopyOriginal: () -> Unit,
    onToggleExpand: () -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val title = SurlVisuals.displayTitle(link)
    val subtitle = SurlVisuals.displaySubtitle(link)
    val timeLabel = SurlVisuals.formatRelativeTime(link.createdAt)
    var isOverflowing by remember(link.slug, subtitle) { mutableStateOf(false) }
    val canExpand = isOverflowing || expanded

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(MochiDefaults.groupedContainer())
            .animateContentSize()
            .combinedClickable(
                onClick = onCopyShort,
                onLongClick = if (canExpand) onToggleExpand else null,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = title,
                    style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.Medium),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (timeLabel.isNotEmpty()) {
                    Text(
                        text = timeLabel,
                        style = MochiTheme.textStyles.footnote,
                        color = cs.onSurfaceVariant.copy(alpha = 0.72f),
                        maxLines = 1,
                    )
                }
            }
            MochiPill(
                text = "/${link.slug}",
                tint = cs.primary,
                maxWidth = 116.dp,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 24.dp),
        ) {
            if (expanded) {
                Text(
                    text = "完整原网址（点击下方可复制）",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                BasicText(
                    text = subtitle,
                    style = MochiTheme.textStyles.footnote.copy(color = cs.onSurfaceVariant),
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    onTextLayout = { layout ->
                        val overflowed = layout.hasVisualOverflow || layout.isLineEllipsized(0)
                        if (overflowed != isOverflowing) {
                            isOverflowing = overflowed
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            if (canExpand) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(MochiCapsule)
                        .background(
                            if (expanded) {
                                cs.onSurface.copy(alpha = if (cs.isDark) 0.14f else 0.08f)
                            } else {
                                Color.Transparent
                            },
                        )
                        .clickable(onClick = onToggleExpand)
                        .semantics { contentDescription = if (expanded) "收起网址" else "展开完整网址" },
                ) {
                    MochiLucideIcon(
                        name = if (expanded) "chevron-up" else "chevron-down",
                        size = 14.dp,
                        tint = cs.onSurfaceVariant,
                    )
                }
            }
        }

        if (expanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(MochiRoundedRectangle(10.dp))
                    .background(cs.onSurface.copy(alpha = if (cs.isDark) 0.08f else 0.05f))
                    .clickable(onClick = onCopyOriginal)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text = link.url,
                    style = MochiTheme.textStyles.footnote.copy(fontFamily = FontFamily.Monospace),
                    color = cs.onSurface,
                )
            }
        }
    }
}
