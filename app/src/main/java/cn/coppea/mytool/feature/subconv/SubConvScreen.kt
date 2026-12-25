package cn.coppea.mytool.feature.subconv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import cn.coppea.mytool.core.ui.ClipboardHelper
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiLogView
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton

private const val MAX_DISPLAYED_ERRORS = 30

@Composable
fun SubConvScreen(
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    backTitle: (String) -> String,
) {
    var input by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Sub2ClashEngine.ConversionResult?>(null) }

    fun runConvert(raw: String) {
        if (raw.isBlank()) {
            toast.show("请先粘贴订阅内容")
            return
        }
        val parsed = Sub2ClashEngine.parseSubscription(raw)
        result = parsed
        if (parsed.yamlText.isNotEmpty()) {
            clipboardHelper.copy("mihomo_proxies", parsed.yamlText)
            toast.show("已转换 ${parsed.stats.total} 个节点并复制")
        } else if (parsed.errors.isNotEmpty()) {
            toast.show("未生成节点", subtitle = parsed.errors.first().reason)
        } else {
            toast.show("未发现可转换节点")
        }
    }

    ui.feice.mochi.navigation.MochiCompactTitleScaffold(
        title = "订阅转换",
        subtitle = "纯离线 · ${Sub2ClashEngine.SUPPORTED.joinToString(" / ")}",
        navigationIcon = { MochiBackButton(history = backTitle) },
        actions = {
            if (input.isNotEmpty() || result != null) {
                MochiBarIconButton(
                    onClick = {
                        input = ""
                        result = null
                    },
                    modifier = Modifier.semantics { contentDescription = "清空" },
                    navId = "subconv.clear",
                    contentKey = "trash-2",
                ) {
                    MochiLucideIcon("trash-2")
                }
            }
        },
    ) {
        MochiListSection(
            header = "分享链接或 Base64 订阅",
            footer = "所有解析均在本机离线完成，节点不会离开设备。规则基线：${Sub2ClashEngine.RULES_VERSION}",
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MochiTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = "粘贴 vless://、ss:// 或整段 Base64…",
                    singleLine = false,
                    maxLines = 6,
                    clearButton = false,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MochiButton(
                        onClick = {
                            val pasted = clipboardHelper.readText().orEmpty()
                            if (pasted.isBlank()) {
                                toast.show("剪贴板为空")
                                return@MochiButton
                            }
                            input = pasted
                            runConvert(pasted)
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("粘贴并转换")
                    }
                    MochiButton(
                        onClick = { runConvert(input) },
                        enabled = input.isNotBlank(),
                        style = MochiButtonStyle.Tonal,
                    ) {
                        Text("转换")
                    }
                }
            }
        }

        val current = result
        if (current != null && current.yamlLines.isNotEmpty()) {
            MochiListSection(
                header = "mihomo 节点（已自动复制）",
                footer = "不含 proxies: 头，可直接粘贴进现有配置的 proxies 列表下。",
            ) {
                MochiListRow(
                    title = "共 ${current.stats.total} 个节点",
                    subtitle = formatStatsSubtitle(current.stats),
                    trailing = {
                        MochiButton(
                            onClick = {
                                clipboardHelper.copy("mihomo_proxies", current.yamlText)
                                toast.show("已复制 ${current.stats.total} 个节点")
                            },
                            style = MochiButtonStyle.Tonal,
                        ) {
                            Text("复制")
                        }
                    },
                )
            }

            MochiLogView(
                lines = current.yamlLines.toImmutableList(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp),
            )
        }

        if (current != null && current.errors.isNotEmpty()) {
            val overflow = (current.errors.size - MAX_DISPLAYED_ERRORS).coerceAtLeast(0)
            MochiListSection(
                header = "未通过的行（${current.errors.size}）",
                footer = if (overflow > 0) "其余 $overflow 条未展开。" else null,
            ) {
                current.errors.take(MAX_DISPLAYED_ERRORS).forEach { err ->
                    MochiListRow(
                        title = if (err.line > 0) "第 ${err.line} 行" else "输入受限",
                        subtitle = err.reason,
                    )
                }
            }
        }

        if (current != null && current.unknown.isNotEmpty()) {
            MochiListSection(
                header = "参数提示（${current.unknown.size}）",
                footer = "标记为上游不支持的参数（如 pqv）在 mihomo 中无对应字段；其余参数可能为新增特性。",
            ) {
                current.unknown.forEach { info ->
                    val upstreamPart = if (info.upstream.isNotEmpty()) {
                        "上游不支持：${info.upstream.joinToString("、")}"
                    } else {
                        ""
                    }
                    val otherParams = info.params.filterNot { it in info.upstream }
                    val otherPart = if (otherParams.isNotEmpty()) {
                        "未识别：${otherParams.joinToString("、")}"
                    } else {
                        ""
                    }
                    val detail = listOf(upstreamPart, otherPart).filter { it.isNotEmpty() }.joinToString(" · ")
                    MochiListRow(
                        title = info.name.ifBlank { "节点" },
                        subtitle = detail,
                    )
                }
            }
        }
    }
}

private fun formatStatsSubtitle(stats: Sub2ClashEngine.ConversionStats): String {
    val parts = mutableListOf<String>()
    stats.byType.forEach { (type, count) ->
        parts.add("${type.uppercase()} $count")
    }
    if (stats.duplicated > 0) parts.add("去重 ${stats.duplicated}")
    if (stats.skipped > 0) parts.add("跳过已有条目 ${stats.skipped}")
    return parts.joinToString(" · ")
}
