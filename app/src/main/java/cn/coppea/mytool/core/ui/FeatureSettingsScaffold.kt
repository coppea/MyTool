package cn.coppea.mytool.core.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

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

/**
 * Shared settings screen for services configured with a base URL and API token.
 */
@Composable
fun BaseTokenSettingsScreen(
    title: String,
    saveNavId: String,
    savedBase: String,
    savedToken: String,
    sectionFooter: String,
    tokenPlaceholder: String = "Bearer API Token",
    saveSuccessMessage: String,
    clearDialogTitle: String,
    clearSuccessMessage: String,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onSave: (base: String, token: String) -> Result<*>,
    onClear: () -> Result<*>,
    onSaved: () -> Unit,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    var baseInput by remember(savedBase) { mutableStateOf(savedBase) }
    var tokenInput by remember(savedToken) { mutableStateOf(savedToken) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    FeatureSettingsScaffold(
        title = title,
        navigationIcon = { MochiBackButton(history = backTitle) },
        actions = {
            MochiBarButton(
                text = "保存",
                onClick = {
                    onSave(baseInput, tokenInput)
                        .onSuccess {
                            errorText = null
                            toast.show(saveSuccessMessage)
                            onSaved()
                        }
                        .onFailure { err ->
                            errorText = err.message ?: "保存失败"
                        }
                },
                navId = saveNavId,
            )
        },
    ) {
        MochiListSection(
            header = "服务配置",
            footer = sectionFooter,
        ) {
            MochiListTextFieldRow(
                label = "地址",
                value = baseInput,
                onValueChange = {
                    baseInput = it
                    errorText = null
                },
                placeholder = "https://example.com",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            MochiListTextFieldRow(
                label = "Token",
                value = tokenInput,
                onValueChange = {
                    tokenInput = it
                    errorText = null
                },
                placeholder = tokenPlaceholder,
                secure = true,
            )
        }

        if (!errorText.isNullOrBlank()) {
            Text(
                text = errorText.orEmpty(),
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        extraContent?.invoke(this)

        if (savedBase.isNotBlank() || savedToken.isNotBlank()) {
            MochiListSection {
                MochiListButton(
                    text = "清空配置",
                    destructive = true,
                    centered = true,
                    onClick = { confirmClear = true },
                )
            }
        }
    }

    MochiDialog(
        visible = confirmClear,
        onDismissRequest = { confirmClear = false },
        title = clearDialogTitle,
        message = "将从本机安全存储中删除已保存的服务地址和 Token。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                confirmClear = false
            },
            MochiDialogAction("清空", MochiDialogActionRole.Destructive) {
                confirmClear = false
                onClear()
                    .onSuccess {
                        baseInput = ""
                        tokenInput = ""
                        errorText = null
                        toast.show(clearSuccessMessage)
                    }
                    .onFailure { err ->
                        errorText = err.message ?: "清空失败"
                    }
            },
        ),
    )
}
