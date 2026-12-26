package cn.coppea.mytool.feature.surl

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.core.ui.MochiPalette
import cn.coppea.mytool.core.ui.MochiPill
import coil.ImageLoader
import coil.compose.AsyncImage
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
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
import ui.feice.mochi.icons.rememberMochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.shape.mochiBorder
import ui.feice.mochi.theme.MochiTheme

@Composable
fun SurlScreen(
    store: SurlStore,
    imageLoader: ImageLoader,
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onOpenSettings: () -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val createSheet = rememberMochiSheetState()
    val editSheet = rememberMochiSheetState()
    val detailSheet = rememberMochiSheetState()

    var urlInput by rememberSaveable { mutableStateOf("") }
    var slugInput by rememberSaveable { mutableStateOf("") }
    var noteInput by rememberSaveable { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    var editingLink by remember { mutableStateOf<SurlLink?>(null) }
    var editUrlInput by rememberSaveable { mutableStateOf("") }
    var editNoteInput by rememberSaveable { mutableStateOf("") }
    var editFormError by remember { mutableStateOf<String?>(null) }
    var detailSlug by rememberSaveable { mutableStateOf<String?>(null) }
    var copiedSlug by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<SurlLink?>(null) }

    val detailLink = remember(state.items, detailSlug) {
        detailSlug?.let { slug -> state.items.firstOrNull { it.slug == slug } }
    }

    LaunchedEffect(state.config.normalizedBase, state.config.apiToken) {
        if (state.config.isReady) {
            store.loadInitialIfNeeded()
        }
    }

    LaunchedEffect(copiedSlug) {
        if (copiedSlug != null) {
            delay(1600L)
            copiedSlug = null
        }
    }

    val copyShortUrl: (SurlLink, Boolean) -> Unit = { link, showRowCheck ->
        val shortUrl = state.config.shortUrlOf(link.slug)
        if (shortUrl.isNotBlank()) {
            clipboardHelper.copy("short_url", shortUrl)
            if (showRowCheck) {
                copiedSlug = link.slug
            }
            toast.show("已复制短链", subtitle = shortUrl)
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
            .mochiSheetBackdrop(editSheet)
            .mochiSheetBackdrop(detailSheet),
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
                        "点击条目查看短链与详情，点右侧按钮直接复制短链。"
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
                                MochiListRow(
                                    title = SurlVisuals.displayTitle(link),
                                    subtitle = SurlVisuals.displaySubtitle(link).ifBlank { null },
                                    leadingStyle = MochiListLeadingStyle.Tile,
                                    leadingSize = 34.dp,
                                    leading = {
                                        SurlFaviconBadge(
                                            url = link.url,
                                            imageLoader = imageLoader,
                                        )
                                    },
                                    trailing = {
                                        SurlCopyIconButton(
                                            copied = copiedSlug == link.slug,
                                            onClick = { copyShortUrl(link, true) },
                                        )
                                    },
                                    onClick = {
                                        detailSlug = link.slug
                                        detailSheet.show()
                                    },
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

        // Level-2 read-only detail sheet
        MochiSheet(state = detailSheet) {
            if (detailLink != null) {
                val cs = MochiTheme.colorScheme
                val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
                val sheetListColors = MochiListDefaults.colors(container = cardBg)
                val shortUrl = state.config.shortUrlOf(detailLink.slug)
                val shareIcon = if (rememberMochiLucideIcon("share-2") != null) "share-2" else "external-link"

                MochiSheetHeader(
                    title = "短链详情",
                    actions = {
                        MochiBarIconButton(
                            onClick = { detailSheet.hide() },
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
                        if (shortUrl.isNotBlank()) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MochiRoundedRectangle(20.dp))
                                    .background(cardBg)
                                    .padding(16.dp),
                            ) {
                                SurlQrCodeView(content = shortUrl, size = 152.dp)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .clip(MochiCapsule)
                                        .background(cs.primary.copy(alpha = if (cs.isDark) 0.22f else 0.12f))
                                        .clickable { copyShortUrl(detailLink, false) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = shortUrl,
                                        style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                                        color = cs.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    MochiLucideIcon("copy", size = 14.dp, tint = cs.primary)
                                }
                            }
                        }

                        MochiListSection(
                            header = "短链信息",
                            colors = sheetListColors,
                        ) {
                            MochiListRow(
                                title = "短码",
                                trailing = {
                                    MochiPill(
                                        text = "/${detailLink.slug}",
                                        tint = cs.primary,
                                        maxWidth = 160.dp,
                                    )
                                },
                            )
                            MochiListRow(
                                title = "备注",
                                trailing = {
                                    Text(
                                        text = detailLink.note.ifBlank { "无备注" },
                                        style = MochiTheme.textStyles.body,
                                        color = if (detailLink.note.isBlank()) cs.onSurfaceVariant else cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                            MochiListRow(
                                title = "创建时间",
                                trailing = {
                                    Text(
                                        text = SurlVisuals.formatCreatedAt(detailLink.createdAt),
                                        style = MochiTheme.textStyles.body,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                },
                            )
                        }

                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MochiRoundedRectangle(18.dp))
                                .background(cardBg)
                                .clickable {
                                    clipboardHelper.copy("surl_origin_url", detailLink.url)
                                    toast.show("已复制原链")
                                }
                                .padding(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "目标链接",
                                    style = MochiTheme.textStyles.footnote,
                                    color = cs.onSurfaceVariant,
                                )
                                Text(
                                    text = "点击复制",
                                    style = MochiTheme.textStyles.footnote,
                                    color = cs.primary,
                                )
                            }
                            Text(
                                text = detailLink.url,
                                style = MochiTheme.textStyles.footnote,
                                color = cs.onSurface,
                            )
                        }

                        MochiButton(
                            onClick = { copyShortUrl(detailLink, false) },
                            enabled = shortUrl.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("复制短链")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DetailActionTile(
                                label = "打开",
                                iconName = "external-link",
                                tint = MochiPalette.Blue.resolve(cs.isDark),
                                containerColor = cardBg,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(detailLink.url)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    } catch (_: ActivityNotFoundException) {
                                        clipboardHelper.copy("surl_origin_url", detailLink.url)
                                        toast.show("未能打开浏览器，已复制链接")
                                    } catch (_: Exception) {
                                        clipboardHelper.copy("surl_origin_url", detailLink.url)
                                        toast.show("未能打开链接，已复制")
                                    }
                                },
                            )
                            DetailActionTile(
                                label = "分享",
                                iconName = shareIcon,
                                tint = MochiPalette.Teal.resolve(cs.isDark),
                                containerColor = cardBg,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (shortUrl.isBlank()) return@DetailActionTile
                                    try {
                                        val send = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, shortUrl)
                                        }
                                        val chooser = Intent.createChooser(send, "分享短链").apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(chooser)
                                    } catch (_: Exception) {
                                        clipboardHelper.copy("short_url", shortUrl)
                                        toast.show("未能唤起分享，已复制短链")
                                    }
                                },
                            )
                            DetailActionTile(
                                label = "编辑",
                                iconName = "pencil",
                                tint = MochiPalette.Orange.resolve(cs.isDark),
                                containerColor = cardBg,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    detailSheet.hide()
                                    editingLink = detailLink
                                    editUrlInput = detailLink.url
                                    editNoteInput = detailLink.note
                                    editFormError = null
                                    editSheet.show()
                                },
                            )
                            DetailActionTile(
                                label = "删除",
                                iconName = "trash-2",
                                tint = MochiPalette.Red.resolve(cs.isDark),
                                labelColor = MochiPalette.Red.resolve(cs.isDark),
                                containerColor = cardBg,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    detailSheet.hide()
                                    pendingDelete = detailLink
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
                            if (detailSlug == slug) detailSlug = null
                            toast.show("已删除 · $slug")
                        }
                        .onFailure { err -> toast.show("删除失败", subtitle = err.message) }
                }
            },
        ),
    )
}

@Composable
private fun SurlFaviconBadge(
    url: String,
    imageLoader: ImageLoader,
) {
    val cs = MochiTheme.colorScheme
    val candidates = remember(url) { SurlVisuals.faviconCandidates(url) }
    var stage by remember(candidates) { mutableIntStateOf(0) }
    var loaded by remember(candidates) { mutableStateOf(false) }

    val shape = MochiRoundedRectangle(10.dp)
    val bg = if (cs.isDark) Color.White.copy(alpha = 0.08f) else cs.onSurface.copy(alpha = 0.06f)
    val border = if (cs.isDark) Color.White.copy(alpha = 0.10f) else cs.onSurface.copy(alpha = 0.08f)
    val fallbackIcon = if (rememberMochiLucideIcon("globe") != null) "globe" else "link"

    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(shape)
            .background(bg)
            .mochiBorder(0.5.dp, border, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            MochiLucideIcon(
                name = fallbackIcon,
                size = 16.dp,
                tint = cs.onSurfaceVariant,
            )
        }
        if (stage < candidates.size) {
            AsyncImage(
                model = candidates[stage],
                imageLoader = imageLoader,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { loaded = true },
                onError = {
                    loaded = false
                    stage += 1
                },
                modifier = Modifier
                    .size(20.dp)
                    .clip(MochiRoundedRectangle(4.dp)),
            )
        }
    }
}

@Composable
private fun SurlCopyIconButton(
    copied: Boolean,
    onClick: () -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val green = MochiPalette.Green.resolve(cs.isDark)
    val tint = if (copied) green else cs.primary
    val bg = when {
        copied -> green.copy(alpha = if (cs.isDark) 0.22f else 0.14f)
        cs.isDark -> Color.White.copy(alpha = 0.10f)
        else -> cs.primary.copy(alpha = 0.10f)
    }

    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(MochiCapsule)
            .background(bg)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "复制短链" },
        contentAlignment = Alignment.Center,
    ) {
        MochiLucideIcon(
            name = if (copied) "check" else "copy",
            size = 16.dp,
            tint = tint,
        )
    }
}

@Composable
private fun DetailActionTile(
    label: String,
    iconName: String,
    tint: Color,
    containerColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    labelColor: Color = MochiTheme.colorScheme.onSurface,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(MochiRoundedRectangle(14.dp))
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
    ) {
        MochiLucideIcon(name = iconName, size = 18.dp, tint = tint)
        Text(
            text = label,
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Medium),
            color = labelColor,
            maxLines = 1,
        )
    }
}
