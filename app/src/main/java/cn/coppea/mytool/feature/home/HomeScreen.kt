package cn.coppea.mytool.feature.home

import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiMorphIcon
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.icons.rememberMochiLucideIcon
import ui.feice.mochi.list.MochiEditableGrid
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
fun HomeScreen(
    features: List<FeatureDescriptor>,
    spans: Map<String, Int>,
    onMoveFeature: (from: Int, to: Int) -> Unit,
    onSpanChange: (FeatureDescriptor, Int) -> Unit,
    onOpenFeature: (FeatureDescriptor) -> Unit,
    onOpenAppearance: () -> Unit,
) {
    val scrollState = rememberScrollState()
    var editingOrder by rememberSaveable { mutableStateOf(false) }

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
            MochiBarIconButton(
                onClick = onOpenAppearance,
                modifier = Modifier.semantics { contentDescription = "外观与材质" },
                navId = "home.appearance",
                contentKey = "palette",
            ) {
                MochiLucideIcon("palette")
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

        Text(
            text = BuildConfig.VERSION_TAG,
            style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 16.dp),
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
                    .clip(MochiTheme.shapes.medium)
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
