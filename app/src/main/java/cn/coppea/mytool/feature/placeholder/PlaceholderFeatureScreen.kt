package cn.coppea.mytool.feature.placeholder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.registry.FeatureDescriptor
import cn.coppea.mytool.core.ui.FeatureSettingsScaffold
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
fun PlaceholderFeatureScreen(
    feature: FeatureDescriptor,
    backTitle: (String) -> String,
    onOpenSettings: () -> Unit,
) {
    MochiCompactTitleScaffold(
        title = feature.title,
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
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 56.dp, bottom = 16.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(MochiTheme.shapes.largeIncreased)
                    .background(MochiTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                MochiLucideIcon(
                    name = feature.iconName,
                    size = 34.dp,
                    tint = MochiTheme.colorScheme.onPrimaryContainer,
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = feature.title,
                    style = MochiTheme.textStyles.headlineSmall.copy(textAlign = TextAlign.Center),
                    color = MochiTheme.colorScheme.onSurface,
                )
                Text(
                    text = "即将重新设计并接入 · ${feature.subtitle}",
                    style = MochiTheme.textStyles.body.copy(textAlign = TextAlign.Center),
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }

            MochiButton(
                onClick = onOpenSettings,
                style = MochiButtonStyle.Tonal,
            ) {
                Text("打开设置")
            }
        }
    }
}

@Composable
fun PlaceholderSettingsScreen(
    feature: FeatureDescriptor,
    backTitle: (String) -> String,
) {
    FeatureSettingsScaffold(
        title = "${feature.title}设置",
        navigationIcon = { MochiBackButton(history = backTitle) },
    ) {
        MochiListSection {
            MochiListRow(
                title = "暂无配置项",
                subtitle = "该工具的设置将在功能接入时按需添加。",
            )
        }
    }
}
