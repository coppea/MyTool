package cn.coppea.mytool.feature.subs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.mochiSheetBackdrop
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.theme.MochiTheme

private val IosDestructiveRed = Color(0xFFFF3B30)
private val StatusWarnAmber = Color(0xFFD97706)
private val StatusIncomeGreen = Color(0xFF16A34A)
private val AutoRenewBlue = Color(0xFF2563EB)
private val HeroCardColor = Color(0xFF161922)
private val HeroCardColorDark = Color(0xFF1C1C1E)

@Composable
fun SubsScreen(
    store: SubsStore,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onAdd: () -> Unit,
    onEdit: (SubsItem) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val detailSheet = rememberMochiSheetState()

    var periodTab by rememberSaveable { mutableIntStateOf(0) } // 0 = 每月, 1 = 每年
    var selectedKindWire by rememberSaveable { mutableStateOf("") } // "" = 全部
    var detailItem by remember { mutableStateOf<SubsItem?>(null) }
    var pendingDelete by remember { mutableStateOf<SubsItem?>(null) }

    LaunchedEffect(state.config.normalizedBase, state.config.apiToken) {
        if (state.config.isReady) {
            store.loadInitialIfNeeded()
        }
    }

    val summary = remember(state.items) { SubsCalculator.summarize(state.items) }
    val filteredItems = remember(state.items, selectedKindWire) {
        val sorted = SubsCalculator.sortForDisplay(state.items)
        if (selectedKindWire.isBlank()) {
            sorted
        } else {
            sorted.filter { it.kind == selectedKindWire }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .mochiSheetBackdrop(detailSheet),
    ) {
        MochiCompactTitleScaffold(
            title = "订阅管理",
            navigationIcon = { MochiBackButton(history = backTitle) },
            actions = {
                if (state.config.isReady) {
                    MochiBarIconButton(
                        onClick = onAdd,
                        modifier = Modifier.semantics { contentDescription = "新建订阅" },
                        navId = "subs.add",
                        contentKey = "plus",
                    ) {
                        MochiLucideIcon("plus")
                    }
                }
                MochiBarIconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.semantics { contentDescription = "设置" },
                    navId = "feature.settings",
                    contentKey = "settings",
                ) {
                    MochiLucideIcon("settings")
                }
            },
            onRefresh = if (state.config.isReady) {
                { store.refresh() }
            } else {
                null
            },
        ) {
            if (!state.config.isReady) {
                MochiEmptyState(
                    title = state.configError ?: "尚未配置订阅服务",
                    message = "在设置中填写后端地址与 API Token 后即可同步订阅账本。",
                    icon = { MochiLucideIcon("wallet", size = 34.dp, tint = MochiTheme.colorScheme.primary) },
                    action = {
                        MochiButton(onClick = onOpenSettings) {
                            Text("前往设置")
                        }
                    },
                    modifier = Modifier.padding(top = 48.dp),
                )
                return@MochiCompactTitleScaffold
            }

            // Dark hero summary card
            HeroSummaryCard(
                summary = summary,
                yearlyMode = periodTab == 1,
                onSelectMode = { periodTab = it },
            )

            // Category filter chips
            MochiChipGroup(
                contentPadding = PaddingValues(0.dp),
                bleed = 16.dp,
            ) {
                MochiChip(
                    label = "全部",
                    selected = selectedKindWire.isBlank(),
                    onClick = { selectedKindWire = "" },
                )
                SubsKind.entries.forEach { kind ->
                    MochiChip(
                        label = kind.label,
                        selected = selectedKindWire == kind.wire,
                        onClick = { selectedKindWire = kind.wire },
                    )
                }
            }

            val thisMonthLabel = remember(summary) {
                val parts = mutableListOf<String>()
                if (summary.thisMonthExpense > 0.0) parts.add("本月应付 ${SubsCalculator.fmtMoney(summary.thisMonthExpense)}")
                if (summary.thisMonthIncome > 0.0) parts.add("本月应收 ${SubsCalculator.fmtMoney(summary.thisMonthIncome)}")
                parts.joinToString(" · ")
            }

            MochiListSection(
                header = if (filteredItems.isNotEmpty()) {
                    "订阅列表（${filteredItems.size}）"
                } else {
                    "订阅列表"
                },
                footer = thisMonthLabel.ifBlank {
                    if (filteredItems.isNotEmpty()) "点击查看详情，左滑可删除。" else null
                },
            ) {
                when {
                    state.loading && state.items.isEmpty() -> {
                        MochiListRow(title = "正在同步订阅账本…", loading = true)
                    }

                    state.error != null && state.items.isEmpty() -> {
                        MochiListRow(
                            title = "加载失败",
                            subtitle = state.error,
                        )
                        MochiListButton(
                            text = "重试",
                            centered = true,
                            onClick = { scope.launch { store.refresh() } },
                        )
                    }

                    filteredItems.isEmpty() -> {
                        MochiListRow(
                            title = if (selectedKindWire.isBlank()) "暂无订阅" else "该分类下暂无订阅",
                            subtitle = "点击右上角 + 添加第一条记录",
                        )
                    }

                    else -> {
                        val cs = MochiTheme.colorScheme
                        filteredItems.forEach { item ->
                            val status = SubsCalculator.statusOf(item)
                            val isIncome = SubsDirection.fromWire(item.direction) == SubsDirection.INCOME
                            val hasAlertChip = status.tone != SubsStatusTone.NORMAL
                            val toneColor = when (status.tone) {
                                SubsStatusTone.ERROR -> IosDestructiveRed
                                SubsStatusTone.WARN -> StatusWarnAmber
                                SubsStatusTone.NORMAL -> cs.onSurfaceVariant
                            }
                            val deleteAction = MochiSwipeAction(
                                label = "删除",
                                color = IosDestructiveRed,
                                onClick = { pendingDelete = item },
                                icon = { tint -> MochiLucideIcon("trash-2", size = 18.dp, tint = tint) },
                            )
                            MochiSwipeRow(actions = listOf(deleteAction)) {
                                MochiListRow(
                                    title = item.name,
                                    subtitle = if (hasAlertChip) {
                                        SubsCalculator.periodLabel(item)
                                    } else {
                                        "${SubsCalculator.periodLabel(item)} · ${status.text}"
                                    },
                                    chevron = true,
                                    leadingStyle = MochiListLeadingStyle.Tile,
                                    leadingSize = 40.dp,
                                    leading = { SubsIconBadge(item = item, size = 40.dp, iconSize = 20.dp) },
                                    trailing = {
                                        Text(
                                            text = SubsCalculator.amountText(item),
                                            style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold),
                                            color = when {
                                                item.price == 0.0 -> cs.onSurfaceVariant
                                                isIncome -> StatusIncomeGreen
                                                else -> cs.onSurface
                                            },
                                        )
                                    },
                                    status = if (hasAlertChip) {
                                        {
                                            MochiListStatusChip(
                                                text = status.text,
                                                containerColor = toneColor.copy(alpha = if (cs.isDark) 0.24f else 0.13f),
                                                contentColor = toneColor,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        detailItem = item
                                        detailSheet.show()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Read-only detail sheet
        val selected = detailItem
        MochiSheet(state = detailSheet) {
            if (selected != null) {
                MochiSheetHeader(
                    title = selected.name,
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
                    SubsDetailBody(
                        item = selected,
                        onEdit = {
                            detailSheet.hide()
                            onEdit(selected)
                        },
                        onAddToCalendar = {
                            val ok = SubsCalendarHelper.addEvent(context, selected)
                            if (!ok) toast.show("未找到可用的日历应用")
                        },
                        onRenewWithNextPrice = {
                            scope.launch {
                                store.renewWithNextPrice(selected.id)
                                    .onSuccess { updated ->
                                        detailItem = updated
                                        toast.show("已按新价更新", subtitle = SubsCalculator.fmtMoney(updated.price))
                                    }
                                    .onFailure { err ->
                                        toast.show("更新失败", subtitle = err.message)
                                    }
                            }
                        },
                    )
                }
            }
        }
    }

    val target = pendingDelete
    MochiDialog(
        visible = target != null,
        onDismissRequest = { pendingDelete = null },
        title = "删除「${target?.name.orEmpty()}」？",
        message = "删除后将同步到云端账本，且不可恢复。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                pendingDelete = null
            },
            MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                val id = target?.id ?: return@MochiDialogAction
                val name = target.name
                pendingDelete = null
                scope.launch {
                    store.delete(id)
                        .onSuccess { toast.show("已删除 · $name") }
                        .onFailure { err -> toast.show("删除失败", subtitle = err.message) }
                }
            },
        ),
    )
}

@Composable
private fun HeroSummaryCard(
    summary: SubsSummary,
    yearlyMode: Boolean,
    onSelectMode: (Int) -> Unit,
) {
    val bgColor = if (MochiTheme.colorScheme.isDark) HeroCardColorDark else HeroCardColor
    val net = if (yearlyMode) summary.yearlyNet else summary.monthlyNet
    val exp = if (yearlyMode) summary.yearlyExpense else summary.monthlyExpense
    val inc = if (yearlyMode) summary.yearlyIncome else summary.monthlyIncome

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MochiTheme.shapes.largeIncreased)
            .background(bgColor)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (yearlyMode) "年均净支出" else "月均净支出",
                style = MochiTheme.textStyles.subhead,
                color = Color.White.copy(alpha = 0.72f),
            )
            MochiSegmentedControl(
                selectedIndex = if (yearlyMode) 1 else 0,
                onSelect = onSelectMode,
                items = persistentListOf("每月", "每年"),
                behavior = MochiSegmentedDefaults.behavior(height = 30.dp),
            )
        }

        Text(
            text = SubsCalculator.fmtMoney(net),
            style = MochiTheme.textStyles.displaySmall.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.5).sp,
            ),
            color = Color.White,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "支出 ${SubsCalculator.fmtMoney(exp)}",
                style = MochiTheme.textStyles.footnote,
                color = Color.White.copy(alpha = 0.72f),
            )
            Text(
                text = "收入 ${SubsCalculator.fmtMoney(inc)}",
                style = MochiTheme.textStyles.footnote,
                color = Color.White.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun SubsDetailBody(
    item: SubsItem,
    onEdit: () -> Unit,
    onAddToCalendar: () -> Unit,
    onRenewWithNextPrice: () -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val hex = remember(item.id, item.color) { SubsCalculator.resolveColorHex(item) }
    val accent = remember(hex) { parseHexColor(hex) }
    val kindLabel = SubsKind.fromWire(item.kind).label
    val isIncome = SubsDirection.fromWire(item.direction) == SubsDirection.INCOME
    val dirLabel = SubsDirection.fromWire(item.direction).label
    val status = SubsCalculator.statusOf(item)
    val hint = SubsCalculator.dateHint(item.nextAt)
    val amort = SubsCalculator.amortDays(item)
    val hasNextPrice = !item.once && item.rateUntil.isNotBlank() && item.nextPrice != null

    val cardBg = if (cs.isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
    val detailListColors = MochiListDefaults.colors(
        container = cardBg,
        content = cs.onSurfaceVariant,
        secondary = cs.onSurfaceVariant,
    )
    val statusColor = when (status.tone) {
        SubsStatusTone.ERROR -> IosDestructiveRed
        SubsStatusTone.WARN -> StatusWarnAmber
        SubsStatusTone.NORMAL -> cs.onSurfaceVariant
    }
    val statusBg = when (status.tone) {
        SubsStatusTone.ERROR -> IosDestructiveRed.copy(alpha = if (cs.isDark) 0.24f else 0.13f)
        SubsStatusTone.WARN -> StatusWarnAmber.copy(alpha = if (cs.isDark) 0.24f else 0.13f)
        SubsStatusTone.NORMAL -> cs.surfaceVariant.copy(alpha = if (cs.isDark) 0.55f else 0.7f)
    }
    val dateValueColor = when (status.tone) {
        SubsStatusTone.ERROR -> IosDestructiveRed
        SubsStatusTone.WARN -> StatusWarnAmber
        SubsStatusTone.NORMAL -> cs.onSurface
    }
    val dateIconColor = when (status.tone) {
        SubsStatusTone.ERROR -> IosDestructiveRed
        SubsStatusTone.WARN -> StatusWarnAmber
        SubsStatusTone.NORMAL -> accent
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.padding(bottom = 16.dp),
    ) {
        // Layer 1: Hero summary card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MochiTheme.shapes.large)
                .background(cardBg)
                .border(0.5.dp, cs.outlineVariant.copy(alpha = 0.45f), MochiTheme.shapes.large)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SubsIconBadge(item = item, size = 52.dp, iconSize = 26.dp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = SubsCalculator.amountText(item),
                            style = MochiTheme.textStyles.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = when {
                                item.price == 0.0 -> cs.onSurfaceVariant
                                isIncome -> StatusIncomeGreen
                                else -> cs.onSurface
                            },
                        )
                        Text(
                            text = if (item.once) "单次" else "/ ${SubsCalculator.periodLabel(item)}",
                            style = MochiTheme.textStyles.footnote,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SubsTagPill(
                            text = kindLabel,
                            tint = accent,
                            bg = accent.copy(alpha = if (cs.isDark) 0.22f else 0.12f),
                        )
                        SubsTagPill(
                            text = status.text,
                            tint = statusColor,
                            bg = statusBg,
                        )
                        if (!item.once && item.autoRenew) {
                            SubsTagPill(
                                text = "自动续费",
                                tint = AutoRenewBlue,
                                bg = AutoRenewBlue.copy(alpha = if (cs.isDark) 0.22f else 0.12f),
                            )
                        }
                    }
                }
            }
        }

        // Layer 2: Billing details
        MochiListSection(
            header = "计费信息",
            colors = detailListColors,
        ) {
            MochiListRow(
                title = "计费周期",
                leading = { MochiLucideIcon("repeat", size = 18.dp, tint = accent) },
                trailing = { DetailValueText(SubsCalculator.periodLabel(item)) },
            )
            MochiListRow(
                title = "收支类型",
                leading = {
                    MochiLucideIcon(
                        name = if (isIncome) "arrow-down-left" else "arrow-up-right",
                        size = 18.dp,
                        tint = if (isIncome) StatusIncomeGreen else accent,
                    )
                },
                trailing = {
                    DetailValueText(
                        text = dirLabel,
                        color = if (isIncome) StatusIncomeGreen else cs.onSurface,
                    )
                },
            )
            if (!item.once || amort != null) {
                MochiListRow(
                    title = if (item.once) "摊销月均" else "折合月均",
                    subtitle = if (item.once && amort != null) "${item.startAt} 至 ${item.nextAt}（共 $amort 天）" else null,
                    leading = { MochiLucideIcon("calculator", size = 18.dp, tint = accent) },
                    trailing = { DetailValueText("${SubsCalculator.fmtMoney(SubsCalculator.monthlyAmount(item))}/月") },
                )
            }
        }

        // Layer 3: Dates & renewal
        MochiListSection(
            header = "时间与续期",
            colors = detailListColors,
        ) {
            MochiListRow(
                title = if (item.once) "到期日期" else "下次日期",
                subtitle = hint.ifBlank { null },
                leading = { MochiLucideIcon("calendar", size = 18.dp, tint = dateIconColor) },
                trailing = { DetailValueText(item.nextAt, color = dateValueColor) },
            )
            if (!item.once) {
                MochiListRow(
                    title = "自动续费",
                    leading = {
                        MochiLucideIcon(
                            name = "refresh-cw",
                            size = 18.dp,
                            tint = if (item.autoRenew) StatusIncomeGreen else cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        DetailValueText(
                            text = if (item.autoRenew) "已开启" else "未开启",
                            color = if (item.autoRenew) StatusIncomeGreen else cs.onSurfaceVariant,
                        )
                    },
                )
            }
            if (hasNextPrice) {
                MochiListRow(
                    title = "调价预告",
                    subtitle = "${item.rateUntil} 起调整",
                    leading = { MochiLucideIcon("trending-up", size = 18.dp, tint = StatusWarnAmber) },
                    trailing = { DetailValueText(SubsCalculator.fmtMoney(item.nextPrice!!), color = StatusWarnAmber) },
                )
            }
        }

        // Layer 4: Note
        if (item.note.isNotBlank()) {
            MochiListSection(
                header = "备注",
                colors = detailListColors,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                ) {
                    Text(
                        text = item.note,
                        style = MochiTheme.textStyles.body,
                        color = cs.onSurface,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MochiButton(
                onClick = onEdit,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("编辑")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MochiButton(
                    onClick = onAddToCalendar,
                    style = MochiButtonStyle.Tonal,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("写入日历")
                }
                if (hasNextPrice) {
                    MochiButton(
                        onClick = onRenewWithNextPrice,
                        style = MochiButtonStyle.Tonal,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("按新价续期")
                    }
                }
            }
        }
    }
}

@Composable
private fun SubsTagPill(
    text: String,
    tint: Color,
    bg: Color,
) {
    Box(
        modifier = Modifier
            .clip(MochiCapsule)
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Medium),
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun DetailValueText(
    text: String,
    color: Color = MochiTheme.colorScheme.onSurface,
) {
    Text(
        text = text,
        style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.Medium),
        color = color,
        maxLines = 1,
    )
}

internal fun parseHexColor(hex: String): Color {
    val clean = hex.trim().removePrefix("#")
    val rgb = clean.toLongOrNull(16) ?: 0x2563EBL
    return Color((0xFF000000L or rgb).toInt())
}
