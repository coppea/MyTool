package cn.coppea.mytool

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cn.coppea.mytool.core.navigation.AppRoute
import cn.coppea.mytool.core.registry.FeatureId
import cn.coppea.mytool.core.registry.FeatureRegistry
import cn.coppea.mytool.core.theme.MyToolsTheme
import cn.coppea.mytool.core.ui.BaseTokenSettingsScreen
import cn.coppea.mytool.feature.bili.BiliDetailScreen
import cn.coppea.mytool.feature.bili.BiliRefs
import cn.coppea.mytool.feature.bili.BiliScreen
import cn.coppea.mytool.feature.ghpic.GhpicScreen
import cn.coppea.mytool.feature.ghpic.GhpicSettingsScreen
import cn.coppea.mytool.feature.gist.GistScreen
import cn.coppea.mytool.feature.gist.GistSettingsScreen
import cn.coppea.mytool.feature.home.HomeScreen
import cn.coppea.mytool.feature.mail.MailScreen
import cn.coppea.mytool.feature.subconv.SubConvScreen
import cn.coppea.mytool.feature.subs.SubsEditorScreen
import cn.coppea.mytool.feature.subs.SubsScreen
import cn.coppea.mytool.feature.surl.SurlScreen
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.navigation.typed.MochiTypedNavHost
import ui.feice.mochi.navigation.typed.rememberMochiTypedNavigator

private data class PendingBiliShare(
    val rawText: String,
    val targetLabel: String,
    val totalCount: Int,
)

@Composable
fun MyToolsApp(container: AppContainer) {
    MyToolsTheme {
        val nav = rememberMochiTypedNavigator(AppRoute.Home)
        val toast = rememberMochiToastState()
        val scope = rememberCoroutineScope()
        var pendingShare by remember { mutableStateOf<PendingBiliShare?>(null) }

        val backTitle: (String) -> String = { route ->
            when (val decoded = nav.decodeRoute(route)) {
                is AppRoute.Home -> "我的工具"
                is AppRoute.Feature -> FeatureRegistry.byKey(decoded.featureKey)?.title ?: "工具"
                is AppRoute.FeatureSettings -> {
                    val title = FeatureRegistry.byKey(decoded.featureKey)?.title ?: "工具"
                    "${title}设置"
                }
                is AppRoute.SubsEditor -> if (decoded.itemId == null) "新建订阅" else "编辑订阅"
                is AppRoute.BiliDetail -> "总结"
                else -> "返回"
            }
        }

        LaunchedEffect(container) {
            container.sharedEvents.collect { event ->
                if (event == null) return@collect
                container.consumeSharedText(event.id)
                val refs = BiliRefs.refsOf(event.text)
                if (refs.isNotEmpty()) {
                    val currentRoute = runCatching {
                        nav.decodeRoute(nav.mochiNavigator.current)
                    }.getOrNull()
                    when {
                        currentRoute is AppRoute.Feature && currentRoute.featureKey == FeatureId.BILI.key -> Unit
                        currentRoute is AppRoute.FeatureSettings && currentRoute.featureKey == FeatureId.BILI.key -> nav.pop()
                        currentRoute is AppRoute.BiliDetail -> nav.pop()
                        else -> nav.push(AppRoute.Feature(FeatureId.BILI.key))
                    }
                    if (!container.biliStore.state.value.config.isReady) {
                        toast.show("请先配置总结服务地址")
                    } else {
                        pendingShare = PendingBiliShare(
                            rawText = event.text,
                            targetLabel = refs.first().key,
                            totalCount = refs.size,
                        )
                    }
                } else {
                    toast.show("未识别到 B 站链接")
                }
            }
        }

        ProvideMochiOverscroll {
            MochiTypedNavHost(
                navigator = nav,
                modifier = Modifier.fillMaxSize(),
                fallback = {
                    UnavailableRouteScreen(backTitle = backTitle)
                },
            ) {
                entry<AppRoute.Home> {
                    HomeScreen(
                        features = FeatureRegistry.all,
                        updater = container.appUpdater,
                        toast = toast,
                        onOpenFeature = { descriptor ->
                            nav.push(
                                AppRoute.Feature(descriptor.id.key),
                                from = "tool-${descriptor.id.key}",
                            )
                        },
                    )
                }

                entry<AppRoute.Feature> { route ->
                    val descriptor = FeatureRegistry.byKey(route.featureKey)
                    when (descriptor?.id) {
                        null -> UnavailableRouteScreen(backTitle = backTitle)
                        FeatureId.BILI -> BiliScreen(
                            store = container.biliStore,
                            clipboardHelper = container.clipboardHelper,
                            toast = toast,
                            backTitle = backTitle,
                            onOpenDetail = { bv, p ->
                                nav.push(AppRoute.BiliDetail(bv = bv, p = p))
                            },
                            onOpenSettings = {
                                nav.push(AppRoute.FeatureSettings(FeatureId.BILI.key))
                            },
                        )
                        FeatureId.SUBS -> SubsScreen(
                            store = container.subsStore,
                            clipboardHelper = container.clipboardHelper,
                            toast = toast,
                            backTitle = backTitle,
                            onAdd = { nav.push(AppRoute.SubsEditor(itemId = null)) },
                            onEdit = { item -> nav.push(AppRoute.SubsEditor(itemId = item.id)) },
                            onOpenSettings = {
                                nav.push(AppRoute.FeatureSettings(FeatureId.SUBS.key))
                            },
                        )
                        FeatureId.GHPIC -> GhpicScreen(
                            store = container.ghpicStore,
                            imageProcessor = container.ghpicImageProcessor,
                            imageLoader = container.imageLoader,
                            clipboardHelper = container.clipboardHelper,
                            toast = toast,
                            backTitle = backTitle,
                            onOpenSettings = {
                                nav.push(AppRoute.FeatureSettings(FeatureId.GHPIC.key))
                            },
                        )
                        FeatureId.GIST -> GistScreen(
                            store = container.gistStore,
                            clipboardHelper = container.clipboardHelper,
                            toast = toast,
                            backTitle = backTitle,
                            onOpenSettings = {
                                nav.push(AppRoute.FeatureSettings(FeatureId.GIST.key))
                            },
                        )
                        FeatureId.MAIL -> MailScreen(
                            store = container.mailStore,
                            clipboardHelper = container.clipboardHelper,
                            toast = toast,
                            backTitle = backTitle,
                            onOpenSettings = {
                                nav.push(AppRoute.FeatureSettings(FeatureId.MAIL.key))
                            },
                        )
                        FeatureId.SURL -> SurlScreen(
                            store = container.surlStore,
                            clipboardHelper = container.clipboardHelper,
                            toast = toast,
                            backTitle = backTitle,
                            onOpenSettings = {
                                nav.push(AppRoute.FeatureSettings(FeatureId.SURL.key))
                            },
                        )
                        FeatureId.SUBCONV -> SubConvScreen(
                            clipboardHelper = container.clipboardHelper,
                            toast = toast,
                            backTitle = backTitle,
                        )
                    }
                }

                entry<AppRoute.FeatureSettings> { route ->
                    val descriptor = FeatureRegistry.byKey(route.featureKey)
                    when (descriptor?.id) {
                        null -> UnavailableRouteScreen(backTitle = backTitle)
                        FeatureId.BILI -> {
                            val state by container.biliStore.state.collectAsState()
                            BaseTokenSettingsScreen(
                                title = "B 站总结设置",
                                saveNavId = "bili.save",
                                savedBase = state.config.base,
                                savedToken = state.config.apiToken,
                                sectionFooter = "公网地址仅支持 https://，本机或内网可使用 http://。凭据仅加密保存在本机 Android Keystore 中。",
                                tokenPlaceholder = "API Token",
                                saveSuccessMessage = "已保存总结配置",
                                clearDialogTitle = "清除 B 站总结配置？",
                                clearSuccessMessage = "已清除总结配置",
                                toast = toast,
                                backTitle = backTitle,
                                onSave = { b, t -> container.biliStore.saveConfig(b, t) },
                                onClear = { container.biliStore.clearConfig() },
                                onSaved = { nav.pop() },
                            )
                        }
                        FeatureId.SUBS -> {
                            val state by container.subsStore.state.collectAsState()
                            BaseTokenSettingsScreen(
                                title = "订阅管理设置",
                                saveNavId = "subs.settings.save",
                                savedBase = state.config.base,
                                savedToken = state.config.apiToken,
                                sectionFooter = "仅填域名即可（不要带路径），公网只支持 https://。Token 仅加密保存在本机 Android Keystore 中。",
                                saveSuccessMessage = "已保存订阅配置",
                                clearDialogTitle = "清空订阅配置？",
                                clearSuccessMessage = "已清空订阅配置",
                                toast = toast,
                                backTitle = backTitle,
                                onSave = { b, t -> container.subsStore.saveConfig(b, t) },
                                onClear = { container.subsStore.clearConfig() },
                                onSaved = { nav.pop() },
                            )
                        }
                        FeatureId.GHPIC -> GhpicSettingsScreen(
                            store = container.ghpicStore,
                            toast = toast,
                            backTitle = backTitle,
                            onSaved = { nav.pop() },
                        )
                        FeatureId.GIST -> GistSettingsScreen(
                            store = container.gistStore,
                            toast = toast,
                            backTitle = backTitle,
                            onSaved = { nav.pop() },
                        )
                        FeatureId.MAIL -> {
                            val state by container.mailStore.state.collectAsState()
                            BaseTokenSettingsScreen(
                                title = "邮件追踪设置",
                                saveNavId = "mail.save",
                                savedBase = state.config.base,
                                savedToken = state.config.apiToken,
                                sectionFooter = "公网地址仅支持 https://，本机或内网可使用 http://。Token 仅加密保存在本机 Keystore 中。",
                                tokenPlaceholder = "API Token",
                                saveSuccessMessage = "已保存邮件追踪配置",
                                clearDialogTitle = "清空邮件追踪配置？",
                                clearSuccessMessage = "已清空邮件追踪配置",
                                toast = toast,
                                backTitle = backTitle,
                                onSave = { b, t -> container.mailStore.saveConfig(b, t) },
                                onClear = { container.mailStore.clearConfig() },
                                onSaved = { nav.pop() },
                                extraContent = {
                                    MochiListSection(header = "使用说明") {
                                        MochiListRow(
                                            title = "免打扰",
                                            subtitle = "默认自动屏蔽创建 IP 与后端 OFFICE_IP，无需手动忽略",
                                        )
                                        MochiListRow(
                                            title = "防误报",
                                            subtitle = "网关与隐私预取仅计入扫描次数；同公司收件人请开启 60 秒冷静期",
                                        )
                                        MochiListRow(
                                            title = "插入像素",
                                            subtitle = "QQ 选「网络照片」，163 选「网址 URL」，其他客户端用源代码粘贴 HTML",
                                        )
                                    }
                                },
                            )
                        }
                        FeatureId.SURL -> {
                            val state by container.surlStore.state.collectAsState()
                            BaseTokenSettingsScreen(
                                title = "短链设置",
                                saveNavId = "surl.save",
                                savedBase = state.config.base,
                                savedToken = state.config.apiToken,
                                sectionFooter = "公网地址仅支持 https://，本机或内网可使用 http://。Token 仅加密保存在本机 Android Keystore 中。",
                                saveSuccessMessage = "已保存短链配置",
                                clearDialogTitle = "清空短链配置？",
                                clearSuccessMessage = "已清空短链配置",
                                toast = toast,
                                backTitle = backTitle,
                                onSave = { b, t -> container.surlStore.saveConfig(b, t) },
                                onClear = { container.surlStore.clearConfig() },
                                onSaved = { nav.pop() },
                            )
                        }
                        FeatureId.SUBCONV -> UnavailableRouteScreen(backTitle = backTitle)
                    }
                }

                entry<AppRoute.SubsEditor> { route ->
                    SubsEditorScreen(
                        store = container.subsStore,
                        itemId = route.itemId,
                        toast = toast,
                        backTitle = backTitle,
                        onDone = { nav.pop() },
                    )
                }

                entry<AppRoute.BiliDetail> { route ->
                    BiliDetailScreen(
                        bv = route.bv,
                        p = route.p,
                        store = container.biliStore,
                        clipboardHelper = container.clipboardHelper,
                        toast = toast,
                        backTitle = backTitle,
                    )
                }
            }

            val sharePrompt = pendingShare
            MochiDialog(
                visible = sharePrompt != null,
                onDismissRequest = { pendingShare = null },
                title = "提交 B 站总结？",
                message = when {
                    sharePrompt == null -> ""
                    sharePrompt.totalCount > 1 ->
                        "收到外部分享的 ${sharePrompt.totalCount} 条 B 站链接，确认提交第 1 条（${sharePrompt.targetLabel}）到总结服务吗？"
                    else ->
                        "收到外部分享的 B 站链接（${sharePrompt.targetLabel}），确认提交到总结服务吗？"
                },
                actions = persistentListOf(
                    MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                        pendingShare = null
                    },
                    MochiDialogAction("提交总结", MochiDialogActionRole.Default) {
                        val chosen = sharePrompt ?: return@MochiDialogAction
                        pendingShare = null
                        scope.launch {
                            val feedback = container.biliStore.submitFromText(
                                chosen.rawText,
                                emptyMessage = "未识别到 B 站链接",
                            )
                            if (feedback.openDetail != null) {
                                toast.show(feedback.message)
                                val afterRoute = runCatching {
                                    nav.decodeRoute(nav.mochiNavigator.current)
                                }.getOrNull()
                                if (afterRoute is AppRoute.Feature && afterRoute.featureKey == FeatureId.BILI.key) {
                                    nav.push(AppRoute.BiliDetail(bv = feedback.openDetail.first, p = feedback.openDetail.second))
                                }
                            } else if (feedback.message.isNotBlank()) {
                                toast.show(feedback.message)
                            }
                        }
                    },
                ),
            )

            // Placed outside NavHost so toasts survive push/pop transitions
            MochiToastHost(toast)
        }
    }
}

@Composable
private fun UnavailableRouteScreen(backTitle: (String) -> String) {
    MochiCompactTitleScaffold(
        title = "页面不可用",
        navigationIcon = { MochiBackButton(history = backTitle) },
    ) {
        MochiListSection {
            MochiListRow(
                title = "未找到对应的工具",
                subtitle = "该功能可能已移除或路由版本已变更。",
            )
        }
    }
}
