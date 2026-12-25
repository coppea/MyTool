package cn.coppea.mytool.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.graphics.Color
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
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiEditableGrid
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * Home screen intentionally performs zero network requests.
 * Features are loaded solely from [FeatureDescriptor] entries persisted in local order.
 */
@Composable
fun HomeScreen(
    features: List<FeatureDescriptor>,
    onMoveFeature: (from: Int, to: Int) -> Unit,
    onOpenFeature: (FeatureDescriptor) -> Unit,
    onOpenAppearance: () -> Unit,
) {
    val scrollState = rememberScrollState()
    var editingOrder by rememberSaveable { mutableStateOf(false) }

    MochiLargeTitleScaffold(
        title = "我的工具",
        subtitle = if (editingOrder) "长按拖动调整顺序" else null,
        scrollState = scrollState,
        actions = {
            MochiBarIconButton(
                onClick = { editingOrder = !editingOrder },
                modifier = Modifier.semantics {
                    contentDescription = if (editingOrder) "完成排序" else "调整顺序"
                },
                navId = "home.edit",
                contentKey = if (editingOrder) "check" else "pencil",
            ) {
                MochiLucideIcon(if (editingOrder) "check" else "pencil")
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
            onItemClick = { feature ->
                if (!editingOrder) onOpenFeature(feature)
            },
            scrollState = scrollState,
            rowHeight = 116.dp,
        ) { feature, _ ->
            FeatureTile(feature = feature)
        }

        Text(
            text = BuildConfig.VERSION_TAG,
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 16.dp),
        )
    }
}

@Composable
private fun FeatureTile(feature: FeatureDescriptor) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.Start,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(MochiTheme.shapes.small)
                .background(Color(feature.accentColor)),
            contentAlignment = Alignment.Center,
        ) {
            MochiLucideIcon(
                name = feature.iconName,
                size = 20.dp,
                tint = Color.White,
            )
        }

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
