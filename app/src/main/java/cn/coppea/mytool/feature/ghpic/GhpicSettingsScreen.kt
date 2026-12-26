package cn.coppea.mytool.feature.ghpic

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
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.theme.MochiTheme

@Composable
fun GhpicSettingsScreen(
    store: GhpicStore,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onSaved: () -> Unit,
) {
    val state by store.state.collectAsState()
    var tokenInput by remember(state.config.token) { mutableStateOf(state.config.token) }
    var ownerInput by remember(state.config.owner) { mutableStateOf(state.config.owner) }
    var repoInput by remember(state.config.repo) { mutableStateOf(state.config.repo) }
    var branchInput by remember(state.config.branch) { mutableStateOf(state.config.branch) }
    var dirInput by remember(state.config.dir) { mutableStateOf(state.config.dir) }
    var urlTplInput by remember(state.config.urlTpl) { mutableStateOf(state.config.urlTpl) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    FeatureSettingsScaffold(
        title = "图传设置",
        navigationIcon = { MochiBackButton(history = backTitle) },
        actions = {
            MochiBarButton(
                text = "保存",
                onClick = {
                    store.saveConfig(
                        rawToken = tokenInput,
                        rawOwner = ownerInput,
                        rawRepo = repoInput,
                        rawBranch = branchInput,
                        rawDir = dirInput,
                        rawUrlTpl = urlTplInput,
                    ).onSuccess {
                        errorText = null
                        toast.show("已保存图传配置")
                        onSaved()
                    }.onFailure { err ->
                        errorText = err.message ?: "保存失败"
                    }
                },
                navId = "ghpic.save",
            )
        },
    ) {
        MochiListSection(
            header = "GitHub 凭据",
            footer = "建议使用仅含目标仓库 Contents 读写权限的 fine-grained Token，加密保存在本机 Keystore。",
        ) {
            MochiListTextFieldRow(
                label = "Token",
                value = tokenInput,
                onValueChange = {
                    tokenInput = it
                    errorText = null
                },
                placeholder = "GitHub Token",
                secure = true,
            )
        }

        MochiListSection(header = "仓库与目录") {
            MochiListTextFieldRow(
                label = "用户名",
                value = ownerInput,
                onValueChange = {
                    ownerInput = it
                    errorText = null
                },
                placeholder = "owner",
            )
            MochiListTextFieldRow(
                label = "仓库",
                value = repoInput,
                onValueChange = {
                    repoInput = it
                    errorText = null
                },
                placeholder = "repo",
            )
            MochiListTextFieldRow(
                label = "分支",
                value = branchInput,
                onValueChange = { branchInput = it },
                placeholder = "main",
            )
            MochiListTextFieldRow(
                label = "目录",
                value = dirInput,
                onValueChange = { dirInput = it },
                placeholder = "app",
            )
        }

        MochiListSection(
            header = "加速链接模板",
            footer = "可用占位符：{owner} {repo} {branch} {path}。留空默认使用 jsDelivr。",
        ) {
            MochiListTextFieldRow(
                label = "模板",
                value = urlTplInput,
                onValueChange = { urlTplInput = it },
                placeholder = GhpicConfig.DEFAULT_URL_TEMPLATE,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
        }

        MochiListSection(
            header = "上传偏好",
            footer = "上传完成后自动按所选格式复制链接；多张上传按换行拼接。",
        ) {
            MochiListPickerRow(
                title = "上传后默认复制",
                options = GhpicCopyFormat.entries.map { it.label }.toImmutableList(),
                selectedIndex = GhpicCopyFormat.entries.indexOf(state.copyFormat).coerceAtLeast(0),
                onSelect = { idx ->
                    store.setCopyFormat(GhpicCopyFormat.entries.getOrElse(idx) { GhpicCopyFormat.URL })
                },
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

        if (state.config.isReady || state.config.token.isNotBlank()) {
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
        title = "清空图传配置？",
        message = "将从本机安全存储中删除已保存的 Token 与仓库配置，本地历史记录会保留。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                confirmClear = false
            },
            MochiDialogAction("清空", MochiDialogActionRole.Destructive) {
                confirmClear = false
                store.clearConfig()
                    .onSuccess {
                        tokenInput = ""
                        ownerInput = ""
                        repoInput = ""
                        branchInput = GhpicConfig.DEFAULT_BRANCH
                        dirInput = GhpicConfig.DEFAULT_DIR
                        urlTplInput = GhpicConfig.DEFAULT_URL_TEMPLATE
                        errorText = null
                        toast.show("已清空图传配置")
                    }
                    .onFailure { err ->
                        errorText = err.message ?: "清空失败"
                    }
            },
        ),
    )
}
