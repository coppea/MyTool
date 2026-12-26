package cn.coppea.mytool.feature.bili

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.core.ui.MochiPalette
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BiliDetailScreen(
    bv: String,
    p: Int,
    store: BiliStore,
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    backTitle: (String) -> String,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val targetKey = remember(bv, p) { BiliRefs.taskKey(bv, p) }
    val task = remember(state.tasks, targetKey) { state.tasks.firstOrNull { it.key == targetKey } }
    val result = if (state.detailKey == targetKey) state.detailResult else null
    val isLoading = state.detailKey == targetKey && state.detailLoading
    val detailStage = if (state.detailKey == targetKey) state.detailStage else null
    val detailError = if (state.detailKey == targetKey) state.detailError else null

    LaunchedEffect(bv, p) {
        store.openTask(bv, p, scope)
    }

    val openExternalUrl: (String) -> Unit = { url ->
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            clipboardHelper.copy("bili_url", url)
            toast.show("未能打开浏览器，已复制链接")
        } catch (_: Exception) {
            clipboardHelper.copy("bili_url", url)
            toast.show("未能打开链接，已复制")
        }
    }

    val openVideoAt: (Int?) -> Unit = { sec ->
        val url = BiliRefs.videoUrl(result?.bv ?: bv, result?.p ?: p, sec)
        openExternalUrl(url)
    }

    val rawTitle = result?.title?.takeIf { it.isNotBlank() }
        ?: task?.title?.takeIf { it.isNotBlank() }
        ?: if (p > 1) "$bv P$p" else bv

    val mdBlocks = remember(result?.summary, rawTitle) {
        val summary = result?.summary.orEmpty()
        if (summary.isEmpty()) emptyList() else BiliMarkdown.parse(summary, rawTitle)
    }

    val cs = MochiTheme.colorScheme
    val amber = MochiPalette.Amber.resolve(cs.isDark)
    val red = MochiPalette.Red.resolve(cs.isDark)

    MochiLazyCompactTitleScaffold(
        title = "总结",
        navigationIcon = { MochiBackButton(history = backTitle) },
        contentSpacing = 14.dp,
        actions = {
            if (result != null) {
                MochiBarGroup(navId = "bili.actions") {
                    MochiBarGroupItem(
                        onClick = {
                            clipboardHelper.copy("bili_summary", result.summary)
                            toast.show("已复制总结全文")
                        },
                        navId = "bili.copy",
                        contentKey = "copy",
                        modifier = Modifier.semantics { contentDescription = "复制总结全文" },
                    ) {
                        MochiLucideIcon("copy", size = 19.dp)
                    }
                    MochiBarGroupItem(
                        onClick = { openVideoAt(null) },
                        navId = "bili.open",
                        contentKey = "external-link",
                        modifier = Modifier.semantics { contentDescription = "在 B 站打开" },
                    ) {
                        MochiLucideIcon("external-link", size = 19.dp)
                    }
                }
            } else {
                MochiBarIconButton(
                    onClick = { openVideoAt(null) },
                    navId = "bili.open",
                    contentKey = "external-link",
                    modifier = Modifier.semantics { contentDescription = "在 B 站打开" },
                ) {
                    MochiLucideIcon("external-link")
                }
            }
        },
    ) {
        // Article header directly on page canvas (no card)
        item(key = "header") {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SelectionContainer {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = rawTitle,
                            style = MochiTheme.textStyles.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = cs.onSurface,
                        )
                        val meta = if (result != null) {
                            BiliRefs.metaLine(result).ifBlank { BiliRefs.labelOf(bv, p) }
                        } else {
                            BiliRefs.labelOf(bv, p)
                        }
                        Text(
                            text = meta,
                            style = MochiTheme.textStyles.footnote,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .background(cs.outlineVariant.copy(alpha = 0.45f))
                        .padding(top = 0.5.dp),
                )
            }
        }

        when {
            isLoading -> {
                item(key = "loading") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(vertical = 20.dp),
                    ) {
                        MochiActivityIndicator(size = 18.dp, color = cs.primary)
                        Text(
                            text = detailStage ?: "正在读取总结…",
                            style = MochiTheme.textStyles.subhead,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }

            !detailError.isNullOrBlank() -> {
                item(key = "error") {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = detailError,
                            style = MochiTheme.textStyles.subhead,
                            color = red,
                        )
                        MochiButton(
                            onClick = { store.retryDetail(bv, p, scope) },
                            style = MochiButtonStyle.Filled,
                        ) {
                            Text("重试")
                        }
                    }
                }
            }

            result != null -> {
                // Conditional notices (only shown when triggered)
                if (result.subtitleStatus == "expired") {
                    item(key = "notice-expired") {
                        InlineBanner(
                            text = "B 站登录态已过期，本次改用语音识别，请到设置页更新 SESSDATA。",
                            tint = red,
                        )
                    }
                }
                if (result.truncated) {
                    item(key = "notice-truncated") {
                        val toText = if (result.coveredSec > 0) "（约到 ${BiliRefs.formatDuration(result.coveredSec)}）" else ""
                        val msg = if (result.stale) {
                            "这份总结是旧版本生成的，只覆盖了前 ${result.coveredChars} 字$toText。"
                        } else {
                            "原稿 ${result.totalChars} 字，本次只总结了前 ${result.coveredChars} 字$toText。"
                        }
                        InlineBanner(text = msg, tint = amber)
                    }
                }
                if (result.outputTruncated) {
                    item(key = "notice-output-truncated") {
                        InlineBanner(
                            text = "这次总结写到输出上限就断了，后半段缺失。",
                            tint = amber,
                        )
                    }
                }
                if (result.warning.isNotBlank()) {
                    item(key = "notice-warning") {
                        InlineBanner(
                            text = "处理时有部分失败：${result.warning}（总结正文不受影响）",
                            tint = amber,
                        )
                    }
                }
                if (result.imaOk == false && result.imaMsg.isNotBlank()) {
                    item(key = "notice-ima") {
                        InlineBanner(
                            text = "归档失败：${result.imaMsg}",
                            tint = red,
                        )
                    }
                }

                // Cardless selectable Markdown content stream directly on canvas
                if (mdBlocks.isNotEmpty()) {
                    item(key = "md-body") {
                        val codeBg = cs.onSurface.copy(alpha = if (cs.isDark) 0.14f else 0.08f)
                        val quoteBg = cs.onSurface.copy(alpha = if (cs.isDark) 0.08f else 0.05f)
                        val quoteBar = cs.primary.copy(alpha = 0.72f)
                        SelectionContainer {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                mdBlocks.forEach { block ->
                                    when (block) {
                                        is BiliMdBlock.Heading -> {
                                            val headingStyle = if (block.level <= 2) {
                                                MochiTheme.textStyles.navTitle.copy(fontWeight = FontWeight.Bold)
                                            } else {
                                                MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold)
                                            }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 6.dp),
                                            ) {
                                                BasicText(
                                                    text = buildRichText(
                                                        block.spans,
                                                        cs.primary,
                                                        codeBg,
                                                        onTimestampClick = openVideoAt,
                                                    ),
                                                    style = headingStyle.copy(color = cs.onSurface),
                                                    modifier = Modifier.weight(1f),
                                                )
                                                val ts = block.trailingTimestamp
                                                if (ts != null) {
                                                    DisableSelection {
                                                        TimestampPill(
                                                            label = ts.label,
                                                            tint = cs.primary,
                                                            onClick = { openVideoAt(ts.seconds) },
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        is BiliMdBlock.BulletItem -> {
                                            Row(
                                                verticalAlignment = Alignment.Top,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 4.dp),
                                            ) {
                                                DisableSelection {
                                                    Text(
                                                        text = "•",
                                                        style = MochiTheme.textStyles.body,
                                                        color = cs.onSurfaceVariant,
                                                    )
                                                }
                                                BasicText(
                                                    text = buildRichText(
                                                        block.spans,
                                                        cs.primary,
                                                        codeBg,
                                                        onTimestampClick = openVideoAt,
                                                    ),
                                                    style = MochiTheme.textStyles.body.copy(color = cs.onSurface),
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }

                                        is BiliMdBlock.Blockquote -> {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(MochiRoundedRectangle(10.dp))
                                                    .background(quoteBg)
                                                    .drawBehind {
                                                        drawRect(
                                                            color = quoteBar,
                                                            topLeft = Offset.Zero,
                                                            size = Size(3.dp.toPx(), size.height),
                                                        )
                                                    }
                                                    .padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                                            ) {
                                                BasicText(
                                                    text = buildRichText(
                                                        block.spans,
                                                        cs.primary,
                                                        codeBg,
                                                        onTimestampClick = openVideoAt,
                                                    ),
                                                    style = MochiTheme.textStyles.subhead.copy(color = cs.onSurfaceVariant),
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                        }

                                        is BiliMdBlock.CodeBlock -> {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(MochiRoundedRectangle(10.dp))
                                                    .background(codeBg)
                                                    .horizontalScroll(rememberScrollState())
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                            ) {
                                                BasicText(
                                                    text = block.code,
                                                    style = MochiTheme.textStyles.footnote.copy(
                                                        fontFamily = FontFamily.Monospace,
                                                        color = cs.onSurface,
                                                    ),
                                                )
                                            }
                                        }

                                        BiliMdBlock.Divider -> {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp)
                                                    .height(0.5.dp)
                                                    .background(cs.outlineVariant.copy(alpha = 0.45f)),
                                            )
                                        }

                                        is BiliMdBlock.Paragraph -> {
                                            BasicText(
                                                text = buildRichText(
                                                    block.spans,
                                                    cs.primary,
                                                    codeBg,
                                                    onTimestampClick = openVideoAt,
                                                ),
                                                style = MochiTheme.textStyles.body.copy(color = cs.onSurface),
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                // Non-ready task states: running / pending NEVER expose a resubmit action
                item(key = "non-ready") {
                    val st = task?.state ?: BiliTaskState.MISSING
                    val stage = task?.stage.orEmpty().trim()
                    val (headline, description, isError) = when (st) {
                        BiliTaskState.RUNNING -> Triple(
                            if (stage.isNotEmpty()) "正在处理：$stage" else "正在处理",
                            "可以离开，服务端会在后台跑完。回来刷新状态即可查看。",
                            false,
                        )
                        BiliTaskState.PENDING -> Triple(
                            "已提交，等待服务器开始",
                            "刚提交的任务需要片刻才会出现阶段进度。",
                            false,
                        )
                        BiliTaskState.SUMMARY_READY -> Triple(
                            "总结已就绪",
                            "总结已在服务端完成，点击读取正文。",
                            false,
                        )
                        BiliTaskState.FAILED -> Triple(
                            "后台处理失败",
                            task?.error?.ifBlank { "服务端处理失败，可重试。" } ?: "服务端处理失败，可重试。",
                            true,
                        )
                        else -> Triple(
                            "服务器上没有这条记录",
                            "可能未成功建立连接，或切换了总结服务地址。",
                            false,
                        )
                    }

                    val doRefresh: () -> Unit = {
                        scope.launch {
                            store.refreshTaskStatus(bv, p)
                                .onSuccess { res ->
                                    val updatedTask = store.state.value.tasks.firstOrNull { it.key == targetKey }
                                    if (res.readyCount > 0 || updatedTask?.state == BiliTaskState.SUMMARY_READY) {
                                        toast.show("总结已就绪，正在读取…")
                                        store.retryDetail(bv, p, scope)
                                    } else {
                                        toast.show("已刷新状态")
                                    }
                                }
                                .onFailure { err ->
                                    toast.show("刷新失败", subtitle = err.message)
                                }
                        }
                    }

                    val doResubmit: () -> Unit = {
                        scope.launch {
                            val fb = store.resubmitTask(bv, p)
                            if (fb.message.isNotBlank()) {
                                toast.show(fb.message)
                            }
                        }
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    ) {
                        Text(
                            text = headline,
                            style = MochiTheme.textStyles.navTitle.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onSurface,
                        )
                        Text(
                            text = description,
                            style = MochiTheme.textStyles.subhead,
                            color = if (isError) red else cs.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            when (st) {
                                BiliTaskState.RUNNING, BiliTaskState.PENDING -> {
                                    MochiButton(
                                        onClick = doRefresh,
                                        enabled = !state.checking,
                                        style = MochiButtonStyle.Tonal,
                                    ) {
                                        Text(if (state.checking) "刷新中" else "刷新状态")
                                    }
                                }
                                BiliTaskState.SUMMARY_READY -> {
                                    MochiButton(
                                        onClick = { store.retryDetail(bv, p, scope) },
                                        style = MochiButtonStyle.Filled,
                                    ) {
                                        Text("读取总结")
                                    }
                                }
                                BiliTaskState.FAILED -> {
                                    MochiButton(
                                        onClick = doRefresh,
                                        enabled = !state.checking,
                                        style = MochiButtonStyle.Tonal,
                                    ) {
                                        Text("刷新状态")
                                    }
                                    MochiButton(
                                        onClick = doResubmit,
                                        enabled = !state.submitting,
                                        style = MochiButtonStyle.Filled,
                                    ) {
                                        Text(if (state.submitting) "提交中…" else "重试")
                                    }
                                }
                                else -> {
                                    MochiButton(
                                        onClick = doRefresh,
                                        enabled = !state.checking,
                                        style = MochiButtonStyle.Tonal,
                                    ) {
                                        Text("刷新状态")
                                    }
                                    MochiButton(
                                        onClick = doResubmit,
                                        enabled = !state.submitting,
                                        style = MochiButtonStyle.Filled,
                                    ) {
                                        Text(if (state.submitting) "提交中…" else "重新提交")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineBanner(
    text: String,
    tint: Color,
) {
    val isDark = MochiTheme.colorScheme.isDark
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MochiRoundedRectangle(14.dp))
            .background(tint.copy(alpha = if (isDark) 0.16f else 0.11f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.footnote,
            color = tint,
        )
    }
}

@Composable
private fun TimestampPill(
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    val isDark = MochiTheme.colorScheme.isDark
    Box(
        modifier = Modifier
            .clip(MochiCapsule)
            .background(tint.copy(alpha = if (isDark) 0.20f else 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MochiTheme.textStyles.footnote.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun buildRichText(
    spans: List<BiliInlineSpan>,
    linkColor: Color,
    codeBg: Color,
    onTimestampClick: (Int) -> Unit,
): AnnotatedString = buildAnnotatedString {
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            fontWeight = FontWeight.SemiBold,
        ),
    )
    for (span in spans) {
        when (span) {
            is BiliInlineSpan.Plain -> append(span.text)
            is BiliInlineSpan.Bold -> {
                val start = length
                append(span.text)
                addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, length)
            }
            is BiliInlineSpan.Code -> {
                val start = length
                append(span.text)
                addStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBg,
                    ),
                    start,
                    length,
                )
            }
            is BiliInlineSpan.Timestamp -> {
                val start = length
                append(span.label)
                addLink(
                    LinkAnnotation.Clickable(
                        tag = "ts_${span.seconds}",
                        styles = linkStyles,
                        linkInteractionListener = { onTimestampClick(span.seconds) },
                    ),
                    start,
                    length,
                )
            }
        }
    }
}
