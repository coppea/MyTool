package cn.coppea.mytool.feature.bili

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.core.ui.MochiPalette
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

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
    var query by rememberSaveable { mutableStateOf("") }

    val filteredTasks = remember(state.tasks, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            state.tasks
        } else {
            state.tasks.filter { task ->
                task.title.lowercase().contains(q) ||
                    task.uploader.lowercase().contains(q) ||
                    task.bv.lowercase().contains(q) ||
                    BiliRefs.labelOf(task.bv, task.p).lowercase().contains(q)
            }
        }
    }

    LaunchedEffect(state.config.normalizedBase, state.config.apiToken) {
        if (state.config.isReady) {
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

    val cs = MochiTheme.colorScheme

    MochiLazyCompactTitleScaffold(
        title = "B 站总结",
        navigationIcon = { MochiBackButton(history = backTitle) },
        actions = {
            MochiBarIconButton(
                onClick = onOpenSettings,
                navId = "feature.settings",
                contentKey = "settings",
                modifier = Modifier.semantics { contentDescription = "设置" },
            ) {
                MochiLucideIcon("settings")
            }
        },
        searchBar = if (state.config.isReady && (state.tasks.size >= 6 || query.isNotEmpty())) {
            {
                MochiSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "搜索标题、UP 主或 BV 号",
                )
            }
        } else {
            null
        },
        onRefresh = if (state.config.isReady) {
            { performRefresh() }
        } else {
            null
        },
    ) {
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

        // Route B: cardless full-width primary action directly on groupedBackground
        item(key = "composer") {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                MochiButton(
                    onClick = {
                        val text = clipboardHelper.readText().orEmpty()
                        scope.launch {
                            val feedback = store.submitFromText(text)
                            if (feedback.openDetail != null) {
                                toast.show(feedback.message)
                                onOpenDetail(feedback.openDetail.first, feedback.openDetail.second)
                            } else if (feedback.message.isNotBlank()) {
                                toast.show(feedback.message)
                            }
                        }
                    },
                    enabled = !state.submitting,
                    style = MochiButtonStyle.Filled,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.submitting) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MochiActivityIndicator(size = 18.dp, color = cs.onPrimary)
                            Text(
                                text = state.submitProgress ?: "提交中…",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MochiLucideIcon("clipboard", size = 18.dp, tint = cs.onPrimary)
                            Text("粘贴并总结")
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val subtitleEnabled = state.canUseSubtitle
                    val red = MochiPalette.Red.resolve(cs.isDark)
                    MochiChip(
                        label = "不用 AI 字幕",
                        selected = subtitleEnabled && state.skipAiSubtitle,
                        showCheck = true,
                        enabled = subtitleEnabled && !state.submitting,
                        onClick = { store.setSkipAiSubtitle(!state.skipAiSubtitle) },
                    )
                    Text(
                        text = when {
                            state.sessdataExpired -> "后端登录态已过期 · 将改用语音识别"
                            state.sessdataConfigured == false -> "后端未配置登录态 · 默认走语音识别"
                            state.skipAiSubtitle -> "跳过字幕走语音识别 · 提交后自动关闭"
                            else -> "默认优先读 B 站字幕"
                        },
                        style = MochiTheme.textStyles.footnote,
                        color = if (state.sessdataExpired) red else cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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

        if (state.sessdataExpired) {
            item(key = "notice-sessdata-expired") {
                val red = MochiPalette.Red.resolve(cs.isDark)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MochiRoundedRectangle(14.dp))
                        .background(red.copy(alpha = if (cs.isDark) 0.16f else 0.11f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "后端 B 站 SESSDATA 已过期，新任务将改用语音识别，请更新环境变量。",
                            style = MochiTheme.textStyles.footnote,
                            color = red,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.checkingLogin) {
                            MochiActivityIndicator(size = 16.dp, color = red)
                        } else {
                            Text(
                                text = "重新检测",
                                style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                                color = red,
                                modifier = Modifier.clickable {
                                    scope.launch {
                                        store.checkBackendLogin()
                                            .onSuccess { res ->
                                                val msg = when {
                                                    res.ok -> if (res.name.isNotBlank()) {
                                                        "SESSDATA 有效（${res.name}）"
                                                    } else {
                                                        "SESSDATA 有效"
                                                    }
                                                    !res.configured -> "后端未配置 BILI_SESSDATA"
                                                    res.expired -> "SESSDATA 仍已过期"
                                                    else -> "未能确认登录态：${res.reason.ifBlank { "请稍后重试" }}"
                                                }
                                                toast.show(msg)
                                            }
                                            .onFailure { err ->
                                                toast.show("检测失败", subtitle = err.message)
                                            }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        if (state.tasks.isEmpty()) {
            item(key = "empty-tasks") {
                MochiEmptyState(
                    title = "暂无任务",
                    message = "点击「粘贴并总结」，或在 B 站分享到本工具。",
                    icon = { MochiLucideIcon("tv", size = 34.dp, tint = cs.primary) },
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        } else {
            mochiListSection(
                key = "tasks",
                header = "任务（${filteredTasks.size}）",
                footer = if (filteredTasks.isNotEmpty()) "下拉刷新状态，左滑可移除本机记录。" else null,
            ) {
                if (filteredTasks.isEmpty()) {
                    row(key = "no-match") {
                        MochiListRow(
                            title = "没有匹配的任务",
                            subtitle = "换个关键词试试",
                        )
                    }
                } else {
                    rows(filteredTasks, key = { it.key }) { task ->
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
                                subtitle = BiliRefs.taskSubtitle(task).ifBlank { null },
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
            }
        }
    }
}
