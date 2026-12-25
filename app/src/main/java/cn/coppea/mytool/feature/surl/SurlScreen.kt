package cn.coppea.mytool.feature.surl

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.coppea.mytool.core.ui.ClipboardHelper
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.MochiTextFieldDefaults
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.theme.MochiTheme

private val IosDestructiveRed = Color(0xFFFF3B30)

@Composable
fun SurlScreen(
    store: SurlStore,
    clipboardHelper: ClipboardHelper,
    toast: MochiToastState,
    backTitle: (String) -> String,
    onOpenSettings: () -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()

    var urlInput by rememberSaveable { mutableStateOf("") }
    var slugInput by rememberSaveable { mutableStateOf("") }
    var noteInput by rememberSaveable { mutableStateOf("") }
    var showOptions by rememberSaveable { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<SurlLink?>(null) }

    LaunchedEffect(state.config.normalizedBase, state.config.apiToken) {
        if (state.config.isReady) {
            store.loadInitialIfNeeded()
        }
    }

    val filteredItems = remember(state.items, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            state.items
        } else {
            state.items.filter {
                it.slug.lowercase().contains(q) ||
                    it.url.lowercase().contains(q) ||
                    it.note.lowercase().contains(q)
            }
        }
    }

    MochiCompactTitleScaffold(
        title = "短链",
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
        searchBar = if (state.config.isReady && state.items.isNotEmpty()) {
            {
                MochiSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "搜索短码、链接或备注",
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
        if (!state.config.isReady) {
            MochiEmptyState(
                title = state.configError ?: "尚未配置短链服务",
                message = "在设置中填写服务地址与 API Token 后即可生成和管理短链。",
                icon = { MochiLucideIcon("link", size = 34.dp, tint = MochiTheme.colorScheme.primary) },
                action = {
                    MochiButton(onClick = onOpenSettings) {
                        Text("前往设置")
                    }
                },
                modifier = Modifier.padding(top = 48.dp),
            )
            return@MochiCompactTitleScaffold
        }

        // Quick Shorten Card
        MochiListSection {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MochiTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        formError = null
                    },
                    placeholder = "输入或粘贴 https:// 长链接",
                    error = formError,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    trailing = {
                        MochiIconButton(
                            onClick = {
                                val pasted = clipboardHelper.readText()?.trim().orEmpty()
                                if (pasted.isNotEmpty()) {
                                    urlInput = pasted
                                    formError = null
                                } else {
                                    toast.show("剪贴板为空")
                                }
                            },
                            style = MochiButtonStyle.Tonal,
                            size = MochiTextFieldDefaults.TrailingButtonSize,
                            modifier = Modifier.semantics { contentDescription = "粘贴链接" },
                        ) {
                            MochiLucideIcon("clipboard", size = 18.dp)
                        }
                    },
                )

                MochiButton(
                    onClick = {
                        if (state.creating) return@MochiButton
                        scope.launch {
                            val result = store.create(urlInput, slugInput, noteInput)
                            result.onSuccess { link ->
                                val fullShort = state.config.shortUrlOf(link.slug)
                                if (fullShort.isNotBlank()) {
                                    clipboardHelper.copy("short_url", fullShort)
                                }
                                urlInput = ""
                                slugInput = ""
                                noteInput = ""
                                formError = null
                                toast.show("已生成并复制", subtitle = fullShort.ifBlank { link.slug })
                            }.onFailure { err ->
                                formError = err.message ?: "生成失败"
                            }
                        }
                    },
                    enabled = !state.creating && urlInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.creating) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MochiActivityIndicator(size = 18.dp, color = MochiTheme.colorScheme.onPrimary)
                            Text("正在生成…")
                        }
                    } else {
                        Text("生成并复制")
                    }
                }
            }

            MochiListRow(
                title = "自定义短码与备注",
                value = if (slugInput.isNotBlank() || noteInput.isNotBlank()) "已填写" else "可选",
                onClick = { showOptions = !showOptions },
                trailing = {
                    MochiLucideIcon(
                        name = if (showOptions) "chevron-up" else "chevron-down",
                        size = 18.dp,
                        tint = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )

            if (showOptions) {
                MochiListTextFieldRow(
                    label = "短码",
                    value = slugInput,
                    onValueChange = {
                        slugInput = it
                        formError = null
                    },
                    placeholder = "留空自动生成",
                )
                MochiListTextFieldRow(
                    label = "备注",
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    placeholder = "方便日后检索",
                )
            }
        }

        // History Section
        MochiListSection(
            header = if (state.items.isNotEmpty()) "历史记录（${filteredItems.size}）" else "历史记录",
            footer = if (filteredItems.isNotEmpty()) "点击条目复制短链，左滑可删除。" else null,
        ) {
            when {
                state.loading && state.items.isEmpty() -> {
                    MochiListRow(title = "正在加载短链…", loading = true)
                }

                state.listError != null && state.items.isEmpty() -> {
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
                        title = if (query.isNotBlank()) "没有匹配的短链" else "暂无短链记录",
                        subtitle = if (query.isNotBlank()) "换个关键词试试" else "生成后的短链会显示在这里",
                    )
                }

                else -> {
                    filteredItems.forEach { link ->
                        val shortUrl = state.config.shortUrlOf(link.slug)
                        val accent = Color(SurlVisuals.PALETTE_ARGB[SurlVisuals.colorIndexFor(link)])
                        val iconName = SurlVisuals.iconForUrl(link.url)
                        val dateText = formatShortDate(link.createdAt)
                        val subtitleText = if (dateText.isNotEmpty()) "$dateText · ${link.url}" else link.url
                        val deleteAction = MochiSwipeAction(
                            label = "删除",
                            color = IosDestructiveRed,
                            onClick = { pendingDelete = link },
                            icon = { tint -> MochiLucideIcon("trash-2", size = 18.dp, tint = tint) },
                        )
                        MochiSwipeRow(actions = listOf(deleteAction)) {
                            MochiListRow(
                                title = SurlVisuals.displayTitle(link),
                                subtitle = subtitleText,
                                leadingStyle = MochiListLeadingStyle.Tile,
                                leadingSize = 36.dp,
                                leading = { SurlIconTile(iconName = iconName, accent = accent) },
                                trailing = { SurlSlugCapsule(slug = link.slug, accent = accent) },
                                onClick = {
                                    if (shortUrl.isNotBlank()) {
                                        clipboardHelper.copy("short_url", shortUrl)
                                        toast.show("已复制", subtitle = shortUrl)
                                    }
                                },
                            )
                        }
                    }

                    if (state.nextCursor != null && query.isBlank()) {
                        MochiListButton(
                            text = if (state.loadingMore) "正在加载更多…" else "加载更多",
                            centered = true,
                            onClick = { scope.launch { store.loadMore() } },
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
        title = "删除短链 ${target?.slug.orEmpty()}？",
        message = "删除后该短码将无法跳转，且不可恢复。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                pendingDelete = null
            },
            MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                val slug = target?.slug ?: return@MochiDialogAction
                pendingDelete = null
                scope.launch {
                    store.delete(slug)
                        .onSuccess { toast.show("已删除 · $slug") }
                        .onFailure { err -> toast.show("删除失败", subtitle = err.message) }
                }
            },
        ),
    )
}

@Composable
private fun SurlIconTile(
    iconName: String,
    accent: Color,
) {
    val isDark = MochiTheme.colorScheme.isDark
    val shape = RoundedCornerShape(10.dp)
    val bg = accent.copy(alpha = if (isDark) 0.22f else 0.13f)
    val borderColor = accent.copy(alpha = if (isDark) 0.34f else 0.22f)

    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(shape)
            .background(bg)
            .border(0.75.dp, borderColor, shape),
        contentAlignment = Alignment.Center,
    ) {
        MochiLucideIcon(
            name = iconName,
            size = 18.dp,
            tint = accent,
        )
    }
}

@Composable
private fun SurlSlugCapsule(
    slug: String,
    accent: Color,
) {
    val isDark = MochiTheme.colorScheme.isDark
    val bg = accent.copy(alpha = if (isDark) 0.22f else 0.12f)
    val borderColor = accent.copy(alpha = if (isDark) 0.36f else 0.24f)

    Box(
        modifier = Modifier
            .widthIn(max = 128.dp)
            .clip(MochiCapsule)
            .background(bg)
            .border(0.75.dp, borderColor, MochiCapsule)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "/$slug",
            style = MochiTheme.textStyles.footnote.copy(
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
            ),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val ShortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

private fun formatShortDate(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .format(ShortDateFormatter)
}
