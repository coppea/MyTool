package cn.coppea.mytool.core.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiCompactTitleScaffold

/**
 * Shared scaffold for every feature's independent settings page.
 * Ensures every tool exposes its isolated configuration and collapsible "使用边界" card consistently.
 */
@Composable
fun FeatureSettingsScaffold(
    title: String,
    usageFacts: List<Pair<String, String>>,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    MochiCompactTitleScaffold(
        title = title,
        navigationIcon = navigationIcon,
        actions = actions,
    ) {
        content()
        if (usageFacts.isNotEmpty()) {
            UsageBoundarySection(facts = usageFacts)
        }
    }
}

@Composable
private fun UsageBoundarySection(facts: List<Pair<String, String>>) {
    var expanded by rememberSaveable { mutableStateOf(false) }

    MochiListSection(header = "使用边界") {
        MochiListRow(
            title = if (expanded) "收起说明" else "展开查看数据与安全边界",
            onClick = { expanded = !expanded },
            trailing = {
                MochiLucideIcon(
                    name = if (expanded) "chevron-up" else "chevron-down",
                )
            },
        )
        if (expanded) {
            facts.forEach { (label, detail) ->
                MochiListRow(
                    title = label,
                    subtitle = detail,
                )
            }
        }
    }
}
