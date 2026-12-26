package cn.coppea.mytool.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.registry.FeatureDescriptor
import cn.coppea.mytool.feature.update.AppUpdater
import cn.coppea.mytool.feature.update.UpdateResult
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glow.mochiPressIndication
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val TileShape = MochiRoundedRectangle(MochiListDefaults.SectionCorner)
private val TileHeight = 112.dp
private val GridSpacing = 12.dp

@Composable
fun HomeScreen(
    features: List<FeatureDescriptor>,
    updater: AppUpdater,
    toast: MochiToastState,
    onOpenFeature: (FeatureDescriptor) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }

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
                            modifier = Modifier.weight(1f),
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
                .heightIn(min = 44.dp)
                .clip(MochiCapsule)
                .clickable(
                    enabled = !checking,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = mochiPressIndication(MochiCapsule),
                ) {
                    checking = true
                    scope.launch {
                        try {
                            updater.checkAndDownload()
                                .onSuccess { result ->
                                    when (result) {
                                        is UpdateResult.Downloading ->
                                            toast.show("发现新版本 ${result.tag}，已交由系统下载", subtitle = "完成后点通知安装")
                                        UpdateResult.Latest ->
                                            toast.show("已是最新版 ${updater.localTag}")
                                        is UpdateResult.Dev ->
                                            toast.show("当前为开发版，远端最新 ${result.remoteTag}")
                                    }
                                }
                                .onFailure { err ->
                                    toast.show("检查更新失败", subtitle = err.message)
                                }
                        } finally {
                            checking = false
                        }
                    }
                }
                .padding(top = 10.dp, bottom = 18.dp)
                .semantics { contentDescription = "版本 ${updater.localTag}，点击检查更新" },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (checking) "检查中…" else updater.localTag,
                style = MochiTheme.textStyles.footnote,
                textAlign = TextAlign.Center,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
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
                .fillMaxWidth()
                .heightIn(min = TileHeight)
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
