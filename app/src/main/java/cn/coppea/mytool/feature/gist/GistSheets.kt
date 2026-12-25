package cn.coppea.mytool.feature.gist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.core.ui.MochiPalette
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetState
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.MochiTextFieldDefaults
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.theme.MochiTheme

@Composable
fun PasteShareLinkSheet(
    state: MochiSheetState,
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    onInsert: (shareLinks: String, comment: String) -> Result<Int>,
) {
    var linkText by remember(state.isVisible) { mutableStateOf("") }
    var commentText by remember(state.isVisible) { mutableStateOf("") }
    var errorText by remember(state.isVisible) { mutableStateOf<String?>(null) }

    MochiSheet(state = state) {
        val cs = MochiTheme.colorScheme
        val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
        val sheetListColors = MochiListDefaults.colors(container = cardBg)

        MochiSheetHeader(
            title = "粘贴分享链接新增节点",
            actions = {
                MochiBarIconButton(
                    onClick = { state.hide() },
                    modifier = Modifier.semantics { contentDescription = "关闭" },
                ) {
                    MochiLucideIcon("x")
                }
            },
        )
        MochiSheetContent {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(bottom = 16.dp),
            ) {
                MochiTextField(
                    value = linkText,
                    onValueChange = {
                        linkText = it
                        errorText = null
                    },
                    placeholder = "粘贴 vless:// 或 ss:// 分享链接（支持多行/Base64）",
                    singleLine = false,
                    maxLines = 4,
                    error = errorText,
                    trailing = {
                        MochiIconButton(
                            onClick = {
                                val pasted = clipboardHelper.readText()?.trim().orEmpty()
                                if (pasted.isNotEmpty()) {
                                    linkText = pasted
                                    errorText = null
                                } else {
                                    toast.show("剪贴板为空")
                                }
                            },
                            style = MochiButtonStyle.Tonal,
                            size = MochiTextFieldDefaults.TrailingButtonSize,
                            modifier = Modifier.semantics { contentDescription = "粘贴" },
                        ) {
                            MochiLucideIcon("clipboard", size = 18.dp)
                        }
                    },
                )

                MochiListSection(header = "可选备注", colors = sheetListColors) {
                    MochiListTextFieldRow(
                        label = "# 注释",
                        value = commentText,
                        onValueChange = { commentText = it },
                        placeholder = "例如：日本备用",
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    MochiButton(
                        onClick = {
                            onInsert(linkText, commentText)
                                .onSuccess { count ->
                                    state.hide()
                                    toast.show("已转换并插入 $count 个节点")
                                }
                                .onFailure { err ->
                                    errorText = err.message ?: "未识别到可用分享链接"
                                }
                        },
                        enabled = linkText.isNotBlank(),
                    ) {
                        Text("转换并插入")
                    }
                }
            }
        }
    }
}

@Composable
fun EditProxySheet(
    state: MochiSheetState,
    proxy: MihomoProxyItem?,
    boundAnchors: List<MihomoAnchorItem>,
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    onSave: (name: String, server: String, port: Int?, comment: String, syncAnchors: Boolean) -> Unit,
    onReplaceFromLink: (shareLink: String) -> Result<String>,
    onDelete: () -> Unit,
) {
    var name by remember(proxy?.lineIndex, proxy?.name) { mutableStateOf(proxy?.name.orEmpty()) }
    var server by remember(proxy?.lineIndex, proxy?.server) { mutableStateOf(proxy?.server.orEmpty()) }
    var portText by remember(proxy?.lineIndex, proxy?.port) { mutableStateOf(proxy?.port?.toString().orEmpty()) }
    var comment by remember(proxy?.lineIndex, proxy?.comment) { mutableStateOf(proxy?.comment.orEmpty()) }
    var syncAnchors by remember(proxy?.lineIndex) { mutableStateOf(true) }
    var replaceError by remember(proxy?.lineIndex) { mutableStateOf<String?>(null) }

    MochiSheet(state = state) {
        val cs = MochiTheme.colorScheme
        val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
        val sheetListColors = MochiListDefaults.colors(container = cardBg)

        MochiSheetHeader(
            title = proxy?.let { "编辑节点 · ${it.type.uppercase()}" } ?: "编辑节点",
            actions = {
                MochiBarIconButton(
                    onClick = { state.hide() },
                    modifier = Modifier.semantics { contentDescription = "关闭" },
                ) {
                    MochiLucideIcon("x")
                }
            },
        )
        MochiSheetContent {
            if (proxy == null) return@MochiSheetContent
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(bottom = 16.dp),
            ) {
                MochiListSection(header = "节点参数", colors = sheetListColors) {
                    MochiListTextFieldRow(
                        label = "名称",
                        value = name,
                        onValueChange = { name = it },
                        placeholder = "node name",
                    )
                    MochiListTextFieldRow(
                        label = "备注",
                        value = comment,
                        onValueChange = { comment = it },
                        placeholder = "上方 # 注释（可选）",
                    )
                    MochiListTextFieldRow(
                        label = "地址",
                        value = server,
                        onValueChange = { server = it },
                        placeholder = "IP 或域名",
                    )
                    MochiListTextFieldRow(
                        label = "端口",
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit) },
                        placeholder = "443",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }

                if (boundAnchors.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 4.dp),
                    ) {
                        MochiCheckbox(
                            checked = syncAnchors,
                            onCheckedChange = { syncAnchors = it },
                        )
                        Text(
                            text = "改名时同步更新锚点：${boundAnchors.joinToString("、") { "*${it.alias}" }}",
                            style = MochiTheme.textStyles.footnote,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                if (!replaceError.isNullOrBlank()) {
                    Text(
                        text = replaceError.orEmpty(),
                        style = MochiTheme.textStyles.footnote,
                        color = cs.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MochiButton(
                        onClick = {
                            val pasted = clipboardHelper.readText()?.trim().orEmpty()
                            if (pasted.isEmpty()) {
                                toast.show("剪贴板为空")
                                return@MochiButton
                            }
                            onReplaceFromLink(pasted)
                                .onSuccess { keptName ->
                                    replaceError = null
                                    state.hide()
                                    toast.show("已原位替换参数，保留名：$keptName")
                                }
                                .onFailure { err ->
                                    replaceError = err.message ?: "剪贴板中没有可用链接"
                                }
                        },
                        style = MochiButtonStyle.Tonal,
                    ) {
                        Text("粘贴换链")
                    }
                    MochiButton(
                        onClick = {
                            onSave(
                                name,
                                server,
                                portText.toIntOrNull(),
                                comment,
                                syncAnchors,
                            )
                            state.hide()
                        },
                        enabled = name.isNotBlank() && server.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("应用")
                    }
                }

                MochiListSection(colors = sheetListColors) {
                    MochiListButton(
                        text = "删除此节点",
                        destructive = true,
                        centered = true,
                        onClick = {
                            onDelete()
                            state.hide()
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun AnchorTargetPickerSheet(
    state: MochiSheetState,
    anchor: MihomoAnchorItem?,
    proxies: List<MihomoProxyItem>,
    onPick: (String) -> Unit,
) {
    MochiSheet(state = state) {
        val cs = MochiTheme.colorScheme
        val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
        val sheetListColors = MochiListDefaults.colors(container = cardBg)

        MochiSheetHeader(
            title = anchor?.let { "绑定 *${it.alias}" } ?: "绑定锚点",
            actions = {
                MochiBarIconButton(
                    onClick = { state.hide() },
                    modifier = Modifier.semantics { contentDescription = "关闭" },
                ) {
                    MochiLucideIcon("x")
                }
            },
        )
        MochiSheetContent {
            if (anchor == null) return@MochiSheetContent
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(bottom = 16.dp),
            ) {
                Text(
                    text = "原配置：${anchor.key}: &${anchor.alias} \"${anchor.target}\"",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                MochiListSection(colors = sheetListColors) {
                    if (proxies.isEmpty()) {
                        MochiListRow(title = "暂无可选节点")
                    } else {
                        proxies.forEach { proxy ->
                            val selected = proxy.name == anchor.target
                            val tone = if (proxy.type == "vless") {
                                MochiPalette.Purple.resolve(cs.isDark)
                            } else {
                                MochiPalette.Blue.resolve(cs.isDark)
                            }
                            MochiListRow(
                                title = proxy.name,
                                subtitle = "${proxy.server}:${proxy.port ?: ""}",
                                status = {
                                    MochiListStatusChip(
                                        text = if (proxy.enabled) proxy.type.uppercase() else "已停用",
                                        containerColor = if (proxy.enabled) {
                                            tone.copy(alpha = if (cs.isDark) 0.20f else 0.12f)
                                        } else {
                                            MochiPalette.Slate.resolve(cs.isDark).copy(alpha = 0.18f)
                                        },
                                        contentColor = if (proxy.enabled) tone else MochiPalette.Slate.resolve(cs.isDark),
                                    )
                                },
                                trailing = if (selected) {
                                    { MochiLucideIcon("check", size = 18.dp, tint = cs.primary) }
                                } else {
                                    null
                                },
                                onClick = {
                                    onPick(proxy.name)
                                    state.hide()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddAnchorSheet(
    state: MochiSheetState,
    defaultIndex: Int,
    proxies: List<MihomoProxyItem>,
    onAdd: (key: String, alias: String, target: String) -> Unit,
) {
    var key by remember(state.isVisible, defaultIndex) { mutableStateOf("names$defaultIndex") }
    var alias by remember(state.isVisible, defaultIndex) { mutableStateOf("name$defaultIndex") }
    var target by remember(state.isVisible, proxies) {
        mutableStateOf(proxies.firstOrNull { it.enabled }?.name ?: proxies.firstOrNull()?.name.orEmpty())
    }

    MochiSheet(state = state) {
        val cs = MochiTheme.colorScheme
        val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
        val sheetListColors = MochiListDefaults.colors(container = cardBg)

        MochiSheetHeader(
            title = "新增名称锚点",
            actions = {
                MochiBarIconButton(
                    onClick = { state.hide() },
                    modifier = Modifier.semantics { contentDescription = "关闭" },
                ) {
                    MochiLucideIcon("x")
                }
            },
        )
        MochiSheetContent {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(bottom = 16.dp),
            ) {
                MochiListSection(header = "定义", colors = sheetListColors) {
                    MochiListTextFieldRow(
                        label = "键名",
                        value = key,
                        onValueChange = { key = it },
                        placeholder = "names5",
                    )
                    MochiListTextFieldRow(
                        label = "锚点",
                        value = alias,
                        onValueChange = { alias = it.removePrefix("&") },
                        placeholder = "name5",
                    )
                }

                if (proxies.isNotEmpty()) {
                    Text(
                        text = "目标节点",
                        style = MochiTheme.textStyles.footnote,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
                        proxies.forEach { proxy ->
                            MochiChip(
                                label = proxy.name,
                                selected = target == proxy.name,
                                onClick = { target = proxy.name },
                                showCheck = true,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    MochiButton(
                        onClick = {
                            onAdd(key, alias, target)
                            state.hide()
                        },
                        enabled = key.isNotBlank() && alias.isNotBlank() && target.isNotBlank(),
                    ) {
                        Text("添加")
                    }
                }
            }
        }
    }
}

@Composable
fun EditGroupMembersSheet(
    state: MochiSheetState,
    group: MihomoGroupItem?,
    anchors: List<MihomoAnchorItem>,
    proxies: List<MihomoProxyItem>,
    allGroups: List<MihomoGroupItem>,
    onUpdateMembers: (List<String>) -> Unit,
) {
    MochiSheet(state = state) {
        val cs = MochiTheme.colorScheme
        val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
        val sheetListColors = MochiListDefaults.colors(container = cardBg)

        MochiSheetHeader(
            title = group?.let { "策略组：${it.name}" } ?: "编辑策略组",
            actions = {
                MochiBarIconButton(
                    onClick = { state.hide() },
                    modifier = Modifier.semantics { contentDescription = "关闭" },
                ) {
                    MochiLucideIcon("x")
                }
            },
        )
        MochiSheetContent {
            if (group == null || group.members == null) return@MochiSheetContent
            val members = group.members
            val anchorByAlias = remember(anchors) { anchors.associateBy { it.alias } }
            val proxyByName = remember(proxies) { proxies.associateBy { it.name } }
            val candidates = remember(anchors, allGroups, group.name, members) {
                buildList {
                    anchors.forEach { add("*${it.alias}") }
                    allGroups.filter { it.enabled && it.name != group.name }.forEach { add(it.name) }
                    add("DIRECT")
                }.distinct().filterNot { it in members }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(bottom = 16.dp),
            ) {
                Text(
                    text = "顺序直接决定故障转移 / 默认选中优先级。",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                MochiListSection(colors = sheetListColors) {
                    if (members.isEmpty()) {
                        MochiListRow(title = "暂无成员", subtitle = "从下方点选添加")
                    } else {
                        members.forEachIndexed { idx, token ->
                            val (label, warn) = resolveMemberDisplay(token, anchorByAlias, proxyByName)
                            MochiListRow(
                                title = "${idx + 1}. $label",
                                status = if (warn) {
                                    {
                                        val amber = MochiPalette.Amber.resolve(cs.isDark)
                                        MochiListStatusChip(
                                            text = "异常",
                                            containerColor = amber.copy(alpha = if (cs.isDark) 0.20f else 0.12f),
                                            contentColor = amber,
                                        )
                                    }
                                } else {
                                    null
                                },
                                trailing = {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        MochiIconButton(
                                            onClick = {
                                                if (idx > 0) {
                                                    val copy = members.toMutableList()
                                                    val tmp = copy[idx]
                                                    copy[idx] = copy[idx - 1]
                                                    copy[idx - 1] = tmp
                                                    onUpdateMembers(copy)
                                                }
                                            },
                                            enabled = idx > 0,
                                            style = MochiButtonStyle.Tonal,
                                            size = 30.dp,
                                            modifier = Modifier.semantics { contentDescription = "上移" },
                                        ) {
                                            MochiLucideIcon("chevron-up", size = 16.dp)
                                        }
                                        MochiIconButton(
                                            onClick = {
                                                if (idx < members.lastIndex) {
                                                    val copy = members.toMutableList()
                                                    val tmp = copy[idx]
                                                    copy[idx] = copy[idx + 1]
                                                    copy[idx + 1] = tmp
                                                    onUpdateMembers(copy)
                                                }
                                            },
                                            enabled = idx < members.lastIndex,
                                            style = MochiButtonStyle.Tonal,
                                            size = 30.dp,
                                            modifier = Modifier.semantics { contentDescription = "下移" },
                                        ) {
                                            MochiLucideIcon("chevron-down", size = 16.dp)
                                        }
                                        MochiIconButton(
                                            onClick = {
                                                val copy = members.toMutableList()
                                                copy.removeAt(idx)
                                                onUpdateMembers(copy)
                                            },
                                            style = MochiButtonStyle.Tonal,
                                            size = 30.dp,
                                            modifier = Modifier.semantics { contentDescription = "移除" },
                                        ) {
                                            MochiLucideIcon("x", size = 15.dp, tint = MochiPalette.Red.resolve(cs.isDark))
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                if (candidates.isNotEmpty()) {
                    Text(
                        text = "点击快速添加",
                        style = MochiTheme.textStyles.footnote,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
                        candidates.forEach { candidate ->
                            val (label, _) = resolveMemberDisplay(candidate, anchorByAlias, proxyByName)
                            MochiChip(
                                label = "+ $label",
                                selected = false,
                                onClick = { onUpdateMembers(members + candidate) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GistSwitcherSheet(
    state: MochiSheetState,
    doc: GistDoc?,
    activeFileName: String,
    gists: List<GistListItem>,
    loadingList: Boolean,
    onSelectFile: (String) -> Unit,
    onReloadDoc: () -> Unit,
    onLoadGistList: () -> Unit,
    onPickGist: (String) -> Unit,
    onBackToList: () -> Unit,
) {
    MochiSheet(state = state) {
        val cs = MochiTheme.colorScheme
        val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
        val sheetListColors = MochiListDefaults.colors(container = cardBg)

        MochiSheetHeader(
            title = "切换文件与 Gist",
            actions = {
                MochiBarIconButton(
                    onClick = { state.hide() },
                    modifier = Modifier.semantics { contentDescription = "关闭" },
                ) {
                    MochiLucideIcon("x")
                }
            },
        )
        MochiSheetContent {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(bottom = 16.dp),
            ) {
                if (doc != null && doc.files.isNotEmpty()) {
                    MochiListSection(header = "当前 Gist 文件", colors = sheetListColors) {
                        doc.files.forEach { file ->
                            MochiListRow(
                                title = file.name,
                                subtitle = buildString {
                                    append(GistRefs.formatBytes(file.size))
                                    if (file.truncated) append(" · 超过 1 MB 只读")
                                },
                                trailing = if (file.name == activeFileName) {
                                    { MochiLucideIcon("check", size = 18.dp, tint = cs.primary) }
                                } else {
                                    null
                                },
                                onClick = {
                                    onSelectFile(file.name)
                                    state.hide()
                                },
                            )
                        }
                        MochiListButton(
                            text = "重新拉取远端最新内容",
                            onClick = {
                                state.hide()
                                onReloadDoc()
                            },
                        )
                    }
                }

                MochiListSection(header = "账号下的 Gist", colors = sheetListColors) {
                    if (loadingList) {
                        MochiListRow(title = "正在加载列表…", loading = true)
                    } else if (gists.isEmpty()) {
                        MochiListButton(
                            text = "加载账号下的 Gist 列表",
                            onClick = onLoadGistList,
                        )
                    } else {
                        gists.take(15).forEach { item ->
                            val title = item.files.firstOrNull()?.name
                                ?: item.description.ifBlank { item.id.take(8) }
                            val sub = buildString {
                                if (item.description.isNotBlank()) append(item.description)
                                val time = GistRefs.formatShortTime(item.updatedAt)
                                if (time.isNotBlank()) {
                                    if (isNotEmpty()) append(" · ")
                                    append(time)
                                }
                            }.ifBlank { item.id.take(12) }
                            MochiListRow(
                                title = title,
                                subtitle = sub,
                                trailing = if (doc?.id == item.id) {
                                    { MochiLucideIcon("check", size = 18.dp, tint = cs.primary) }
                                } else {
                                    null
                                },
                                onClick = {
                                    state.hide()
                                    onPickGist(item.id)
                                },
                            )
                        }
                        MochiListButton(
                            text = "查看完整列表",
                            centered = true,
                            onClick = {
                                state.hide()
                                onBackToList()
                            },
                        )
                    }
                }
            }
        }
    }
}

internal fun resolveMemberDisplay(
    token: String,
    anchorByAlias: Map<String, MihomoAnchorItem>,
    proxyByName: Map<String, MihomoProxyItem>,
): Pair<String, Boolean> {
    if (!token.startsWith('*')) return token to false
    val alias = token.removePrefix("*")
    val anchor = anchorByAlias[alias] ?: return "$token · 缺失" to true
    if (!anchor.enabled) return "$token · 已注释" to true
    val proxy = proxyByName[anchor.target] ?: return "$token · ${anchor.target}?" to true
    if (!proxy.enabled) return "$token · ${proxy.name}(停)" to true
    return "$token · ${proxy.name}" to false
}
