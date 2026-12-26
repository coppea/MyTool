package cn.coppea.mytool.feature.ghpic

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.core.ui.MochiPalette
import coil.ImageLoader
import coil.compose.AsyncImage
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiLightbox
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.mochiLightboxSource
import ui.feice.mochi.basic.rememberMochiLightboxState
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.shape.mochiBorder
import ui.feice.mochi.theme.MochiTheme

private const val PAGE_SIZE = 30
private const val GRID_COLUMNS = 3
private val GRID_CORNER_RADIUS = 10.dp
private val GRID_GAP = 5.dp

@Composable
fun GhpicScreen(
    store: GhpicStore,
    imageProcessor: GhpicImageProcessor,
    imageLoader: ImageLoader,
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onOpenSettings: () -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val backdrop = rememberMochiBackdrop()
    val lightboxState = rememberMochiLightboxState()

    var shownCount by rememberSaveable { mutableIntStateOf(PAGE_SIZE) }
    var pendingDelete by remember { mutableStateOf<GhpicHistoryItem?>(null) }
    var pendingBatchDelete by remember { mutableStateOf<List<GhpicHistoryItem>?>(null) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf(setOf<String>()) }
    var activeLightboxPath by remember { mutableStateOf<String?>(null) }
    val aspectRatios = remember { mutableStateMapOf<String, Float>() }

    val itemsByPath = remember(state.items) { state.items.associateBy { it.path } }
    val visibleItems = remember(state.items, shownCount) { state.items.take(shownCount) }
    val gridRows = remember(visibleItems) { visibleItems.chunked(GRID_COLUMNS) }
    val selectedItems = remember(state.items, selectedPaths) {
        state.items.filter { it.path in selectedPaths }
    }
    val allVisibleSelected = visibleItems.isNotEmpty() && visibleItems.all { it.path in selectedPaths }
    val isBusy = state.uploadingLabel != null || state.batchDeletingLabel != null

    LaunchedEffect(state.items) {
        if (state.items.isEmpty()) {
            selectionMode = false
            selectedPaths = emptySet()
        } else if (selectedPaths.isNotEmpty()) {
            val existing = state.items.mapTo(HashSet(state.items.size)) { it.path }
            val pruned = selectedPaths.filterTo(LinkedHashSet()) { it in existing }
            if (pruned.size != selectedPaths.size) {
                selectedPaths = pruned
            }
        }
    }

    BackHandler(enabled = selectionMode && state.batchDeletingLabel == null) {
        selectionMode = false
        selectedPaths = emptySet()
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val prepared = ArrayList<GhpicPreparedImage>(uris.size)
            var prepareFailed = 0
            var prepareError: String? = null
            for (uri in uris) {
                try {
                    prepared.add(imageProcessor.prepare(uri, compress = state.compress))
                } catch (e: Exception) {
                    prepareFailed++
                    prepareError = e.message ?: "读取图片失败"
                }
            }
            val summary = store.uploadBatch(prepared)
            val totalFailed = summary.failed + prepareFailed
            val copyFormat = store.state.value.copyFormat
            val copiedText = copyFormat.formatAll(summary.urls)
            if (copiedText.isNotBlank()) {
                val label = if (copyFormat == GhpicCopyFormat.MARKDOWN) "ghpic_md" else "ghpic_url"
                clipboardHelper.copy(label, copiedText)
            }
            val title = buildString {
                when {
                    summary.uploaded > 0 && summary.existed > 0 ->
                        append("已上传 ${summary.uploaded} 张，${summary.existed} 张已存在")
                    summary.uploaded > 0 ->
                        append("已上传 ${summary.uploaded} 张")
                    summary.existed > 0 ->
                        append(if (summary.existed == 1) "图片已在仓库中" else "${summary.existed} 张均已在仓库中")
                    else ->
                        append("上传失败")
                }
                if (totalFailed > 0 && (summary.uploaded > 0 || summary.existed > 0)) {
                    append("，失败 $totalFailed 张")
                }
            }
            val subtitle = when {
                summary.urls.size > 1 ->
                    "已复制 ${summary.urls.size} 条${if (copyFormat == GhpicCopyFormat.MARKDOWN) " Markdown" else "链接"}"
                summary.urls.size == 1 ->
                    "已复制${if (copyFormat == GhpicCopyFormat.MARKDOWN) " Markdown" else "图片链接"}"
                else ->
                    summary.lastError ?: prepareError
            }
            toast.show(title, subtitle = subtitle)
        }
    }

    val performSync: suspend () -> Unit = {
        store.syncFromRepo()
            .onSuccess { res ->
                val msg = if (res.added > 0) {
                    "已同步：仓库 ${res.total} 张，新增 ${res.added} 张"
                } else {
                    "已同步：仓库 ${res.total} 张"
                }
                toast.show(msg)
            }
            .onFailure { err ->
                toast.show("同步失败", subtitle = err.message)
            }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Underlying page recorded into sibling backdrop for MochiLightbox blur.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .mochiBackdropSource(backdrop),
        ) {
            MochiLazyCompactTitleScaffold(
                title = if (selectionMode) {
                    if (selectedPaths.isEmpty()) "选择图片" else "已选 ${selectedPaths.size} 张"
                } else {
                    "图传"
                },
                navigationIcon = {
                    if (selectionMode) {
                        MochiBarButton(
                            text = if (allVisibleSelected) "取消全选" else "全选",
                            enabled = !isBusy && visibleItems.isNotEmpty(),
                            onClick = {
                                selectedPaths = if (allVisibleSelected) {
                                    emptySet()
                                } else {
                                    visibleItems.mapTo(LinkedHashSet()) { it.path }
                                }
                            },
                            navId = "ghpic.selectAll",
                        )
                    } else {
                        MochiBackButton(history = backTitle)
                    }
                },
                actions = {
                    if (selectionMode) {
                        MochiBarButton(
                            text = "完成",
                            enabled = !isBusy,
                            onClick = {
                                selectionMode = false
                                selectedPaths = emptySet()
                            },
                            navId = "ghpic.done",
                        )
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
                contentSpacing = 0.dp,
                onRefresh = if (state.config.isReady && !selectionMode && !isBusy) {
                    { performSync() }
                } else {
                    null
                },
            ) {
                if (!state.config.isReady) {
                    item(key = "unconfigured") {
                        val cs = MochiTheme.colorScheme
                        MochiEmptyState(
                            title = state.configError ?: "尚未配置图传仓库",
                            message = "在设置中填写 GitHub Token、用户名和仓库后即可上传图片并生成加速链接。",
                            icon = { MochiLucideIcon("image", size = 34.dp, tint = cs.primary) },
                            action = {
                                MochiButton(onClick = onOpenSettings) {
                                    Text("前往设置")
                                }
                            },
                            modifier = Modifier.padding(top = 48.dp),
                        )
                    }
                    return@MochiLazyCompactTitleScaffold
                }

                if (!selectionMode) {
                    item(key = "upload-controls") {
                        val cs = MochiTheme.colorScheme
                        val busyLabel = state.uploadingLabel
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 18.dp),
                        ) {
                            MochiButton(
                                onClick = {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (busyLabel != null) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        MochiActivityIndicator(size = 18.dp, color = cs.onPrimary)
                                        Text(
                                            text = "上传中 · $busyLabel",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                } else {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        MochiLucideIcon("upload", size = 18.dp, tint = cs.onPrimary)
                                        Text("选择图片上传")
                                    }
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                MochiChip(
                                    label = "转 WebP",
                                    selected = state.compress,
                                    showCheck = true,
                                    enabled = !isBusy,
                                    onClick = { store.setCompress(!state.compress) },
                                )
                                Text(
                                    text = if (state.compress) "原尺寸压缩 · GIF 自动跳过" else "原图直传 · 不转换格式",
                                    style = MochiTheme.textStyles.footnote,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                if (state.historyError != null) {
                    item(key = "history-error") {
                        Text(
                            text = state.historyError.orEmpty(),
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
                        )
                    }
                }

                val total = state.items.size
                item(key = "history-header") {
                    val cs = MochiTheme.colorScheme
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                    ) {
                        Text(
                            text = if (total > 0) "历史图片（$total）" else "历史图片",
                            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Medium),
                            color = cs.onSurfaceVariant,
                        )
                        if (total > 0 && !selectionMode && !isBusy) {
                            Box(
                                modifier = Modifier
                                    .clip(MochiCapsule)
                                    .clickable(role = Role.Button) {
                                        selectionMode = true
                                        selectedPaths = emptySet()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = "选择",
                                    style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.primary,
                                )
                            }
                        }
                    }
                }

                if (visibleItems.isEmpty()) {
                    item(key = "empty-history") {
                        MochiListSection {
                            MochiListRow(
                                title = "暂无历史图片",
                                subtitle = "选择图片上传，或下拉同步仓库已有图片",
                            )
                        }
                    }
                } else {
                    items(
                        items = gridRows,
                        key = { row -> row.first().path },
                    ) { rowItems ->
                        val cs = MochiTheme.colorScheme
                        val cellShape = remember { MochiRoundedRectangle(GRID_CORNER_RADIUS) }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(GRID_GAP),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = GRID_GAP),
                        ) {
                            rowItems.forEach { item ->
                                val isSelected = selectionMode && item.path in selectedPaths
                                val isGif = GhpicUrls.isGif(item.name)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .let { base ->
                                            if (selectionMode) {
                                                base.semantics { selected = isSelected }
                                            } else {
                                                base.mochiLightboxSource(
                                                    state = lightboxState,
                                                    key = item.path,
                                                    cornerRadius = GRID_CORNER_RADIUS,
                                                )
                                            }
                                        }
                                        .clip(cellShape)
                                        .background(cs.surfaceContainer)
                                        .clickable(enabled = state.batchDeletingLabel == null) {
                                            if (selectionMode) {
                                                selectedPaths = if (isSelected) {
                                                    selectedPaths - item.path
                                                } else {
                                                    selectedPaths + item.path
                                                }
                                            } else {
                                                activeLightboxPath = item.path
                                                lightboxState.open(item.path)
                                            }
                                        }
                                        .let { base ->
                                            if (isSelected) {
                                                base.mochiBorder(2.dp, cs.primary, cellShape)
                                            } else {
                                                base
                                            }
                                        },
                                ) {
                                    AsyncImage(
                                        model = item.url,
                                        imageLoader = imageLoader,
                                        contentDescription = item.name,
                                        contentScale = ContentScale.Crop,
                                        onSuccess = { res ->
                                            val size = res.painter.intrinsicSize
                                            if (size.width > 0f && size.height > 0f) {
                                                aspectRatios[item.path] = (size.width / size.height).coerceIn(0.45f, 2.2f)
                                            }
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )

                                    if (isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(cs.primary.copy(alpha = 0.16f)),
                                        )
                                    }

                                    if (isGif) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(5.dp)
                                                .clip(MochiCapsule)
                                                .background(Color.Black.copy(alpha = 0.56f))
                                                .padding(horizontal = 5.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = "GIF",
                                                style = MochiTheme.textStyles.labelSmall.copy(
                                                    fontSize = 10.sp,
                                                    lineHeight = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = Color.White,
                                            )
                                        }
                                    }

                                    if (selectionMode) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isSelected) cs.primary else Color.Black.copy(alpha = 0.28f),
                                                )
                                                .let { badge ->
                                                    if (isSelected) {
                                                        badge
                                                    } else {
                                                        badge.mochiBorder(1.5.dp, Color.White.copy(alpha = 0.9f), CircleShape)
                                                    }
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (isSelected) {
                                                MochiLucideIcon(
                                                    name = "check",
                                                    size = 13.dp,
                                                    tint = cs.onPrimary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            repeat(GRID_COLUMNS - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    if (total > shownCount) {
                        item(key = "load-more") {
                            Box(modifier = Modifier.padding(top = 12.dp)) {
                                MochiListSection {
                                    MochiListButton(
                                        text = "显示更多（还有 ${total - shownCount} 张）",
                                        centered = true,
                                        onClick = { shownCount += PAGE_SIZE },
                                    )
                                }
                            }
                        }
                    }

                    if (selectionMode) {
                        item(key = "selection-spacer") {
                            Spacer(modifier = Modifier.height(88.dp))
                        }
                    }
                }
            }
        }

        // 2. Floating bottom action bar for multi-select batch operations.
        AnimatedVisibility(
            visible = selectionMode,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            val cs = MochiTheme.colorScheme
            val red = MochiPalette.Red.resolve(cs.isDark)
            val hasSelection = selectedItems.isNotEmpty()
            val deletingLabel = state.batchDeletingLabel
            val actionsEnabled = hasSelection && !isBusy

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MochiCapsule)
                    .background(cs.surfaceContainerHigh)
                    .mochiBorder(0.5.dp, cs.outlineVariant.copy(alpha = 0.65f), MochiCapsule)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            ) {
                BatchBarAction(
                    icon = "link",
                    label = "复制链接",
                    contentColor = cs.onSurface,
                    enabled = actionsEnabled,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val text = GhpicCopyFormat.URL.formatAll(selectedItems.map { it.url })
                        clipboardHelper.copy("ghpic_url", text)
                        toast.show("已复制 ${selectedItems.size} 条链接")
                    },
                )
                BatchBarAction(
                    icon = "file-text",
                    label = "Markdown",
                    contentColor = cs.onSurface,
                    enabled = actionsEnabled,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val text = GhpicCopyFormat.MARKDOWN.formatAll(selectedItems.map { it.url })
                        clipboardHelper.copy("ghpic_md", text)
                        toast.show("已复制 ${selectedItems.size} 条 Markdown")
                    },
                )
                BatchBarAction(
                    icon = "trash-2",
                    label = if (deletingLabel != null) "删除 $deletingLabel" else "删除",
                    contentColor = red,
                    enabled = actionsEnabled,
                    loading = deletingLabel != null,
                    modifier = Modifier.weight(1f),
                    onClick = { pendingBatchDelete = selectedItems },
                )
            }
        }

        // 3. Sibling full-screen lightbox overlay.
        MochiLightbox(
            state = lightboxState,
            backdrop = backdrop,
            targetAspectRatio = activeLightboxPath?.let { aspectRatios[it] } ?: 1f,
            caption = { key ->
                val item = itemsByPath[key as? String] ?: return@MochiLightbox
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 20.dp),
                ) {
                    Text(
                        text = GhpicUrls.formatLightboxMeta(item),
                        style = MochiTheme.textStyles.footnote,
                        color = Color.White.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LightboxPillButton(
                            text = "复制链接",
                            background = Color.White.copy(alpha = 0.20f),
                            contentColor = Color.White,
                            onClick = {
                                clipboardHelper.copy("ghpic_url", item.url)
                                toast.show("已复制图片链接")
                            },
                        )
                        LightboxPillButton(
                            text = "Markdown",
                            background = Color.White.copy(alpha = 0.20f),
                            contentColor = Color.White,
                            onClick = {
                                clipboardHelper.copy("ghpic_md", GhpicCopyFormat.MARKDOWN.format(item.url))
                                toast.show("已复制 Markdown")
                            },
                        )
                        LightboxPillButton(
                            text = "删除",
                            background = MochiPalette.Red.dark.copy(alpha = 0.32f),
                            contentColor = Color(0xFFFFB4AB),
                            onClick = {
                                lightboxState.dismiss()
                                pendingDelete = item
                            },
                        )
                    }
                }
            },
        ) { key ->
            val item = itemsByPath[key as? String]
            if (item != null) {
                AsyncImage(
                    model = item.url,
                    imageLoader = imageLoader,
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    val target = pendingDelete
    MochiDialog(
        visible = target != null,
        onDismissRequest = { pendingDelete = null },
        title = "删除这张图片？",
        message = when {
            target == null -> ""
            target.sha.isBlank() -> "该记录缺少文件 SHA，仅会从本机历史中移除，不会删除仓库文件。"
            else -> "将从仓库删除 ${target.path}，已分享的链接将失效。"
        },
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                pendingDelete = null
            },
            MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                val item = target ?: return@MochiDialogAction
                pendingDelete = null
                scope.launch {
                    store.delete(item)
                        .onSuccess { deletedRemote ->
                            toast.show(if (deletedRemote) "已从仓库删除" else "已从本机移除")
                        }
                        .onFailure { err ->
                            toast.show("删除失败", subtitle = err.message)
                        }
                }
            },
        ),
    )

    val batchTarget = pendingBatchDelete
    val batchRemoteCount = batchTarget?.count { it.sha.isNotBlank() } ?: 0
    val batchLocalCount = (batchTarget?.size ?: 0) - batchRemoteCount
    MochiDialog(
        visible = batchTarget != null,
        onDismissRequest = { pendingBatchDelete = null },
        title = "删除选中的 ${batchTarget?.size ?: 0} 张图片？",
        message = when {
            batchTarget == null -> ""
            batchRemoteCount == 0 -> "这些记录缺少文件 SHA，仅会从本机历史中移除，不会删除仓库文件。"
            batchLocalCount == 0 -> "将从仓库删除这 $batchRemoteCount 张图片，已分享的链接将失效。"
            else -> "其中 $batchRemoteCount 张将从仓库删除（链接失效），$batchLocalCount 张仅从本机历史移除。"
        },
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                pendingBatchDelete = null
            },
            MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                val items = batchTarget ?: return@MochiDialogAction
                pendingBatchDelete = null
                scope.launch {
                    val res = store.deleteBatch(items)
                    val succeeded = res.deletedRemote + res.removedLocal
                    val title = when {
                        res.failed == 0 && res.deletedRemote == 0 -> "已从本机移除 ${res.removedLocal} 张"
                        res.failed == 0 -> "已删除 $succeeded 张"
                        succeeded == 0 -> "批量删除失败"
                        else -> "已删除 $succeeded 张，失败 ${res.failed} 张"
                    }
                    toast.show(title, subtitle = if (res.failed > 0) res.lastError else null)
                    selectedPaths = emptySet()
                    if (res.failed == 0 || store.state.value.items.isEmpty()) {
                        selectionMode = false
                    }
                }
            },
        ),
    )
}

@Composable
private fun BatchBarAction(
    icon: String,
    label: String,
    contentColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(MochiCapsule)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled || loading) 1f else 0.38f)
            .padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
        if (loading) {
            MochiActivityIndicator(size = 14.dp, color = contentColor)
        } else {
            MochiLucideIcon(name = icon, size = 15.dp, tint = contentColor)
        }
        Text(
            text = label,
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LightboxPillButton(
    text: String,
    background: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(MochiCapsule)
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 1,
        )
    }
}
