package cn.coppea.mytool.feature.bili

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.core.ui.MochiPalette
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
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
import ui.feice.mochi.basic.MochiRemovableChip
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BiliScreen(
    store: BiliStore,
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onOpenDetail: (bv: String, p: Int) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var confirmClearTasks by remember { mutableStateOf(false) }

    LaunchedEffect(state.config.normalizedBase, state.config.apiToken) {
        if (state.config.isReady && state.tasks.isNotEmpty()) {
            store.refreshStatus()
        }
    }

    DisposableEffect(context) {
        val owner = context as? LifecycleOwner
        if (owner == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    store.onForeground(scope)
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
    }

    val performRefresh: suspend () -> Unit = {
        store.refreshStatus()
            .onSuccess { res ->
                val msg = when {
                    res.readyCount > 0 -> "有 ${res.readyCount} 条任务已就绪"
                    res.changed -> "已更新 ${res.updatedCount} 条任务状态"
                    else -> "状态已是最新"
                }
                toast.show(msg)
            }
            .onFailure { err ->
                toast.show("刷新状态失败", subtitle = err.message)
            }
    }

    MochiLazyCompactTitleScaffold(
        title = "B 站总结",
        navigationIcon = { MochiBackButton(history = backTitle) },
        actions = {
            if (state.config.isReady) {
                MochiBarGroup(navId = "bili.actions") {
                    MochiBarGroupItem(
                        onClick = { scope.launch { performRefresh() } },
                        enabled = !state.checking && state.tasks.isNotEmpty(),
                        navId = "bili.refresh",
                        contentKey = "refresh-cw",
                        modifier = Modifier.semantics { contentDescription = "刷新状态" },
                    ) {
                        MochiLucideIcon("refresh-cw", size = 20.dp)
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
                    navId = "feature.settings",
                    contentKey = "settings",
                    modifier = Modifier.semantics { contentDescription = "设置" },
                ) {
                    MochiLucideIcon("settings")
                }
            }
        },
        onRefresh = if (state.config.isReady && state.tasks.isNotEmpty()) {
            { performRefresh() }
        } else {
            null
        },
    ) {
        val cs = MochiTheme.colorScheme

        if (!state.config.isReady) {
            item(key = "unconfigured") {
                MochiEmptyState(
                    title = state.configError ?: "尚未配置 B 站总结服务",
                    message = "在设置中填写总结服务地址与 API Token 后即可开始使用。",
                    icon = { MochiLucideIcon("tv", size = 34.dp, tint = cs.primary) },
                    action = {
                        MochiButton(onClick = onOpenSettings) {
                            Text("前往设置")
                        }
                    },
                    modifier = Modifier.padding(top = 48.dp),
                )
            }
            return@MochiLazyCompactTitleScaffold
        }

        // Route B: cardless action stage directly on groupedBackground
        item(key = "composer") {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.draftItems.isNotEmpty()) {
                    MochiChipGroup(
                        wrap = true,
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        state.draftItems.forEach { item ->
                            MochiRemovableChip(
                                label = BiliRefs.chipLabel(item),
                                onRemove = { store.removeDraftItem(item) },
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    MochiButton(
                        onClick = {
                            val text = clipboardHelper.readText().orEmpty()
                            val feedback = store.addFromText(text, scope)
                            toast.show(feedback.message)
                        },
                        enabled = !state.submitting && state.draftItems.size < BiliRefs.BATCH_MAX,
                        style = MochiButtonStyle.Tonal,
                    ) {
                        Text("粘贴链接")
                    }

                    MochiButton(
                        onClick = {
                            scope.launch {
                                val feedback = store.submitDraft(scope)
                                if (feedback.openDetail != null) {
                                    toast.show(feedback.message)
                                    onOpenDetail(feedback.openDetail.first, feedback.openDetail.second)
                                } else if (feedback.ok) {
                                    toast.show(feedback.message)
                                }
                            }
                        },
                        enabled = !state.submitting && state.draftItems.isNotEmpty(),
                        style = MochiButtonStyle.Filled,
                    ) {
                        val label = when {
                            state.submitting -> "提交中"
                            state.draftItems.size > 1 -> "开始总结（${state.draftItems.size}）"
                            else -> "开始总结"
                        }
                        Text(label)
                    }

                    MochiChip(
                        label = "不用 AI 字幕",
                        selected = state.skipAiSubtitle,
                        onClick = { store.toggleSkipAiSubtitle() },
                        showCheck = true,
                        enabled = !state.submitting,
                    )
                }

                val infoText = state.submitProgress ?: state.draftNote
                if (!infoText.isNullOrBlank()) {
                    Text(
                        text = infoText,
                        style = MochiTheme.textStyles.footnote,
                        color = cs.onSurfaceVariant,
                    )
                }
                if (!state.submitError.isNullOrBlank()) {
                    Text(
                        text = state.submitError.orEmpty(),
                        style = MochiTheme.textStyles.footnote,
                        color = cs.error,
                    )
                }
            }
        }

        if (state.tasks.isEmpty()) {
            item(key = "empty-tasks") {
                MochiEmptyState(
                    title = "暂无任务",
                    message = "粘贴链接，或在 B 站点击分享到本工具。",
                    icon = { MochiLucideIcon("tv", size = 34.dp, tint = cs.primary) },
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        } else {
            mochiListSection(
                key = "tasks",
                header = "任务",
                footer = "下拉刷新状态，左滑可移除本机记录。",
            ) {
                rows(state.tasks, key = { it.key }) { task ->
                    val red = MochiPalette.Red.resolve(cs.isDark)
                    val tone = when (task.state) {
                        BiliTaskState.SUMMARY_READY -> when (task.imaOk) {
                            false -> red
                            else -> MochiPalette.Green.resolve(cs.isDark)
                        }
                        BiliTaskState.RUNNING -> MochiPalette.Blue.resolve(cs.isDark)
                        BiliTaskState.FAILED -> red
                        BiliTaskState.PENDING -> MochiPalette.Amber.resolve(cs.isDark)
                        else -> MochiPalette.Slate.resolve(cs.isDark)
                    }
                    val removeAction = MochiSwipeAction(
                        label = "移除",
                        color = red,
                        onClick = {
                            store.removeTask(task.key)
                            toast.show("已移除本机记录")
                        },
                        removesRow = true,
                        icon = { tint -> MochiLucideIcon("trash-2", size = 18.dp, tint = tint) },
                    )
                    MochiSwipeRow(actions = listOf(removeAction)) {
                        MochiListRow(
                            title = task.title.ifBlank { BiliRefs.labelOf(task.bv, task.p) },
                            subtitle = BiliRefs.formatRelativeTime(task.at).ifBlank { null },
                            value = when {
                                task.duration > 0 -> BiliRefs.formatDuration(task.duration)
                                task.p > 1 -> "P${task.p}"
                                else -> null
                            },
                            status = {
                                MochiListStatusChip(
                                    text = BiliRefs.stateLabel(task),
                                    containerColor = tone.copy(alpha = if (cs.isDark) 0.20f else 0.12f),
                                    contentColor = tone,
                                )
                            },
                            onClick = { onOpenDetail(task.bv, task.p) },
                        )
                    }
                }
            }

            if (state.tasks.size >= 2) {
                item(key = "clear-tasks") {
                    MochiListSection {
                        MochiListButton(
                            text = "清空本机任务列表",
                            destructive = true,
                            centered = true,
                            onClick = { confirmClearTasks = true },
                        )
                    }
                }
            }
        }
    }

    MochiDialog(
        visible = confirmClearTasks,
        onDismissRequest = { confirmClearTasks = false },
        title = "清空本机任务列表？",
        message = "只删除本机的任务记录与正文缓存，服务端的总结不受影响。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                confirmClearTasks = false
            },
            MochiDialogAction("清空", MochiDialogActionRole.Destructive) {
                confirmClearTasks = false
                store.clearTasks()
                toast.show("已清空本机任务列表")
            },
        ),
    )
}
