package cn.coppea.mytool.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.BuildConfig
import cn.coppea.mytool.core.registry.FeatureDescriptor
import cn.coppea.mytool.core.ui.MochiIconTileShape
import cn.coppea.mytool.core.ui.MochiPalette
import cn.coppea.mytool.feature.update.AutoDownloadAction
import cn.coppea.mytool.feature.update.UpdateApiException
import cn.coppea.mytool.feature.update.UpdateSheet
import cn.coppea.mytool.feature.update.UpdateStore
import cn.coppea.mytool.feature.update.UpdateVerdict
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.mochiSheetBackdrop
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.effect.content.MochiMorphIcon
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.icons.rememberMochiLucideIcon
import ui.feice.mochi.list.MochiEditableGrid
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    features: List<FeatureDescriptor>,
    spans: Map<String, Int>,
    updateStore: UpdateStore,
    toast: MochiToastState,
    onMoveFeature: (from: Int, to: Int) -> Unit,
    onSpanChange: (FeatureDescriptor, Int) -> Unit,
    onOpenFeature: (FeatureDescriptor) -> Unit,
) {
    val scrollState = rememberScrollState()
    var editingOrder by rememberSaveable { mutableStateOf(false) }
    val updateSheet = rememberMochiSheetState()
    val updateState by updateStore.state.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val outcome = updateStore.checkOnStartupIfEnabled()
        if (outcome?.downloadAction == AutoDownloadAction.STARTED) {
            toast.show("发现新版本 ${outcome.release.tag}，已开始后台下载")
        }
    }

    val cs = MochiTheme.colorScheme
    val dl = updateState.download
    val footerText = when {
        updateState.checking -> "检查中…"
        updateState.hasAvailableUpdate && dl.isActive -> {
            val pct = dl.progress?.let { " ${(it * 100).toInt()}%" }.orEmpty()
            "正在下载 ${dl.tag}$pct"
        }
        updateState.isCurrentReleaseDownloaded -> "${dl.tag} 已下载"
        updateState.hasAvailableUpdate -> "${BuildConfig.VERSION_TAG} · 有新版本 ${updateState.release?.tag.orEmpty()}"
        else -> BuildConfig.VERSION_TAG
    }
    val footerColor = when {
        updateState.isCurrentReleaseDownloaded -> MochiPalette.Green.resolve(cs.isDark)
        updateState.hasAvailableUpdate -> cs.primary
        else -> cs.onSurfaceVariant
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .mochiSheetBackdrop(updateSheet),
    ) {
        MochiLargeTitleScaffold(
            title = "我的工具",
            subtitle = if (editingOrder) "拖动排序或调整卡片宽度" else null,
            scrollState = scrollState,
            actions = {
                val editIconName = if (editingOrder) "check" else "pencil"
                val editIconVector = rememberMochiLucideIcon(editIconName)
                MochiBarIconButton(
                    onClick = { editingOrder = !editingOrder },
                    modifier = Modifier.semantics {
                        contentDescription = if (editingOrder) "完成编辑" else "整理工具"
                    },
                    navId = "home.edit",
                    contentKey = editIconName,
                ) {
                    if (editIconVector != null) {
                        MochiMorphIcon(editIconVector)
                    } else {
                        MochiLucideIcon(editIconName)
                    }
                }
            },
        ) {
            MochiEditableGrid(
                items = features.toImmutableList(),
                key = { it.id.key },
                onMove = onMoveFeature,
                editing = editingOrder,
                span = { feature -> spans[feature.id.key] ?: feature.defaultSpan },
                onSpanChange = onSpanChange,
                onItemClick = if (editingOrder) null else ({ feature -> onOpenFeature(feature) }),
                scrollState = scrollState,
                rowHeight = 112.dp,
            ) { feature, actualSpan ->
                FeatureTile(feature = feature, actualSpan = actualSpan)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            if (updateState.checking) return@combinedClickable
                            if (!updateState.hasToken) {
                                updateSheet.show()
                                return@combinedClickable
                            }
                            scope.launch {
                                updateStore.checkAndAutoDownload(silent = false)
                                    .onSuccess { outcome ->
                                        when (outcome.verdict) {
                                            UpdateVerdict.AVAILABLE -> when (outcome.downloadAction) {
                                                AutoDownloadAction.STARTED ->
                                                    toast.show("发现新版本 ${outcome.release.tag}，已推送至系统下载")
                                                AutoDownloadAction.ALREADY_DOWNLOADING ->
                                                    toast.show("${outcome.release.tag} 正在系统下载中")
                                                AutoDownloadAction.ALREADY_DOWNLOADED ->
                                                    toast.show("${outcome.release.tag} 已下载，请在系统下载管理中安装")
                                                AutoDownloadAction.FAILED ->
                                                    toast.show("自动下载失败", subtitle = outcome.downloadError)
                                                AutoDownloadAction.NONE -> Unit
                                            }
                                            UpdateVerdict.LATEST,
                                            UpdateVerdict.LOCAL_NEWER ->
                                                toast.show("已是最新版 ${BuildConfig.VERSION_TAG}")
                                            UpdateVerdict.DEV ->
                                                toast.show("当前为开发版，远端最新 ${outcome.release.tag}")
                                            UpdateVerdict.UNKNOWN ->
                                                toast.show("暂无法识别远端版本：${outcome.release.tag}")
                                        }
                                    }
                                    .onFailure { err ->
                                        toast.show("检查更新失败", subtitle = err.message)
                                        if (err is UpdateApiException && (err.statusCode == 401 || err.statusCode == 404)) {
                                            updateSheet.show()
                                        }
                                    }
                            }
                        },
                        onLongClick = { updateSheet.show() },
                    )
                    .padding(top = 10.dp, bottom = 18.dp)
                    .semantics { contentDescription = "版本 ${BuildConfig.VERSION_TAG}，点击检查更新，长按打开更新设置" },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = footerText,
                    style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                    color = footerColor,
                )
            }
        }

        UpdateSheet(
            state = updateSheet,
            store = updateStore,
            toast = toast,
        )
    }
}

@Composable
private fun FeatureTile(
    feature: FeatureDescriptor,
    actualSpan: Int,
) {
    val containerColor = MochiDefaults.groupedContainer()
    val tileModifier = Modifier
        .fillMaxSize()
        .mochiNavSource("tool-${feature.id.key}", MochiListDefaults.SectionCorner, containerColor)
        .padding(MochiDefaults.PageHorizontalPadding)

    if (actualSpan >= 2) {
        Row(
            modifier = tileModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(MochiIconTileShape)
                    .background(MochiTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                MochiLucideIcon(
                    name = feature.iconName,
                    size = 24.dp,
                    tint = MochiTheme.colorScheme.onPrimaryContainer,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = feature.title,
                    style = MochiTheme.textStyles.headlineSmall,
                    color = MochiTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = feature.subtitle,
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            MochiLucideIcon(
                name = "chevron-right",
                size = 18.dp,
                tint = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        Column(
            modifier = tileModifier,
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.Start,
        ) {
            MochiLucideIcon(
                name = feature.iconName,
                size = 28.dp,
                tint = MochiTheme.colorScheme.primary,
            )

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = feature.title,
                    style = MochiTheme.textStyles.body,
                    color = MochiTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = feature.subtitle,
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
