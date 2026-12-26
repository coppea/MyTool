package cn.coppea.mytool

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import cn.coppea.mytool.core.navigation.AppRoute
import cn.coppea.mytool.core.registry.FeatureId
import cn.coppea.mytool.core.registry.FeatureRegistry
import cn.coppea.mytool.core.theme.MyToolsTheme
import cn.coppea.mytool.feature.bili.BiliDetailScreen
import cn.coppea.mytool.feature.bili.BiliRefs
import cn.coppea.mytool.feature.bili.BiliScreen
import cn.coppea.mytool.feature.bili.BiliSettingsScreen
import cn.coppea.mytool.feature.ghpic.GhpicScreen
import cn.coppea.mytool.feature.ghpic.GhpicSettingsScreen
import cn.coppea.mytool.feature.gist.GistScreen
import cn.coppea.mytool.feature.gist.GistSettingsScreen
import cn.coppea.mytool.feature.home.HomeScreen
import cn.coppea.mytool.feature.mail.MailScreen
import cn.coppea.mytool.feature.mail.MailSettingsScreen
import cn.coppea.mytool.feature.subconv.SubConvScreen
import cn.coppea.mytool.feature.subs.SubsEditorScreen
import cn.coppea.mytool.feature.subs.SubsScreen
import cn.coppea.mytool.feature.subs.SubsSettingsScreen
import cn.coppea.mytool.feature.surl.SurlScreen
import cn.coppea.mytool.feature.surl.SurlSettingsScreen
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.navigation.typed.MochiTypedNavHost
import ui.feice.mochi.navigation.typed.rememberMochiTypedNavigator

@Composable
fun MyToolsApp(container: AppContainer) {
    val features by container.featureOrderStore.order.collectAsState()
    val spans by container.featureOrderStore.spans.collectAsState()

    MyToolsTheme {
        val nav = rememberMochiTypedNavigator(AppRoute.Home)
        val toast = rememberMochiToastState()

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
                if (BiliRefs.looksBili(event.text)) {
                    val currentRoute = runCatching {
                        nav.decodeRoute(nav.mochiNavigator.current)
                    }.getOrNull()
                    when {
                        currentRoute is AppRoute.Feature && currentRoute.featureKey == FeatureId.BILI.key -> Unit
                        currentRoute is AppRoute.FeatureSettings && currentRoute.featureKey == FeatureId.BILI.key -> nav.pop()
                        currentRoute is AppRoute.BiliDetail -> nav.pop()
                        else -> nav.push(AppRoute.Feature(FeatureId.BILI.key))
                    }
                    val feedback = container.biliStore.submitFromText(
                        event.text,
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
                        features = features,
                        spans = spans,
                        updateStore = container.updateStore,
                        toast = toast,
                        onMoveFeature = { from, to -> container.featureOrderStore.move(from, to) },
                        onSpanChange = { feature, span -> container.featureOrderStore.setSpan(feature.id, span) },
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
                        FeatureId.BILI -> BiliSettingsScreen(
                            store = container.biliStore,
                            toast = toast,
                            backTitle = backTitle,
                            onSaved = { nav.pop() },
                        )
                        FeatureId.SUBS -> SubsSettingsScreen(
                            store = container.subsStore,
                            toast = toast,
                            backTitle = backTitle,
                            onSaved = { nav.pop() },
                        )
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
                        FeatureId.MAIL -> MailSettingsScreen(
                            store = container.mailStore,
                            toast = toast,
                            backTitle = backTitle,
                            onSaved = { nav.pop() },
                        )
                        FeatureId.SURL -> SurlSettingsScreen(
                            store = container.surlStore,
                            toast = toast,
                            backTitle = backTitle,
                            onSaved = { nav.pop() },
                        )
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
