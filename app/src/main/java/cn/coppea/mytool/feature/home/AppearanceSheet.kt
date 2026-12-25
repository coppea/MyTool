package cn.coppea.mytool.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.theme.AppearanceConfig
import cn.coppea.mytool.core.theme.DarkPreference
import cn.coppea.mytool.core.theme.ThemePreset
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetState
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection

@Composable
fun AppearanceSheet(
    state: MochiSheetState,
    config: AppearanceConfig,
    onUpdate: ((AppearanceConfig) -> AppearanceConfig) -> Unit,
) {
    val presets = ThemePreset.entries
    val darkModes = DarkPreference.entries

    MochiSheet(state = state) {
        MochiSheetHeader(
            title = "外观与材质",
            actions = {
                MochiBarIconButton(
                    onClick = { state.hide() },
                    modifier = Modifier.semantics { contentDescription = "关闭" },
                ) {
                    MochiLucideIcon("x")
                }
            },
        )
        MochiSheetContent {
            Column(
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.padding(bottom = 16.dp),
            ) {
                MochiListSection(header = "外观预设") {
                    MochiSegmentedControl(
                        selectedIndex = presets.indexOf(config.preset).coerceAtLeast(0),
                        onSelect = { idx -> onUpdate { it.copy(preset = presets[idx]) } },
                        items = presets.map { it.label }.toImmutableList(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }

                MochiListSection(header = "明暗模式") {
                    MochiSegmentedControl(
                        selectedIndex = darkModes.indexOf(config.dark).coerceAtLeast(0),
                        onSelect = { idx -> onUpdate { it.copy(dark = darkModes[idx]) } },
                        items = darkModes.map { it.label }.toImmutableList(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                    MochiListRow(
                        title = "纯黑深色画布",
                        subtitle = "OLED 屏幕深色模式下使用 #000000 背景",
                        trailing = {
                            MochiSwitch(
                                checked = config.pureBlackDark,
                                onCheckedChange = { checked -> onUpdate { it.copy(pureBlackDark = checked) } },
                            )
                        },
                    )
                }

                MochiListSection(header = "颜色与材质") {
                    val dynamicEnabled = config.preset == ThemePreset.Default
                    MochiListRow(
                        title = "壁纸动态取色",
                        subtitle = if (dynamicEnabled) "Android 12+ 跟随系统壁纸主色" else "仅默认外观支持壁纸取色",
                        enabled = dynamicEnabled,
                        trailing = {
                            MochiSwitch(
                                checked = config.dynamicColor,
                                enabled = dynamicEnabled,
                                onCheckedChange = { checked -> onUpdate { it.copy(dynamicColor = checked) } },
                            )
                        },
                    )
                    MochiListRow(
                        title = "液态玻璃材质",
                        subtitle = "Android 13+ 实时折射，旧系统自动降级",
                        trailing = {
                            MochiSwitch(
                                checked = config.glass,
                                onCheckedChange = { checked -> onUpdate { it.copy(glass = checked) } },
                            )
                        },
                    )
                }
            }
        }
    }
}
