package cn.coppea.mytool.feature.mail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.core.ui.MochiIconTile
import cn.coppea.mytool.core.ui.MochiPalette
import cn.coppea.mytool.core.ui.MochiPill
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.MochiTextFieldDefaults
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.mochiSheetBackdrop
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListColors
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

private const val MAIL_PAGE_SIZE = 40

@Composable
fun MailScreen(
    store: MailStore,
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onOpenSettings: () -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val createSheet = rememberMochiSheetState()
    val detailSheet = rememberMochiSheetState()

    var toInput by rememberSaveable { mutableStateOf("") }
    var subjectInput by rememberSaveable { mutableStateOf("") }
    var noteInput by rememberSaveable { mutableStateOf("") }
    var sameOffice by rememberSaveable { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var createdResult by remember { mutableStateOf<MailCreateResponse?>(null) }

    var query by rememberSaveable { mutableStateOf("") }
    var filterName by rememberSaveable { mutableStateOf(MailFilter.ALL.name) }
    val activeFilter = remember(filterName) {
        runCatching { MailFilter.valueOf(filterName) }.getOrDefault(MailFilter.ALL)
    }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var shownCount by rememberSaveable { mutableIntStateOf(MAIL_PAGE_SIZE) }
    var selectedItem by remember { mutableStateOf<MailItem?>(null) }
    var pendingDelete by remember { mutableStateOf<MailItem?>(null) }

    LaunchedEffect(state.config.normalizedBase, state.config.apiToken) {
        if (state.config.isReady) {
            store.loadInitialIfNeeded()
        }
    }

    LaunchedEffect(state.items) {
        nowMs = System.currentTimeMillis()
        while (true) {
            val nextExpiry = state.items
                .asSequence()
                .filter { !it.opened && it.status == "cooldown" && it.activeAt > nowMs }
                .minOfOrNull { it.activeAt }
                ?: break
            delay((nextExpiry - nowMs).coerceAtLeast(200L) + 150L)
            nowMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(activeFilter, query) {
        shownCount = MAIL_PAGE_SIZE
    }

    val openedCount = remember(state.items, nowMs) {
        state.items.count { MailValidator.resolveState(it, nowMs) == MailDisplayState.OPENED }
    }
    val waitingCount = state.items.size - openedCount

    val filteredItems = remember(state.items, query, activeFilter, nowMs) {
        val q = query.trim().lowercase()
        state.items.filter { item ->
            if (!MailValidator.matchesFilter(item, activeFilter, nowMs)) return@filter false
            if (q.isEmpty()) return@filter true
            item.to.lowercase().contains(q) ||
                item.subject.lowercase().contains(q) ||
                item.note.lowercase().contains(q)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .mochiSheetBackdrop(createSheet)
                .mochiSheetBackdrop(detailSheet),
        ) {
            MochiCompactTitleScaffold(
                title = "邮件追踪",
                navigationIcon = { MochiBackButton(history = backTitle) },
                actions = {
                    if (state.config.isReady) {
                        MochiBarGroup(navId = "mail.actions") {
                            MochiBarGroupItem(
                                onClick = {
                                    formError = null
                                    createdResult = null
                                    createSheet.show()
                                },
                                navId = "mail.add",
                                contentKey = "plus",
                                modifier = Modifier.semantics { contentDescription = "新建追踪" },
                            ) {
                                MochiLucideIcon("plus", size = 20.dp)
                            }
                            MochiBarGroupItem(
                                onClick = onOpenSettings,
                                navId = "feature.settings",
                                contentKey = "settings",
                                modifier = Modifier.semantics { contentDescription = "设置" },
                            ) {
                                MochiLucideIcon("settings", size = 20.dp)
                            }
                        }
                    } else {
                        MochiBarIconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.semantics { contentDescription = "设置" },
                            navId = "feature.settings",
                            contentKey = "settings",
                        ) {
                            MochiLucideIcon("settings")
                        }
                    }
                },
                searchBar = if (state.config.isReady && state.items.isNotEmpty()) {
                    {
                        MochiSearchBar(
                            query = query,
                            onQueryChange = { query = it },
                            placeholder = "搜索收件人、主题或备注",
                        )
                    }
                } else {
                    null
                },
                onRefresh = if (state.config.isReady) {
                    { store.refresh() }
                } else {
                    null
                },
            ) {
                val cs = MochiTheme.colorScheme
                if (!state.config.isReady) {
                    MochiEmptyState(
                        title = state.configError ?: "尚未配置邮件追踪服务",
                        message = "在设置中填写后端地址与 API Token 后即可生成追踪像素并查看阅读状态。",
                        icon = { MochiLucideIcon("mail", size = 34.dp, tint = cs.primary) },
                        action = {
                            MochiButton(onClick = onOpenSettings) {
                                Text("前往设置")
                            }
                        },
                        modifier = Modifier.padding(top = 48.dp),
                    )
                    return@MochiCompactTitleScaffold
                }

                if (state.loaded && state.listError != null) {
                    Text(
                        text = "刷新失败（${state.listError}），以下为上次读取的结果。",
                        style = MochiTheme.textStyles.footnote,
                        color = MochiPalette.Amber.resolve(cs.isDark),
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }

                if (state.items.isNotEmpty()) {
                    MochiChipGroup(
                        contentPadding = PaddingValues(0.dp),
                        bleed = 16.dp,
                    ) {
                        MochiChip(
                            label = "全部 ${state.items.size}",
                            selected = activeFilter == MailFilter.ALL,
                            onClick = { filterName = MailFilter.ALL.name },
                        )
                        MochiChip(
                            label = "等待中 $waitingCount",
                            selected = activeFilter == MailFilter.WAITING,
                            onClick = { filterName = MailFilter.WAITING.name },
                        )
                        MochiChip(
                            label = "已打开 $openedCount",
                            selected = activeFilter == MailFilter.OPENED,
                            onClick = { filterName = MailFilter.OPENED.name },
                        )
                    }
                }

                MochiListSection(
                    header = if (state.items.isNotEmpty()) "追踪看板（${filteredItems.size}）" else "追踪看板",
                    footer = if (filteredItems.isNotEmpty()) "点击查看详情，左滑可删除。" else null,
                ) {
                    when {
                        state.loading && !state.loaded -> {
                            MochiListRow(title = "正在加载记录…", loading = true)
                        }

                        !state.loaded && state.listError != null -> {
                            MochiListRow(
                                title = "加载失败",
                                subtitle = state.listError,
                            )
                            MochiListButton(
                                text = "重试",
                                centered = true,
                                onClick = { scope.launch { store.refresh() } },
                            )
                        }

                        filteredItems.isEmpty() -> {
                            MochiListRow(
                                title = if (query.isNotBlank() || activeFilter != MailFilter.ALL) "没有匹配的记录" else "暂无追踪记录",
                                subtitle = when {
                                    query.isNotBlank() -> "换个关键词或切换筛选试试"
                                    activeFilter != MailFilter.ALL -> "该状态下暂无追踪记录"
                                    else -> "点击右上角 + 生成第一条追踪像素"
                                },
                            )
                        }

                        else -> {
                            val red = MochiPalette.Red.resolve(cs.isDark)
                            val visibleItems = filteredItems.take(shownCount)
                            visibleItems.forEach { item ->
                                val displayState = MailValidator.resolveState(item, nowMs)
                                val (iconName, toneColor) = mailStateVisuals(displayState, cs.isDark)
                                val timeText = MailValidator.listTimeFor(item, nowMs)
                                val deleteAction = MochiSwipeAction(
                                    label = "删除",
                                    color = red,
                                    onClick = { pendingDelete = item },
                                    icon = { tint -> MochiLucideIcon("trash-2", size = 18.dp, tint = tint) },
                                )
                                MochiSwipeRow(actions = listOf(deleteAction)) {
                                    MochiListRow(
                                        title = item.to.ifBlank { "—" },
                                        subtitle = MailValidator.subtitleFor(item, nowMs).ifBlank { null },
                                        leadingStyle = MochiListLeadingStyle.Tile,
                                        leadingSize = 36.dp,
                                        leading = {
                                            MochiIconTile(
                                                iconName = iconName,
                                                tint = toneColor,
                                                size = 36.dp,
                                                iconSize = 18.dp,
                                            )
                                        },
                                        trailing = {
                                            Column(
                                                horizontalAlignment = Alignment.End,
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                MochiPill(
                                                    text = MailValidator.pillLabel(item, nowMs),
                                                    tint = toneColor,
                                                )
                                                if (timeText.isNotBlank()) {
                                                    Text(
                                                        text = timeText,
                                                        style = MochiTheme.textStyles.footnote,
                                                        color = cs.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        },
                                        onClick = {
                                            selectedItem = item
                                            detailSheet.show()
                                        },
                                    )
                                }
                            }

                            if (filteredItems.size > shownCount) {
                                MochiListButton(
                                    text = "显示更多（还有 ${filteredItems.size - shownCount} 条）",
                                    centered = true,
                                    onClick = { shownCount += MAIL_PAGE_SIZE },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Create tracking pixel sheet
        MochiSheet(state = createSheet) {
            val cs = MochiTheme.colorScheme
            val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
            val sheetListColors = MochiListDefaults.colors(container = cardBg)
            val result = createdResult

            MochiSheetHeader(
                title = if (result != null) "已生成追踪像素" else "新建追踪",
                actions = {
                    MochiBarIconButton(
                        onClick = {
                            createSheet.hide()
                            createdResult = null
                        },
                        modifier = Modifier.semantics { contentDescription = "关闭" },
                    ) {
                        MochiLucideIcon("x")
                    }
                },
            )
            MochiSheetContent {
                if (result == null) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.padding(bottom = 16.dp),
                    ) {
                        MochiTextField(
                            value = toInput,
                            onValueChange = {
                                toInput = it
                                formError = null
                            },
                            placeholder = "收件人邮箱，如 zhangsan@example.com",
                            error = formError,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next,
                            ),
                            trailing = {
                                MochiIconButton(
                                    onClick = {
                                        val pasted = clipboardHelper.readText()?.trim().orEmpty()
                                        if (pasted.isNotEmpty()) {
                                            toInput = pasted
                                            formError = null
                                        } else {
                                            toast.show("剪贴板为空")
                                        }
                                    },
                                    style = MochiButtonStyle.Tonal,
                                    size = MochiTextFieldDefaults.TrailingButtonSize,
                                    modifier = Modifier.semantics { contentDescription = "粘贴邮箱" },
                                ) {
                                    MochiLucideIcon("clipboard", size = 18.dp)
                                }
                            },
                        )

                        MochiListSection(
                            header = "可选信息",
                            colors = sheetListColors,
                        ) {
                            MochiListTextFieldRow(
                                label = "主题",
                                value = subjectInput,
                                onValueChange = { subjectInput = it },
                                placeholder = "合作方案 / 重要通知",
                            )
                            MochiListTextFieldRow(
                                label = "备注",
                                value = noteInput,
                                onValueChange = { noteInput = it },
                                placeholder = "仅自己可见",
                            )
                            MochiListRow(
                                title = "同公司收件人",
                                subtitle = "跳过公司 IP 屏蔽，启用 60 秒冷静期",
                                trailing = {
                                    MochiSwitch(
                                        checked = sameOffice,
                                        onCheckedChange = { sameOffice = it },
                                    )
                                },
                            )
                        }

                        MochiButton(
                            onClick = {
                                if (state.creating) return@MochiButton
                                val err = MailValidator.recipientError(toInput)
                                if (err != null) {
                                    formError = err
                                    return@MochiButton
                                }
                                scope.launch {
                                    store.create(
                                        rawTo = toInput,
                                        rawSubject = subjectInput,
                                        rawNote = noteInput,
                                        sameOffice = sameOffice,
                                    ).onSuccess { res ->
                                        if (res.url.isNotBlank()) {
                                            clipboardHelper.copy("mail_pixel_url", res.url)
                                        }
                                        toInput = ""
                                        subjectInput = ""
                                        noteInput = ""
                                        sameOffice = false
                                        formError = null
                                        createdResult = res
                                        toast.show("已生成并复制像素链接")
                                    }.onFailure { e ->
                                        formError = e.message ?: "生成失败"
                                    }
                                }
                            },
                            enabled = !state.creating && toInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.creating) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MochiActivityIndicator(size = 18.dp, color = cs.onPrimary)
                                    Text("正在生成…")
                                }
                            } else {
                                Text("生成追踪链接")
                            }
                        }
                    }
                } else {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.padding(bottom = 16.dp),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MochiRoundedRectangle(20.dp))
                                .background(cardBg)
                                .padding(16.dp),
                        ) {
                            Text(
                                text = result.to,
                                style = MochiTheme.textStyles.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (result.sameOffice) {
                                    "同公司模式：${result.cooldownSec} 秒冷静期后自动生效。"
                                } else {
                                    "已生效：公司固定 IP 自动屏蔽，像素链接已复制到剪贴板。"
                                },
                                style = MochiTheme.textStyles.footnote,
                                color = cs.onSurfaceVariant,
                            )
                        }

                        MochiListSection(
                            header = "插入邮件",
                            footer = "QQ 邮箱选「网络照片」，163 选「网址 URL」，其他客户端用源代码粘贴 HTML。",
                            colors = sheetListColors,
                        ) {
                            PixelCopyRow(
                                title = "复制像素链接",
                                preview = result.url,
                                iconName = "copy",
                                onClick = {
                                    clipboardHelper.copy("mail_pixel_url", result.url)
                                    toast.show("已复制像素链接")
                                },
                            )
                            PixelCopyRow(
                                title = "复制 HTML 代码",
                                preview = result.html,
                                iconName = "code",
                                onClick = {
                                    clipboardHelper.copy("mail_pixel_html", result.html)
                                    toast.show("已复制 HTML 代码")
                                },
                            )
                        }

                        MochiButton(
                            onClick = {
                                createSheet.hide()
                                createdResult = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("完成")
                        }
                    }
                }
            }
        }

        // Record detail sheet
        MochiSheet(state = detailSheet) {
            val item = selectedItem?.let { sel -> state.items.find { it.id == sel.id } ?: sel }
            val cs = MochiTheme.colorScheme
            val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
            val sheetListColors = MochiListDefaults.colors(container = cardBg)

            MochiSheetHeader(
                title = "追踪详情",
                actions = {
                    MochiBarIconButton(
                        onClick = { detailSheet.hide() },
                        modifier = Modifier.semantics { contentDescription = "关闭" },
                    ) {
                        MochiLucideIcon("x")
                    }
                },
            )
            MochiSheetContent {
                if (item == null) return@MochiSheetContent
                val displayState = MailValidator.resolveState(item, nowMs)
                val (iconName, toneColor) = mailStateVisuals(displayState, cs.isDark)
                val artifact = state.createdArtifacts[item.id]
                val pixelUrl = artifact?.url?.takeIf { it.isNotBlank() } ?: item.url
                val pixelHtml = artifact?.html?.takeIf { it.isNotBlank() }
                    ?: item.html.ifBlank {
                        if (pixelUrl.isNotBlank()) {
                            "<img src=\"$pixelUrl\" alt=\"\" style=\"vertical-align:bottom;max-width:1px;\">"
                        } else {
                            ""
                        }
                    }

                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(bottom = 16.dp),
                ) {
                    // Hero layer
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MochiRoundedRectangle(22.dp))
                            .background(cardBg)
                            .padding(16.dp),
                    ) {
                        MochiIconTile(
                            iconName = iconName,
                            tint = toneColor,
                            size = 52.dp,
                        )
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = item.to.ifBlank { "—" },
                                style = MochiTheme.textStyles.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MochiPill(
                                    text = MailValidator.pillLabel(item, nowMs),
                                    tint = toneColor,
                                )
                                if (item.sameOffice) {
                                    MochiPill(
                                        text = "同公司",
                                        tint = MochiPalette.Blue.resolve(cs.isDark),
                                    )
                                }
                            }
                        }
                    }

                    if (displayState == MailDisplayState.OPENED) {
                        MailStatsSection(item = item, colors = sheetListColors)
                        MailCluesSection(item = item, colors = sheetListColors)
                        MailInfoSection(item = item, colors = sheetListColors)
                        MailPixelSection(
                            pixelUrl = pixelUrl,
                            pixelHtml = pixelHtml,
                            colors = sheetListColors,
                            clipboardHelper = clipboardHelper,
                            toast = toast,
                        )
                    } else {
                        MailPixelSection(
                            pixelUrl = pixelUrl,
                            pixelHtml = pixelHtml,
                            colors = sheetListColors,
                            clipboardHelper = clipboardHelper,
                            toast = toast,
                        )
                        MailStatsSection(item = item, colors = sheetListColors)
                        MailInfoSection(item = item, colors = sheetListColors)
                    }

                    MochiListSection(colors = sheetListColors) {
                        MochiListButton(
                            text = "删除记录",
                            destructive = true,
                            centered = true,
                            onClick = {
                                detailSheet.hide()
                                pendingDelete = item
                            },
                        )
                    }
                }
            }
        }
    }

    val target = pendingDelete
    MochiDialog(
        visible = target != null,
        onDismissRequest = { pendingDelete = null },
        title = "删除这条记录？",
        message = "追踪链接与全部数据将一并删除，已发出邮件里的像素随之失效且不可恢复。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                pendingDelete = null
            },
            MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                val id = target?.id ?: return@MochiDialogAction
                pendingDelete = null
                scope.launch {
                    store.delete(id)
                        .onSuccess {
                            if (selectedItem?.id == id) selectedItem = null
                            toast.show("已删除")
                        }
                        .onFailure { err ->
                            toast.show("删除失败", subtitle = err.message)
                        }
                }
            },
        ),
    )
}

private fun mailStateVisuals(
    displayState: MailDisplayState,
    isDark: Boolean,
): Pair<String, Color> = when (displayState) {
    MailDisplayState.OPENED -> "mail-open" to MochiPalette.Green.resolve(isDark)
    MailDisplayState.COOLDOWN -> "clock" to MochiPalette.Amber.resolve(isDark)
    MailDisplayState.WAITING -> "mail" to MochiPalette.Slate.resolve(isDark)
}

@Composable
private fun MailStatsSection(
    item: MailItem,
    colors: MochiListColors,
) {
    val cs = MochiTheme.colorScheme
    MochiListSection(header = "追踪状态", colors = colors) {
        DetailValueRow("打开次数", "${item.openCount} 次")
        if (item.firstOpenAt > 0L) {
            DetailValueRow(
                label = "首次打开",
                value = MailValidator.firstOpenDisplay(item),
                valueColor = MochiPalette.Green.resolve(cs.isDark),
            )
        }
        if (item.lastOpenAt > 0L && item.lastOpenAt != item.firstOpenAt) {
            DetailValueRow("最近打开", MailValidator.formatTime(item.lastOpenAt))
        }
        DetailValueRow("已过滤扫描", "${item.botCount} 次")
        if (item.selfCount > 0) {
            DetailValueRow("自身屏蔽", "${item.selfCount} 次")
        }
        if (item.cooldownCount > 0) {
            DetailValueRow("冷静期拦截", "${item.cooldownCount} 次")
        }
    }
}

@Composable
private fun MailCluesSection(
    item: MailItem,
    colors: MochiListColors,
) {
    val hasClues = item.opened && (
        item.firstGeo.isNotBlank() ||
            item.firstIsp.isNotBlank() ||
            item.firstIp.isNotBlank() ||
            item.firstSignalLabel.isNotBlank() ||
            item.firstUa.isNotBlank()
        )
    if (!hasClues) return
    MochiListSection(header = "首次打开线索", colors = colors) {
        if (item.firstGeo.isNotBlank()) DetailValueRow("地区", item.firstGeo)
        if (item.firstIsp.isNotBlank()) DetailValueRow("运营商", item.firstIsp)
        if (item.firstIp.isNotBlank()) DetailValueRow("IP", item.firstIp)
        if (item.firstSignalLabel.isNotBlank()) DetailValueRow("信号", item.firstSignalLabel)
        if (item.firstUa.isNotBlank()) DetailMultilineRow("客户端", item.firstUa)
    }
}

@Composable
private fun MailInfoSection(
    item: MailItem,
    colors: MochiListColors,
) {
    val hasAnyInfo = item.subject.isNotBlank() || item.note.isNotBlank() || item.createdAt > 0L
    if (!hasAnyInfo) return
    MochiListSection(header = "邮件信息", colors = colors) {
        if (item.subject.isNotBlank()) DetailMultilineRow("主题", item.subject)
        if (item.note.isNotBlank()) DetailMultilineRow("备注", item.note)
        if (item.createdAt > 0L) DetailValueRow("创建时间", MailValidator.formatTime(item.createdAt))
    }
}

@Composable
private fun MailPixelSection(
    pixelUrl: String,
    pixelHtml: String,
    colors: MochiListColors,
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
) {
    if (pixelUrl.isBlank()) return
    MochiListSection(header = "像素代码", colors = colors) {
        PixelCopyRow(
            title = "复制像素链接",
            preview = pixelUrl,
            iconName = "copy",
            onClick = {
                clipboardHelper.copy("mail_pixel_url", pixelUrl)
                toast.show("已复制像素链接")
            },
        )
        if (pixelHtml.isNotBlank()) {
            PixelCopyRow(
                title = "复制 HTML 代码",
                preview = pixelHtml,
                iconName = "code",
                onClick = {
                    clipboardHelper.copy("mail_pixel_html", pixelHtml)
                    toast.show("已复制 HTML 代码")
                },
            )
        }
    }
}

@Composable
private fun PixelCopyRow(
    title: String,
    preview: String,
    iconName: String,
    onClick: () -> Unit,
) {
    val cs = MochiTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MochiListDefaults.RowMinHeight)
            .clickable(onClick = onClick)
            .padding(horizontal = MochiListDefaults.RowPadding, vertical = 12.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(MochiListDefaults.SupportingTextGap),
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = title,
                style = MochiTheme.textStyles.body,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = preview.replace(' ', '\u00A0'),
                style = MochiTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        MochiLucideIcon(iconName, size = 18.dp, tint = cs.primary)
    }
}

@Composable
private fun DetailValueRow(
    label: String,
    value: String,
    valueColor: Color = MochiTheme.colorScheme.onSurface,
) {
    val cs = MochiTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = label,
            style = MochiTheme.textStyles.subhead,
            color = cs.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.Medium),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp),
        )
    }
}

@Composable
private fun DetailMultilineRow(label: String, value: String) {
    val cs = MochiTheme.colorScheme
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = label,
            style = MochiTheme.textStyles.subhead,
            color = cs.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.Medium),
            color = cs.onSurface,
        )
    }
}
