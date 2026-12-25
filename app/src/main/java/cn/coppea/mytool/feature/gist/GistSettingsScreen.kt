package cn.coppea.mytool.feature.gist

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.FeatureSettingsScaffold
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.theme.MochiTheme

@Composable
fun GistSettingsScreen(
    store: GistStore,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onSaved: () -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()

    var tokenInput by remember(state.config.token) { mutableStateOf(state.config.token) }
    var gistRefInput by remember(state.config.gistId) { mutableStateOf(state.config.gistId) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    var loadingList by remember { mutableStateOf(false) }
    var pickedGists by remember { mutableStateOf<List<GistListItem>>(emptyList()) }
    var listMessage by remember { mutableStateOf<String?>(null) }

    val cs = MochiTheme.colorScheme

    FeatureSettingsScaffold(
        title = "Gist 设置",
        navigationIcon = { MochiBackButton(history = backTitle) },
        actions = {
            MochiBarButton(
                text = "保存",
                onClick = {
                    store.saveConfig(tokenInput, gistRefInput)
                        .onSuccess {
                            errorText = null
                            toast.show("已保存 Gist 配置")
                            onSaved()
                        }
                        .onFailure { err ->
                            errorText = err.message ?: "保存失败"
                        }
                },
                navId = "gist.settings.save",
            )
        },
    ) {
        MochiListSection(
            header = "GitHub 连接",
            footer = "全程直连 api.github.com，不依赖 github.com。Token 仅加密保存在本机 Android Keystore 中。",
        ) {
            MochiListTextFieldRow(
                label = "Token",
                value = tokenInput,
                onValueChange = {
                    tokenInput = it
                    errorText = null
                },
                placeholder = "GitHub Token（需 gist 权限）",
                secure = true,
            )
            MochiListTextFieldRow(
                label = "默认 Gist",
                value = gistRefInput,
                onValueChange = {
                    gistRefInput = it
                    errorText = null
                },
                placeholder = "可选，粘贴 Gist 链接或 ID",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            MochiListButton(
                text = if (loadingList) "正在读取…" else "读取账号 Gist 列表",
                onClick = {
                    if (loadingList) return@MochiListButton
                    if (tokenInput.isBlank()) {
                        errorText = "请先填写 GitHub Token"
                        return@MochiListButton
                    }
                    loadingList = true
                    listMessage = null
                    scope.launch {
                        store.loadGistList(tokenOverride = tokenInput)
                            .onSuccess { list ->
                                pickedGists = list
                                listMessage = if (list.isEmpty()) "这个账号下还没有 Gist" else null
                            }
                            .onFailure { err ->
                                listMessage = err.message ?: "读取失败"
                            }
                        loadingList = false
                    }
                },
            )
        }

        if (pickedGists.isNotEmpty()) {
            MochiListSection(header = "点选设为默认 Gist") {
                val parsedCurrent = GistRefs.parseGistRef(gistRefInput)
                pickedGists.forEach { item ->
                    val title = item.files.firstOrNull()?.name
                        ?: item.description.ifBlank { item.id.take(8) }
                    val sub = item.description.ifBlank {
                        GistRefs.formatShortTime(item.updatedAt).ifBlank { item.id }
                    }
                    MochiListRow(
                        title = title,
                        subtitle = sub,
                        trailing = if (parsedCurrent == item.id) {
                            { MochiLucideIcon("check", size = 18.dp, tint = cs.primary) }
                        } else {
                            null
                        },
                        onClick = {
                            gistRefInput = item.id
                            errorText = null
                        },
                    )
                }
            }
        }

        if (!listMessage.isNullOrBlank()) {
            Text(
                text = listMessage.orEmpty(),
                style = MochiTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        if (!errorText.isNullOrBlank()) {
            Text(
                text = errorText.orEmpty(),
                style = MochiTheme.textStyles.footnote,
                color = cs.error,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        if (state.config.hasToken || state.config.hasGistId) {
            MochiListSection {
                MochiListButton(
                    text = "清除配置",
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
        title = "清除 Gist 配置？",
        message = "将从本机安全存储中删除已保存的 GitHub Token 和默认 Gist ID。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                confirmClear = false
            },
            MochiDialogAction("清除", MochiDialogActionRole.Destructive) {
                confirmClear = false
                store.clearConfig()
                    .onSuccess {
                        tokenInput = ""
                        gistRefInput = ""
                        pickedGists = emptyList()
                        listMessage = null
                        errorText = null
                        toast.show("已清除 Gist 配置")
                    }
                    .onFailure { err ->
                        errorText = err.message ?: "清除失败"
                    }
            },
        ),
    )
}
