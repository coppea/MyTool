package cn.coppea.mytool.feature.ghpic

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.core.ui.MochiPalette
import coil.ImageLoader
import coil.compose.AsyncImage
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiLightbox
import ui.feice.mochi.basic.MochiSwitch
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
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

private const val PAGE_SIZE = 30
private const val GRID_COLUMNS = 3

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

    val itemsByPath = remember(state.items) { state.items.associateBy { it.path } }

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
            if (!summary.lastUrl.isNullOrBlank()) {
                clipboardHelper.copy("ghpic_url", summary.lastUrl)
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
                !summary.lastUrl.isNullOrBlank() -> "链接已复制"
                else -> summary.lastError ?: prepareError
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
            MochiCompactTitleScaffold(
                title = "图传",
                navigationIcon = { MochiBackButton(history = backTitle) },
                actions = {
                    if (state.config.isReady) {
                        MochiBarGroup(navId = "ghpic.actions") {
                            MochiBarGroupItem(
                                onClick = { scope.launch { performSync() } },
                                navId = "ghpic.sync",
                                contentKey = "refresh-cw",
                                modifier = Modifier.semantics { contentDescription = "从仓库同步" },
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
                onRefresh = if (state.config.isReady) {
                    { performSync() }
                } else {
                    null
                },
            ) {
                val cs = MochiTheme.colorScheme
                if (!state.config.isReady) {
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
                    return@MochiCompactTitleScaffold
                }

                val busyLabel = state.uploadingLabel
                MochiButton(
                    onClick = {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    enabled = busyLabel == null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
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

                MochiListSection {
                    MochiListRow(
                        title = "原尺寸转 WebP",
                        subtitle = "GIF 自动跳过，不限体积",
                        trailing = {
                            MochiSwitch(
                                checked = state.compress,
                                onCheckedChange = { store.setCompress(it) },
                            )
                        },
                    )
                }

                if (state.historyError != null) {
                    Text(
                        text = state.historyError.orEmpty(),
                        style = MochiTheme.textStyles.footnote,
                        color = cs.error,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }

                val total = state.items.size
                val visibleItems = state.items.take(shownCount)

                Text(
                    text = if (total > 0) "历史图片（$total）" else "历史图片",
                    style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Medium),
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp),
                )

                if (visibleItems.isEmpty()) {
                    MochiListSection {
                        MochiListRow(
                            title = "暂无历史图片",
                            subtitle = "选择图片上传，或下拉同步仓库已有图片",
                        )
                    }
                } else {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) {
                        visibleItems.chunked(GRID_COLUMNS).forEach { rowItems ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                rowItems.forEach { item ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .mochiLightboxSource(
                                                state = lightboxState,
                                                key = item.path,
                                                cornerRadius = 14.dp,
                                            )
                                            .clip(MochiRoundedRectangle(14.dp))
                                            .background(cs.surfaceContainer)
                                            .clickable { lightboxState.open(item.path) },
                                    ) {
                                        AsyncImage(
                                            model = item.url,
                                            imageLoader = imageLoader,
                                            contentDescription = item.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                                repeat(GRID_COLUMNS - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    if (total > shownCount) {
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

        // 2. Sibling full-screen lightbox overlay.
        MochiLightbox(
            state = lightboxState,
            backdrop = backdrop,
            targetAspectRatio = 1f,
            caption = { key ->
                val item = itemsByPath[key as? String] ?: return@MochiLightbox
                val sizeText = GhpicUrls.formatBytes(item.size)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 20.dp),
                ) {
                    Text(
                        text = if (sizeText.isNotEmpty()) "${item.name} · $sizeText" else item.name,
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
                                clipboardHelper.copy("ghpic_md", "![](${item.url})")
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
