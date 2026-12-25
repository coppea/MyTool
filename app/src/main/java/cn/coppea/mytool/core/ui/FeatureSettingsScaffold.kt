package cn.coppea.mytool.core.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import ui.feice.mochi.navigation.MochiCompactTitleScaffold

/**
 * Shared scaffold for each tool's independent settings page.
 */
@Composable
fun FeatureSettingsScaffold(
    title: String,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    MochiCompactTitleScaffold(
        title = title,
        navigationIcon = navigationIcon,
        actions = actions,
        content = content,
    )
}
