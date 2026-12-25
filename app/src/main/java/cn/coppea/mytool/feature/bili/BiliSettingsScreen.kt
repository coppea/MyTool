package cn.coppea.mytool.feature.bili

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
import cn.coppea.mytool.core.ui.MochiPalette
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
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
import ui.feice.mochi.theme.MochiTheme

@Composable
fun BiliSettingsScreen(
    store: BiliStore,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onSaved: () -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var baseInput by remember(state.config.base) { mutableStateOf(state.config.base) }
    var tokenInput by remember(state.config.apiToken) { mutableStateOf(state.config.apiToken) }
    var sessdataInput by remember(state.config.sessdata) { mutableStateOf(state.config.sessdata) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    var verifying by remember { mutableStateOf(false) }
    var verifiedForSess by remember { mutableStateOf<String?>(null) }
    var verifiedOk by remember { mutableStateOf(false) }
    var verifiedMsg by remember { mutableStateOf<String?>(null) }

    val cs = MochiTheme.colorScheme

    FeatureSettingsScaffold(
        title = "B 站总结设置",
        navigationIcon = { MochiBackButton(history = backTitle) },
        actions = {
            MochiBarButton(
                text = "保存",
                onClick = {
                    store.saveConfig(baseInput, tokenInput, sessdataInput)
                        .onSuccess {
                            errorText = null
                            toast.show("已保存总结配置")
                            onSaved()
                        }
                        .onFailure { err ->
                            errorText = err.message ?: "保存失败"
                        }
                },
                navId = "bili.save",
            )
        },
    ) {
        MochiListSection(
            header = "总结服务",
            footer = "公网地址仅支持 https://，本机或内网可使用 http://。凭据仅加密保存在本机 Android Keystore 中。",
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

        MochiListSection(
            header = "B 站登录态（可选）",
            footer = "填了 SESSDATA 会优先读取字幕（约 1–3 秒），留空则走语音识别。验证直接使用当前输入值，无需先保存。",
        ) {
            MochiListTextFieldRow(
                label = "SESSDATA",
                value = sessdataInput,
                onValueChange = { sessdataInput = it },
                placeholder = "留空则只用语音识别",
                secure = true,
            )
            MochiListButton(
                text = if (verifying) "正在验证…" else "验证登录态",
                onClick = {
                    if (verifying) return@MochiListButton
                    val currentSess = sessdataInput.trim()
                    verifying = true
                    scope.launch {
                        store.checkLogin(baseInput, tokenInput, currentSess)
                            .onSuccess { res ->
                                verifiedForSess = currentSess
                                verifiedOk = res.ok
                                verifiedMsg = if (res.ok) {
                                    val who = res.name.ifBlank { "uid ${res.mid}" }
                                    val vip = if (res.vip) "（大会员）" else ""
                                    "已登录：$who$vip"
                                } else {
                                    res.reason.ifBlank { "SESSDATA 无效" }
                                }
                            }
                            .onFailure { err ->
                                verifiedForSess = currentSess
                                verifiedOk = false
                                verifiedMsg = err.message ?: "验证失败"
                            }
                        verifying = false
                    }
                },
            )
        }

        val showVerify = !verifiedMsg.isNullOrBlank() && verifiedForSess == sessdataInput.trim()
        if (showVerify) {
            Text(
                text = verifiedMsg.orEmpty(),
                style = MochiTheme.textStyles.footnote,
                color = if (verifiedOk) MochiPalette.Green.resolve(cs.isDark) else cs.error,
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

        val hasSaved = state.config.base.isNotBlank() ||
            state.config.apiToken.isNotBlank() ||
            state.config.sessdata.isNotBlank()
        if (hasSaved) {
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
        title = "清除 B 站总结配置？",
        message = "将从本机安全存储中删除已保存的服务地址、Token 和 SESSDATA。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                confirmClear = false
            },
            MochiDialogAction("清除", MochiDialogActionRole.Destructive) {
                confirmClear = false
                store.clearConfig()
                    .onSuccess {
                        baseInput = ""
                        tokenInput = ""
                        sessdataInput = ""
                        errorText = null
                        verifiedMsg = null
                        verifiedForSess = null
                        toast.show("已清除总结配置")
                    }
                    .onFailure { err ->
                        errorText = err.message ?: "清除失败"
                    }
            },
        ),
    )
}
