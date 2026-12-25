package cn.coppea.mytool.feature.update

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.MochiPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetState
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.theme.MochiTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateSheet(
    state: MochiSheetState,
    store: UpdateStore,
    toast: MochiToastState,
) {
    val ui by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var tokenInput by remember(state.isVisible) { mutableStateOf("") }
    var editingToken by remember(state.isVisible, ui.authError) {
        mutableStateOf(ui.authError)
    }
    var localError by remember(state.isVisible) { mutableStateOf<String?>(null) }

    LaunchedEffect(state.isVisible) {
        if (state.isVisible) {
            store.refreshDownloadStatus()
        }
    }

    LaunchedEffect(state.isVisible, ui.download.isActive, ui.download.downloadId) {
        while (state.isVisible && ui.download.isActive) {
            delay(1000L)
            store.refreshDownloadStatus()
        }
    }

    MochiSheet(state = state) {
        val cs = MochiTheme.colorScheme
        val ts = MochiTheme.textStyles
        val isDark = cs.isDark
        val cardBg = if (isDark) cs.surfaceContainerHigh else cs.surfaceContainerLowest
        val sheetListColors = MochiListDefaults.colors(container = cardBg)

        MochiSheetHeader(
            title = "应用更新",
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp),
            ) {
                // 1. Version overview section
                MochiListSection(header = "版本", colors = sheetListColors) {
                    MochiListRow(
                        title = "当前版本",
                        value = ui.localTag,
                        subtitle = ui.localBuild?.let { "构建 #$it" } ?: "本地开发构建",
                    )
                    when {
                        ui.checking -> {
                            MochiListRow(
                                title = "最新版本",
                                subtitle = "正在检查 api.github.com…",
                                loading = true,
                            )
                        }
                        ui.release != null -> {
                            val rel = ui.release!!
                            val (statusText, tone) = when (ui.verdict) {
                                UpdateVerdict.AVAILABLE -> "有新版本" to MochiPalette.Blue.resolve(isDark)
                                UpdateVerdict.LATEST -> "已是最新" to MochiPalette.Green.resolve(isDark)
                                UpdateVerdict.LOCAL_NEWER -> "本机更新" to MochiPalette.Slate.resolve(isDark)
                                UpdateVerdict.DEV -> "开发版" to MochiPalette.Amber.resolve(isDark)
                                UpdateVerdict.UNKNOWN -> "待确认" to MochiPalette.Slate.resolve(isDark)
                            }
                            val sub = listOfNotNull(
                                rel.size.takeIf { it > 0L }?.let(UpdateLogic::formatBytes),
                                rel.buildSha.takeIf { it.isNotBlank() }?.take(7),
                            ).joinToString(" · ").ifBlank { null }
                            MochiListRow(
                                title = "最新版本",
                                value = rel.tag,
                                subtitle = sub,
                                status = {
                                    MochiListStatusChip(
                                        text = statusText,
                                        containerColor = tone.copy(alpha = if (isDark) 0.20f else 0.12f),
                                        contentColor = tone,
                                    )
                                },
                            )
                        }
                        !ui.checkError.isNullOrBlank() -> {
                            MochiListRow(
                                title = "最新版本",
                                subtitle = ui.checkError,
                            )
                        }
                        else -> {
                            MochiListRow(
                                title = "最新版本",
                                value = "未检查",
                            )
                        }
                    }
                }

                // 2. Download progress indicator (when active or failed)
                val dl = ui.download
                if (dl.isActive) {
                    val progress = dl.progress
                    val progressText = buildString {
                        append(if (dl.phase == ApkDownloadPhase.PAUSED) "已暂停" else "下载中")
                        if (progress != null) {
                            append(" ${(progress * 100).toInt()}%")
                        }
                        if (dl.bytesTotal > 0L) {
                            append(" · ${UpdateLogic.formatBytes(dl.bytesDownloaded)} / ${UpdateLogic.formatBytes(dl.bytesTotal)}")
                        } else if (dl.bytesDownloaded > 0L) {
                            append(" · ${UpdateLogic.formatBytes(dl.bytesDownloaded)}")
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = progressText,
                            style = ts.footnote,
                            color = cs.onSurfaceVariant,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(cs.surfaceVariant),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fraction = progress ?: 0.2f)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(cs.primary),
                            )
                        }
                    }
                } else if (ui.isCurrentReleaseDownloaded) {
                    Text(
                        text = "${dl.tag} 安装包已保存到系统下载目录，点击系统通知或打开下载目录即可安装。",
                        style = ts.footnote,
                        color = MochiPalette.Green.resolve(isDark),
                    )
                } else if (dl.phase == ApkDownloadPhase.FAILED && dl.reason.isNotBlank()) {
                    Text(
                        text = dl.reason,
                        style = ts.footnote,
                        color = cs.error,
                    )
                }

                // 3. Cardless action buttons (natural width)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    when {
                        dl.isActive -> {
                            MochiButton(
                                onClick = {
                                    if (!store.openSystemDownloads()) {
                                        toast.show("无法打开系统下载目录")
                                    }
                                },
                                style = MochiButtonStyle.Tonal,
                            ) {
                                Text("打开下载目录")
                            }
                        }
                        ui.isCurrentReleaseDownloaded -> {
                            MochiButton(
                                onClick = {
                                    if (!store.openSystemDownloads()) {
                                        toast.show("无法打开系统下载目录")
                                    }
                                },
                                style = MochiButtonStyle.Filled,
                            ) {
                                Text("打开下载目录")
                            }
                            MochiButton(
                                onClick = {
                                    store.startDownload()
                                        .onSuccess { toast.show("已重新开始下载") }
                                        .onFailure { err -> toast.show("下载失败", subtitle = err.message) }
                                },
                                style = MochiButtonStyle.Tonal,
                            ) {
                                Text("重新下载")
                            }
                        }
                        ui.release != null && (ui.verdict == UpdateVerdict.AVAILABLE || ui.verdict == UpdateVerdict.DEV) -> {
                            MochiButton(
                                onClick = {
                                    store.startDownload()
                                        .onSuccess { toast.show("已交由系统下载", subtitle = "完成后点通知安装") }
                                        .onFailure { err -> toast.show("下载失败", subtitle = err.message) }
                                },
                                style = MochiButtonStyle.Filled,
                            ) {
                                Text("下载 ${ui.release!!.tag}")
                            }
                        }
                    }

                    MochiButton(
                        onClick = {
                            scope.launch {
                                store.checkForUpdates(silent = false)
                                    .onSuccess { outcome ->
                                        if (outcome.verdict == UpdateVerdict.LATEST) {
                                            toast.show("已是最新版 ${ui.localTag}")
                                        }
                                    }
                                    .onFailure { err ->
                                        toast.show("检查更新失败", subtitle = err.message)
                                    }
                            }
                        },
                        enabled = !ui.checking,
                        style = MochiButtonStyle.Tonal,
                    ) {
                        Text(
                            when {
                                ui.checking -> "检查中…"
                                ui.checkedOnce -> "重新检查"
                                else -> "检查更新"
                            },
                        )
                    }
                }

                // 4. Token & preferences
                MochiListSection(
                    header = "访问与偏好",
                    footer = "公开仓库免 Token 即可检查与下载；如遇 GitHub 匿名限流，可选填只读 Token 提升额度。下载交给系统 DownloadManager，不申请安装未知应用权限。",
                    colors = sheetListColors,
                ) {
                    MochiListRow(
                        title = "启动时自动检查并下载",
                        trailing = {
                            MochiSwitch(
                                checked = ui.autoCheck,
                                onCheckedChange = { store.setAutoCheck(it) },
                            )
                        },
                    )
                    if (editingToken) {
                        MochiListTextFieldRow(
                            label = "Token",
                            value = tokenInput,
                            onValueChange = {
                                tokenInput = it
                                localError = null
                            },
                            placeholder = "可选，仅用于提升 API 限流额度",
                            secure = true,
                        )
                        MochiListButton(
                            text = if (ui.checking) "正在验证…" else "保存并检查",
                            onClick = {
                                if (ui.checking) return@MochiListButton
                                store.saveToken(tokenInput)
                                    .onSuccess {
                                        tokenInput = ""
                                        editingToken = false
                                        localError = null
                                        scope.launch {
                                            store.checkAndAutoDownload(silent = false)
                                                .onSuccess { outcome ->
                                                    when {
                                                        outcome.downloadAction == AutoDownloadAction.STARTED ->
                                                            toast.show("发现新版本 ${outcome.release.tag}，已推送至系统下载")
                                                        outcome.downloadAction == AutoDownloadAction.ALREADY_DOWNLOADING ->
                                                            toast.show("${outcome.release.tag} 正在系统下载中")
                                                        outcome.downloadAction == AutoDownloadAction.ALREADY_DOWNLOADED ->
                                                            toast.show("${outcome.release.tag} 已下载，请在系统下载管理中安装")
                                                        outcome.downloadAction == AutoDownloadAction.FAILED ->
                                                            toast.show("自动下载失败", subtitle = outcome.downloadError)
                                                        outcome.verdict == UpdateVerdict.LATEST || outcome.verdict == UpdateVerdict.LOCAL_NEWER ->
                                                            toast.show("已是最新版 ${ui.localTag}")
                                                    }
                                                    state.hide()
                                                }
                                                .onFailure { err ->
                                                    toast.show("检查失败", subtitle = err.message)
                                                }
                                        }
                                    }
                                    .onFailure { err ->
                                        localError = err.message ?: "保存失败"
                                    }
                            },
                        )
                        MochiListButton(
                            text = "取消",
                            centered = true,
                            onClick = {
                                tokenInput = ""
                                localError = null
                                editingToken = false
                            },
                        )
                    } else {
                        MochiListRow(
                            title = "GitHub Token（可选）",
                            value = if (ui.hasToken) "已配置" else "未配置（匿名）",
                            onClick = {
                                tokenInput = ""
                                localError = null
                                editingToken = true
                            },
                        )
                        if (ui.hasToken) {
                            MochiListButton(
                                text = "清除 Token",
                                destructive = true,
                                centered = true,
                                onClick = {
                                    store.clearToken()
                                        .onSuccess {
                                            editingToken = false
                                            toast.show("已清除更新 Token")
                                        }
                                        .onFailure { err ->
                                            localError = err.message ?: "清除失败"
                                        }
                                },
                            )
                        }
                    }
                }

                if (!localError.isNullOrBlank() || !ui.configError.isNullOrBlank()) {
                    Text(
                        text = localError ?: ui.configError.orEmpty(),
                        style = ts.footnote,
                        color = cs.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }
}
