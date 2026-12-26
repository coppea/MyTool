package cn.coppea.mytool.feature.ghpic

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.coppea.mytool.core.theme.AppTone
import cn.coppea.mytool.core.ui.ClipboardHelper
import coil.ImageLoader
import coil.compose.AsyncImage
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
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
import ui.feice.mochi.effect.glow.mochiPressIndication
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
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
    val aspectRatios = remember { mutableStateMapOf<String, Float>() }

    val itemsByPath = remember(state.items) { state.items.associateBy { it.path } }
    val visibleItems = remember(state.items, shownCount) { state.items.take(shownCount) }
    val gridRows = remember(visibleItems) { visibleItems.chunked(GRID_COLUMNS) }
    val isBusy = state.uploadingLabel != null || state.syncing || state.deleting

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val summary = store.uploadSources(uris) { uri, compress ->
                imageProcessor.prepare(uri, compress = compress)
            }
            val copiedText = summary.urls.filter { it.isNotBlank() }.joinToString("\n")
            if (copiedText.isNotBlank()) {
                clipboardHelper.copy("ghpic_url", copiedText)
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
                if (summary.failed > 0 && (summary.uploaded > 0 || summary.existed > 0)) {
                    append("，失败 ${summary.failed} 张")
                }
            }
            val subtitle = when {
                summary.urls.size > 1 -> "已复制 ${summary.urls.size} 条链接"
                summary.urls.size == 1 -> "已复制图片链接"
                else -> summary.lastError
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
                title = "图传",
                navigationIcon = { MochiBackButton(history = backTitle) },
                actions = {
                    MochiBarIconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.semantics { contentDescription = "设置" },
                        navId = "feature.settings",
                        contentKey = "settings",
                    ) {
                        MochiLucideIcon("settings")
                    }
                },
                contentSpacing = 0.dp,
                onRefresh = if (state.config.isReady && !isBusy) {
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
                                        text = "上传中，$busyLabel",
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
                                text = if (state.compress) "原尺寸压缩，GIF 自动跳过" else "原图直传，不转换格式",
                                style = MochiTheme.textStyles.footnote,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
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
                    Text(
                        text = if (total > 0) "历史图片（$total）" else "历史图片",
                        style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Medium),
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                    )
                }

                if (visibleItems.isEmpty()) {
                    item(key = "empty-history") {
                        MochiEmptyState(
                            title = "暂无历史图片",
                            message = "选择图片上传，或下拉同步仓库已有图片",
                            icon = {
                                MochiLucideIcon(
                                    "image",
                                    size = 34.dp,
                                    tint = MochiTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            modifier = Modifier.padding(top = 24.dp),
                        )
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
                                val isGif = GhpicUrls.isGif(item.name)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .mochiLightboxSource(
                                            state = lightboxState,
                                            key = item.path,
                                            cornerRadius = GRID_CORNER_RADIUS,
                                        )
                                        .clip(cellShape)
                                        .background(cs.surfaceContainer)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = mochiPressIndication(cellShape),
                                        ) { lightboxState.open(item.path) },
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
                }
            }
        }

        // 2. Sibling full-screen lightbox overlay.
        val activeLightboxKey = lightboxState.activeKey as? String
        MochiLightbox(
            state = lightboxState,
            backdrop = backdrop,
            targetAspectRatio = activeLightboxKey?.let { aspectRatios[it] } ?: 1f,
            caption = { key ->
                val item = itemsByPath[key as? String] ?: return@MochiLightbox
                val baseColors = MochiButtonDefaults.colors(MochiButtonStyle.Tonal)
                val pillColors = baseColors.copy(
                    container = Color.White.copy(alpha = 0.20f),
                    content = Color.White,
                    pressedContainer = Color.White.copy(alpha = 0.30f),
                    disabledContainer = Color.White.copy(alpha = 0.10f),
                    disabledContent = Color.White.copy(alpha = 0.45f),
                )
                val dangerColors = baseColors.copy(
                    container = AppTone.Red.dark.copy(alpha = 0.34f),
                    content = Color(0xFFFFB4AB),
                    pressedContainer = AppTone.Red.dark.copy(alpha = 0.48f),
                    disabledContainer = AppTone.Red.dark.copy(alpha = 0.18f),
                    disabledContent = Color(0xFFFFB4AB).copy(alpha = 0.45f),
                )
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
                        MochiButton(
                            onClick = {
                                clipboardHelper.copy("ghpic_url", item.url)
                                toast.show("已复制图片链接")
                            },
                            style = MochiButtonStyle.Tonal,
                            colors = pillColors,
                            minHeight = 44.dp,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = "复制链接",
                                style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                            )
                        }
                        MochiButton(
                            onClick = {
                                lightboxState.dismiss()
                                pendingDelete = item
                            },
                            enabled = !isBusy,
                            style = MochiButtonStyle.Tonal,
                            colors = dangerColors,
                            minHeight = 44.dp,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = "删除",
                                style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                            )
                        }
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
                    onSuccess = { res ->
                        val size = res.painter.intrinsicSize
                        if (size.width > 0f && size.height > 0f) {
                            aspectRatios[item.path] = (size.width / size.height).coerceIn(0.45f, 2.2f)
                        }
                    },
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
}
