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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.core.ui.MochiPalette
import cn.coppea.mytool.core.ui.MochiPill
import kotlinx.collections.immutable.toImmutableList
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiLogView
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

private const val MAX_DISPLAYED_ERRORS = 30
private const val MAX_DISPLAYED_NODES = 50
private const val INPUT_PREVIEW_MAX_CHARS = 52
private const val MAX_SAVED_INPUT_CHARS = 16 * 1024

private val BoundedInputSaver: Saver<String, String> = Saver(
    save = { if (it.length <= MAX_SAVED_INPUT_CHARS) it else "" },
    restore = { it },
)

private data class ProxySummary(
    val name: String,
    val endpoint: String,
    val badge: String,
    val isVless: Boolean,
)

@Composable
fun SubConvScreen(
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    backTitle: (String) -> String,
) {
    var input by rememberSaveable(stateSaver = BoundedInputSaver) { mutableStateOf("") }
    var result by remember { mutableStateOf<Sub2ClashEngine.ConversionResult?>(null) }
    var lastConvertedInput by remember { mutableStateOf<String?>(null) }
    var inputExpanded by rememberSaveable { mutableStateOf(true) }
    var yamlExpanded by rememberSaveable { mutableStateOf(false) }
    var showAllNodes by rememberSaveable { mutableStateOf(false) }

    fun runConvert(raw: String) {
        if (raw.isBlank()) {
            toast.show("请先粘贴订阅内容")
            return
        }
        val parsed = Sub2ClashEngine.parseSubscription(raw)
        result = parsed
        lastConvertedInput = raw
        if (parsed.yamlLines.isNotEmpty()) {
            inputExpanded = false
            yamlExpanded = false
            showAllNodes = false
            val hasUnrecognized = hasUnrecognizedParams(parsed)
            if (!hasUnrecognized) {
                clipboardHelper.copy("mihomo_proxies", parsed.yamlText)
                if (parsed.errors.isEmpty() && parsed.unknown.isEmpty()) {
                    toast.show("已转换 ${parsed.stats.total} 个节点并复制")
                } else {
                    toast.show(
                        "已转换 ${parsed.stats.total} 个并复制",
                        subtitle = buildAlertSummary(parsed),
                    )
                }
            } else {
                toast.show(
                    "已转换 ${parsed.stats.total} 个（未自动复制）",
                    subtitle = "含未识别参数，请核对后手动复制",
                )
            }
        } else if (parsed.errors.isNotEmpty()) {
            inputExpanded = true
            toast.show("未生成节点", subtitle = parsed.errors.first().reason)
        } else {
            inputExpanded = true
            toast.show("未发现可转换节点")
        }
    }

    val cs = MochiTheme.colorScheme
    val red = MochiPalette.Red.resolve(cs.isDark)
    val amber = MochiPalette.Amber.resolve(cs.isDark)
    val slate = MochiPalette.Slate.resolve(cs.isDark)
    val blue = MochiPalette.Blue.resolve(cs.isDark)
    val teal = MochiPalette.Teal.resolve(cs.isDark)

    MochiCompactTitleScaffold(
        title = "订阅转换",
        subtitle = "纯离线 · ${Sub2ClashEngine.SUPPORTED.joinToString(" / ")}",
        navigationIcon = { MochiBackButton(history = backTitle) },
        actions = {
            if (input.isNotEmpty() || result != null) {
                MochiBarIconButton(
                    onClick = {
                        input = ""
                        result = null
                        lastConvertedInput = null
                        inputExpanded = true
                        yamlExpanded = false
                        showAllNodes = false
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
        val current = result

        // 1. Collapsible input section
        if (inputExpanded || current == null) {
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
                if (current != null) {
                    MochiListButton(
                        text = "收起输入区",
                        centered = true,
                        onClick = { inputExpanded = false },
                    )
                }
            }
        } else {
            MochiListSection(header = "输入源") {
                MochiListRow(
                    title = "已输入 ${countNonBlankLines(input)} 行",
                    subtitle = inputPreview(input),
                    trailing = {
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
                            style = MochiButtonStyle.Tonal,
                        ) {
                            Text("再粘贴")
                        }
                    },
                    onClick = { inputExpanded = true },
                )
            }
        }

        // 2. Diagnostics & parameter alerts ABOVE results so issues are never missed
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
                        status = {
                            MochiListStatusChip(
                                text = "失败",
                                containerColor = red.copy(alpha = if (cs.isDark) 0.22f else 0.12f),
                                contentColor = red,
                            )
                        },
                    )
                }
            }
        }

        if (current != null && current.unknown.isNotEmpty()) {
            val hasUnrecognized = hasUnrecognizedParams(current)
            MochiListSection(
                header = if (hasUnrecognized) {
                    "参数告警（${current.unknown.size}）"
                } else {
                    "参数提示（${current.unknown.size}）"
                },
                footer = if (hasUnrecognized) {
                    "含未识别参数时已暂停自动复制；请确认是否影响连通性后再手动复制。"
                } else {
                    "标记为上游不支持的参数（如 pqv、mode=multi）已在 mihomo 中忽略或自动兼容。"
                },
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
                    val itemHasUnrecognized = otherParams.isNotEmpty()
                    val chipTint = if (itemHasUnrecognized) amber else slate
                    MochiListRow(
                        title = info.name.ifBlank { "节点" },
                        subtitle = detail,
                        status = {
                            MochiListStatusChip(
                                text = if (itemHasUnrecognized) "未识别" else "已兼容",
                                containerColor = chipTint.copy(alpha = if (cs.isDark) 0.22f else 0.12f),
                                contentColor = chipTint,
                            )
                        },
                    )
                }
            }
        }

        // 3. Structured node summary list + collapsible raw YAML source
        if (current != null && current.yamlLines.isNotEmpty()) {
            val autoCopied = !hasUnrecognizedParams(current)
            val isInputDirty = lastConvertedInput != null && input != lastConvertedInput
            val visibleCount = if (showAllNodes) {
                current.proxies.size
            } else {
                minOf(current.proxies.size, MAX_DISPLAYED_NODES)
            }

            MochiListSection(
                header = when {
                    isInputDirty -> "转换结果（输入已修改，请重新转换）"
                    autoCopied -> "转换结果（已自动复制）"
                    else -> "转换结果（请核对后手动复制）"
                },
                footer = "点击单条复制该节点；不含 proxies: 头，可直接粘贴进现有配置的 proxies 列表下。",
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
                            style = if (autoCopied) MochiButtonStyle.Tonal else MochiButtonStyle.Filled,
                        ) {
                            Text("复制全部")
                        }
                    },
                )

                for (idx in 0 until visibleCount) {
                    val summary = summarizeProxy(current.proxies[idx])
                    val yamlLine = current.yamlLines[idx]
                    MochiListRow(
                        title = summary.name,
                        subtitle = summary.endpoint,
                        trailing = {
                            MochiPill(
                                text = summary.badge,
                                tint = if (summary.isVless) blue else teal,
                                maxWidth = 172.dp,
                            )
                        },
                        onClick = {
                            clipboardHelper.copy("mihomo_proxy", yamlLine)
                            toast.show("已复制节点", subtitle = summary.name)
                        },
                    )
                }

                if (!showAllNodes && current.proxies.size > MAX_DISPLAYED_NODES) {
                    MochiListButton(
                        text = "展开其余 ${current.proxies.size - MAX_DISPLAYED_NODES} 个节点",
                        centered = true,
                        onClick = { showAllNodes = true },
                    )
                }

                MochiListButton(
                    text = if (yamlExpanded) {
                        "收起 YAML 源码"
                    } else {
                        "查看 YAML 源码（${current.yamlLines.size} 行）"
                    },
                    centered = true,
                    onClick = { yamlExpanded = !yamlExpanded },
                )
            }

            if (yamlExpanded) {
                MochiLogView(
                    lines = current.yamlLines.toImmutableList(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                )
            }
        }
    }
}

private fun hasUnrecognizedParams(result: Sub2ClashEngine.ConversionResult): Boolean =
    result.unknown.any { info -> info.params.any { it !in info.upstream } }

private fun buildAlertSummary(result: Sub2ClashEngine.ConversionResult): String {
    val parts = mutableListOf<String>()
    if (result.errors.isNotEmpty()) parts.add("${result.errors.size} 条失败")
    if (result.unknown.isNotEmpty()) parts.add("${result.unknown.size} 处参数提示")
    return parts.joinToString(" · ")
}

private fun countNonBlankLines(raw: String): Int =
    raw.lineSequence().count { it.isNotBlank() }

private fun inputPreview(raw: String): String {
    val first = raw.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
    if (first.isEmpty()) return "点击展开编辑"
    return if (first.length > INPUT_PREVIEW_MAX_CHARS) {
        first.take(INPUT_PREVIEW_MAX_CHARS) + "…"
    } else {
        first
    }
}

private fun summarizeProxy(proxy: JsonObject): ProxySummary {
    val type = proxy.str("type").lowercase()
    val host = proxy.str("server")
    val port = proxy.str("port")
    val endpoint = if (host.contains(':')) "[$host]:$port" else "$host:$port"
    val badge = when (type) {
        "vless" -> {
            val security = when {
                proxy["reality-opts"] != null -> "REALITY"
                proxy["ech-opts"] != null -> "ECH"
                proxy.str("tls") == "true" -> "TLS"
                else -> "明文"
            }
            val flow = proxy.str("flow")
            val transport = if (flow.isNotEmpty()) "Vision" else proxy.str("network").uppercase()
            listOf("VLESS", security, transport).filter { it.isNotEmpty() }.joinToString(" · ")
        }

        "ss" -> {
            val detail = proxy.str("plugin").ifEmpty {
                if (proxy.str("udp-over-tcp") == "true") "UoT" else proxy.str("cipher")
            }
            listOf("SS", detail).filter { it.isNotEmpty() }.joinToString(" · ")
        }

        else -> type.uppercase().ifEmpty { "NODE" }
    }
    return ProxySummary(
        name = proxy.str("name").ifBlank { endpoint },
        endpoint = endpoint,
        badge = badge,
        isVless = type == "vless",
    )
}

private fun JsonObject.str(key: String): String =
    (this[key] as? JsonPrimitive)?.content.orEmpty()

private fun formatStatsSubtitle(stats: Sub2ClashEngine.ConversionStats): String {
    val parts = mutableListOf<String>()
    stats.byType.forEach { (type, count) ->
        parts.add("${type.uppercase()} $count")
    }
    if (stats.duplicated > 0) parts.add("去重 ${stats.duplicated}")
    if (stats.skipped > 0) parts.add("跳过已有条目 ${stats.skipped}")
    return parts.joinToString(" · ")
}
