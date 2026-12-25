package cn.coppea.mytool.feature.placeholder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.registry.FeatureDescriptor
import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.core.security.SecureStorageUnavailable
import cn.coppea.mytool.core.security.StoreCorrupt
import cn.coppea.mytool.core.ui.FeatureSettingsScaffold
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold

private const val PROBE_KEY = "phase0_probe"

@Composable
fun PlaceholderFeatureScreen(
    feature: FeatureDescriptor,
    secretStore: SecretStore,
    backTitle: (String) -> String,
    onOpenSettings: () -> Unit,
) {
    val scoped = remember(feature.id) { secretStore.scoped(feature.id.key) }
    val probeStatus = remember(feature.id) {
        try {
            val saved = scoped.get(PROBE_KEY)
            if (saved == null) "未写入" else "已加密保存（长度 ${saved.length}）"
        } catch (e: StoreCorrupt) {
            "读取异常（StoreCorrupt）"
        } catch (e: SecureStorageUnavailable) {
            "Keystore 不可用"
        }
    }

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
        MochiListSection(header = "迁移状态") {
            MochiListRow(
                title = feature.subtitle,
                subtitle = feature.plannedPhase,
                leading = { MochiLucideIcon(feature.iconName) },
            )
            MochiListRow(
                title = "隔离命名空间",
                value = feature.id.key,
            )
            MochiListRow(
                title = "Keystore 自检键",
                value = probeStatus,
            )
        }

        MochiButton(
            onClick = onOpenSettings,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("打开独立设置页")
        }
    }
}

@Composable
fun PlaceholderSettingsScreen(
    feature: FeatureDescriptor,
    secretStore: SecretStore,
    toast: MochiToastState,
    backTitle: (String) -> String,
) {
    val scoped = remember(feature.id) { secretStore.scoped(feature.id.key) }
    var probeInput by remember(feature.id) { mutableStateOf("") }
    var savedPreview by remember(feature.id) {
        mutableStateOf(
            try {
                scoped.get(PROBE_KEY)
            } catch (e: Exception) {
                null
            },
        )
    }
    var statusError by remember(feature.id) { mutableStateOf<String?>(null) }

    FeatureSettingsScaffold(
        title = "${feature.title}设置",
        usageFacts = feature.usageFacts,
        navigationIcon = { MochiBackButton(history = backTitle) },
    ) {
        MochiListSection(
            header = "Keystore 隔离自检（阶段 0）",
            footer = "此处写入的值仅存于「${feature.id.key}」命名空间，其他功能无法读取。若设备 Keystore 不可用将直接报错，绝不降级为明文。",
        ) {
            MochiListRow(
                title = "当前已存值",
                value = savedPreview?.let { "已加密（${it.length} 字符）" } ?: "空",
            )
            MochiTextField(
                value = probeInput,
                onValueChange = {
                    probeInput = it
                    statusError = null
                },
                placeholder = "输入测试文本后加密保存",
                error = statusError,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MochiButton(
                    onClick = {
                        if (probeInput.isBlank()) {
                            statusError = "请先输入测试内容"
                            return@MochiButton
                        }
                        try {
                            scoped.set(PROBE_KEY, probeInput)
                            savedPreview = scoped.get(PROBE_KEY)
                            probeInput = ""
                            statusError = null
                            toast.show("已加密写入 ${feature.id.key}")
                        } catch (e: SecureStorageUnavailable) {
                            statusError = e.message
                            toast.show("安全存储不可用")
                        } catch (e: StoreCorrupt) {
                            statusError = e.message
                            toast.show("密文校验失败")
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("加密写入 Keystore")
                }
                MochiButton(
                    onClick = {
                        try {
                            scoped.remove(PROBE_KEY)
                            savedPreview = null
                            statusError = null
                            toast.show("已清除测试键")
                        } catch (e: SecureStorageUnavailable) {
                            statusError = e.message
                            toast.show("安全存储不可用")
                        }
                    },
                    style = MochiButtonStyle.Tonal,
                ) {
                    Text("清除")
                }
            }
        }
    }
}
