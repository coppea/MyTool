package cn.coppea.mytool.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.registry.FeatureDescriptor
import cn.coppea.mytool.core.ui.MochiPalette
import cn.coppea.mytool.feature.update.AutoDownloadAction
import cn.coppea.mytool.feature.update.UpdateApiException
import cn.coppea.mytool.feature.update.UpdateSheet
import cn.coppea.mytool.feature.update.UpdateStore
import cn.coppea.mytool.feature.update.UpdateVerdict
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.mochiSheetBackdrop
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val TileShape = MochiRoundedRectangle(MochiListDefaults.SectionCorner)
private val TileHeight = 112.dp
private val GridSpacing = 12.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    features: List<FeatureDescriptor>,
    updateStore: UpdateStore,
    toast: MochiToastState,
    onOpenFeature: (FeatureDescriptor) -> Unit,
) {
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
        updateState.hasAvailableUpdate -> "${updateState.localTag} · 有新版本 ${updateState.release?.tag.orEmpty()}"
        else -> updateState.localTag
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
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(GridSpacing),
            ) {
                features.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(GridSpacing),
                    ) {
                        rowItems.forEach { feature ->
                            FeatureTile(
                                feature = feature,
                                onClick = { onOpenFeature(feature) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(TileHeight),
                            )
                        }
                        if (rowItems.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            if (updateState.checking) return@combinedClickable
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
                                                toast.show("已是最新版 ${updateState.localTag}")
                                            UpdateVerdict.DEV ->
                                                toast.show("当前为开发版，远端最新 ${outcome.release.tag}")
                                            UpdateVerdict.UNKNOWN ->
                                                toast.show("暂无法识别远端版本：${outcome.release.tag}")
                                        }
                                    }
                                    .onFailure { err ->
                                        toast.show("检查更新失败", subtitle = err.message)
                                        if (err is UpdateApiException && (err.statusCode == 401 || err.statusCode == 403)) {
                                            updateSheet.show()
                                        }
                                    }
                            }
                        },
                        onLongClick = { updateSheet.show() },
                    )
                    .padding(top = 10.dp, bottom = 18.dp)
                    .semantics { contentDescription = "版本 ${updateState.localTag}，点击检查更新，长按打开更新设置" },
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
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = MochiDefaults.groupedContainer()
    MochiSurface(
        modifier = modifier,
        shape = TileShape,
        color = containerColor,
        contentColor = MochiTheme.colorScheme.onSurface,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .mochiNavSource("tool-${feature.id.key}", MochiListDefaults.SectionCorner, containerColor)
                .padding(MochiDefaults.PageHorizontalPadding),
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
