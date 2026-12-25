package cn.coppea.mytool

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import cn.coppea.mytool.core.navigation.AppRoute
import cn.coppea.mytool.core.registry.FeatureRegistry
import cn.coppea.mytool.core.theme.MyToolsTheme
import cn.coppea.mytool.feature.home.AppearanceSheet
import cn.coppea.mytool.feature.home.HomeScreen
import cn.coppea.mytool.feature.placeholder.PlaceholderFeatureScreen
import cn.coppea.mytool.feature.placeholder.PlaceholderSettingsScreen
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.mochiSheetBackdrop
import ui.feice.mochi.basic.rememberMochiSheetState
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
    val appearance by container.appearanceStore.config.collectAsState()
    val features by container.featureOrderStore.order.collectAsState()
    val spans by container.featureOrderStore.spans.collectAsState()

    MyToolsTheme(config = appearance) {
        val nav = rememberMochiTypedNavigator(AppRoute.Home)
        val toast = rememberMochiToastState()
        val appearanceSheet = rememberMochiSheetState()

        val backTitle: (String) -> String = { route ->
            when (val decoded = nav.decodeRoute(route)) {
                is AppRoute.Home -> "我的工具"
                is AppRoute.Feature -> FeatureRegistry.byKey(decoded.featureKey)?.title ?: "工具"
                is AppRoute.FeatureSettings -> {
                    val title = FeatureRegistry.byKey(decoded.featureKey)?.title ?: "工具"
                    "${title}设置"
                }
                else -> "返回"
            }
        }

        ProvideMochiOverscroll {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .mochiSheetBackdrop(appearanceSheet),
            ) {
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
                            onMoveFeature = { from, to -> container.featureOrderStore.move(from, to) },
                            onSpanChange = { feature, span -> container.featureOrderStore.setSpan(feature.id, span) },
                            onOpenFeature = { descriptor ->
                                nav.push(
                                    AppRoute.Feature(descriptor.id.key),
                                    from = "tool-${descriptor.id.key}",
                                )
                            },
                            onOpenAppearance = { appearanceSheet.show() },
                        )
                    }

                    entry<AppRoute.Feature> { route ->
                        val descriptor = FeatureRegistry.byKey(route.featureKey)
                        if (descriptor == null) {
                            UnavailableRouteScreen(backTitle = backTitle)
                        } else {
                            PlaceholderFeatureScreen(
                                feature = descriptor,
                                backTitle = backTitle,
                                onOpenSettings = {
                                    nav.push(AppRoute.FeatureSettings(descriptor.id.key))
                                },
                            )
                        }
                    }

                    entry<AppRoute.FeatureSettings> { route ->
                        val descriptor = FeatureRegistry.byKey(route.featureKey)
                        if (descriptor == null) {
                            UnavailableRouteScreen(backTitle = backTitle)
                        } else {
                            PlaceholderSettingsScreen(
                                feature = descriptor,
                                backTitle = backTitle,
                            )
                        }
                    }
                }

                AppearanceSheet(
                    state = appearanceSheet,
                    config = appearance,
                    onUpdate = { transform -> container.appearanceStore.update(transform) },
                )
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
