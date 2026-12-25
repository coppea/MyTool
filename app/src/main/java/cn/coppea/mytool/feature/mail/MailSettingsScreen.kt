package cn.coppea.mytool.feature.mail

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.FeatureSettingsScaffold
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.theme.MochiTheme

@Composable
fun MailSettingsScreen(
    store: MailStore,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onSaved: () -> Unit,
) {
    val state by store.state.collectAsState()
    var baseInput by remember(state.config.base) { mutableStateOf(state.config.base) }
    var tokenInput by remember(state.config.apiToken) { mutableStateOf(state.config.apiToken) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    FeatureSettingsScaffold(
        title = "邮件追踪设置",
        navigationIcon = { MochiBackButton(history = backTitle) },
        actions = {
            MochiBarButton(
                text = "保存",
                onClick = {
                    store.saveConfig(baseInput, tokenInput)
                        .onSuccess {
                            errorText = null
                            toast.show("已保存邮件追踪配置")
                            onSaved()
                        }
                        .onFailure { err ->
                            errorText = err.message ?: "保存失败"
                        }
                },
                navId = "mail.save",
            )
        },
    ) {
        MochiListSection(
            header = "服务配置",
            footer = "公网地址仅支持 https://，本机或内网可使用 http://。Token 仅加密保存在本机 Keystore 中。",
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
                placeholder = "API Token",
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

        MochiListSection(header = "使用说明") {
            MochiListRow(
                title = "免打扰",
                subtitle = "默认自动屏蔽创建 IP 与后端 OFFICE_IP，无需手动忽略",
            )
            MochiListRow(
                title = "防误报",
                subtitle = "网关与隐私预取仅计入扫描次数；同公司收件人请开启 60 秒冷静期",
            )
            MochiListRow(
                title = "插入像素",
                subtitle = "QQ 选「网络照片」，163 选「网址 URL」，其他客户端用源代码粘贴 HTML",
            )
        }

        if (state.config.base.isNotBlank() || state.config.apiToken.isNotBlank()) {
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
        title = "清空邮件追踪配置？",
        message = "将从本机安全存储中删除已保存的服务地址和 Token。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                confirmClear = false
            },
            MochiDialogAction("清空", MochiDialogActionRole.Destructive) {
                confirmClear = false
                store.clearConfig()
                    .onSuccess {
                        baseInput = ""
                        tokenInput = ""
                        errorText = null
                        toast.show("已清空邮件追踪配置")
                    }
                    .onFailure { err ->
                        errorText = err.message ?: "清空失败"
                    }
            },
        ),
    )
}
