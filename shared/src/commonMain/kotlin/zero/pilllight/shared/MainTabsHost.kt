package zero.pilllight.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.EpochDay
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.MonthlyCalendarLaunch
import zero.pilllight.feature.home.HomeEffect
import zero.pilllight.feature.home.HomeScreen
import zero.pilllight.feature.home.HomeViewModel
import zero.pilllight.feature.home.MonthlyCalendarEffect
import zero.pilllight.feature.home.MonthlyCalendarScreen
import zero.pilllight.feature.home.MonthlyCalendarViewModel
import zero.pilllight.feature.mybags.BagDetailEffect
import zero.pilllight.feature.mybags.BagDetailIntent
import zero.pilllight.feature.mybags.BagDetailScreen
import zero.pilllight.feature.mybags.BagDetailViewModel
import zero.pilllight.feature.mybags.MyBagsEffect
import zero.pilllight.feature.mybags.MyBagsIntent
import zero.pilllight.feature.mybags.MyBagsScreen
import zero.pilllight.feature.mybags.MyBagsSheetState
import zero.pilllight.feature.mybags.MyBagsViewModel
import zero.pilllight.shared.bridge.AnalyticsRegistry
import zero.pilllight.shared.bridge.BannerAdSlotRegistry
import zero.pilllight.shared.bridge.NativeAdPlacement
import zero.pilllight.shared.di.AppComponent

@Composable
internal fun HomeRouteHost(
    appComponent: AppComponent,
    isUnderlay: Boolean = false,
    onStartBagScan: (MainSubRoute, MainSubRoute?) -> Unit,
    onNavigateToSubRoute: (MainSubRoute) -> Unit,
    onOpenQuickAdd: (FolderId?) -> Unit,
    onOpenSettings: (MainSubRoute) -> Unit,
    onOpenMonthlyCalendar: (EpochDay?) -> Unit,
    onOpenBagDetail: (BagDetailTarget, MainSubRoute) -> Unit,
) {
    val homeVm: HomeViewModel = viewModel { appComponent.homeViewModelFactory() }
    val homeState by homeVm.state.collectAsState()
    if (!isUnderlay) {
        LaunchedEffect(homeVm) {
            homeVm.effect.collect { eff ->
                when (eff) {
                    HomeEffect.NavigateToCamera -> {
                        AnalyticsRegistry.current().logEvent("home_open_camera")
                        onStartBagScan(MainSubRoute.HOME, null)
                    }

                    HomeEffect.NavigateToMyBags -> {
                        AnalyticsRegistry.current().logEvent("home_open_my_bags")
                        onNavigateToSubRoute(MainSubRoute.MY_BAGS)
                    }

                    is HomeEffect.ShowDoseTakenFeedback -> {
                        AnalyticsRegistry.current().logEvent(
                            name = "home_dose_taken",
                            params = mapOf("shifted_alarm" to eff.shiftedAlarm),
                        )
                    }

                    HomeEffect.ShowDoseUndoneFeedback -> {
                        AnalyticsRegistry.current().logEvent("home_dose_undone")
                    }

                    HomeEffect.NavigateToQuickAdd -> {
                        AnalyticsRegistry.current().logEvent("home_quick_add_tapped")
                        onOpenQuickAdd(null)
                    }

                    HomeEffect.NavigateToSettings -> {
                        AnalyticsRegistry.current().logEvent("home_settings_tapped")
                        onOpenSettings(MainSubRoute.HOME)
                    }

                    is HomeEffect.NavigateToMonthlyCalendar -> {
                        AnalyticsRegistry.current().logEvent("home_open_monthly_calendar")
                        onOpenMonthlyCalendar(eff.initialEpochDay)
                    }

                    is HomeEffect.OpenBagDetail -> {
                        onOpenBagDetail(eff.target, MainSubRoute.HOME)
                    }
                }
            }
        }
    }
    HomeScreen(
        state = homeState,
        onIntent = if (isUnderlay) ({}) else homeVm::onIntent,
        bannerSlot = if (isUnderlay) {
            { _ -> }
        } else {
            { adModifier ->
                BannerAdSlotRegistry.current().NativeBannerSlot(NativeAdPlacement.HOME, adModifier)
            }
        },
    )
}

@Composable
internal fun MonthlyCalendarRouteHost(
    appComponent: AppComponent,
    routeStores: RouteViewModelStoreHolder,
    sessionAtEntry: Int,
    initialEpochDay: Long?,
    isCurrentRouteActive: Boolean,
    isUnderlay: Boolean = false,
    latestCurrentRoute: () -> AppRootRoute,
    latestBagDetailReturnRoute: () -> MainSubRoute,
    latestCalendarSessionSeq: () -> Int,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    onNavigateBackToHome: () -> Unit,
    onOpenBagDetail: (BagDetailTarget, MainSubRoute) -> Unit,
) {
    val calendarStoreKey = "monthly_calendar:$sessionAtEntry"
    val calendarScopedOwner = remember(routeStores, calendarStoreKey) {
        routeStores.ownerFor(calendarStoreKey)
    }
    if (!isUnderlay) {
        DisposableEffect(routeStores, calendarStoreKey, sessionAtEntry) {
            onDispose {
                val keepingForDetail = latestCurrentRoute() == AppRootRoute.BAG_DETAIL &&
                    latestBagDetailReturnRoute() == MainSubRoute.MONTHLY_CALENDAR &&
                    latestCalendarSessionSeq() == sessionAtEntry
                if (!keepingForDetail &&
                    (latestCurrentRoute() != AppRootRoute.MONTHLY_CALENDAR ||
                        latestCalendarSessionSeq() != sessionAtEntry)
                ) {
                    routeStores.clearKey(calendarStoreKey)
                }
            }
        }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides calendarScopedOwner) {
        val calendarVm: MonthlyCalendarViewModel = viewModel(key = calendarStoreKey) {
            appComponent.monthlyCalendarViewModelFactory(
                MonthlyCalendarLaunch(
                    initialEpochDay = initialEpochDay?.let(::EpochDay),
                ),
            )
        }
        val calendarState by calendarVm.state.collectAsState()

        if (!isUnderlay) {
            backHandler(isCurrentRouteActive) {
                onNavigateBackToHome()
            }

            LaunchedEffect(calendarVm) {
                calendarVm.effect.collect { eff ->
                    when (eff) {
                        MonthlyCalendarEffect.NavigateBack -> {
                            onNavigateBackToHome()
                        }
                        is MonthlyCalendarEffect.OpenBagDetail -> {
                            onOpenBagDetail(eff.target, MainSubRoute.MONTHLY_CALENDAR)
                        }
                    }
                }
            }
        }

        MonthlyCalendarScreen(
            state = calendarState,
            onIntent = if (isUnderlay) ({}) else calendarVm::onIntent,
            bannerSlot = if (isUnderlay) {
                { _ -> }
            } else {
                { adModifier ->
                    BannerAdSlotRegistry.current()
                        .NativeBannerSlot(NativeAdPlacement.MONTHLY_CALENDAR, adModifier)
                }
            },
        )
    }
}

@Composable
internal fun MyBagsRouteHost(
    appComponent: AppComponent,
    isCurrentRouteActive: Boolean,
    isUnderlay: Boolean = false,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    onNavigateToSubRoute: (MainSubRoute) -> Unit,
    onStartBagScan: (MainSubRoute, MainSubRoute?) -> Unit,
    onOpenQuickAdd: (FolderId?) -> Unit,
    onOpenSettings: (MainSubRoute) -> Unit,
    onOpenBagDetail: (BagDetailTarget, MainSubRoute) -> Unit,
    onShowToast: (String, DurSignal?) -> Unit,
) {
    val myBagsVm: MyBagsViewModel = viewModel { appComponent.myBagsViewModelFactory() }
    val myBagsState by myBagsVm.state.collectAsState()

    if (!isUnderlay) {
        backHandler(isCurrentRouteActive) {
            when (myBagsState.sheetState) {
                is MyBagsSheetState.CreateFolder -> myBagsVm.onIntent(MyBagsIntent.CloseCreateFolderSheet)
                is MyBagsSheetState.FolderManage -> myBagsVm.onIntent(MyBagsIntent.CloseFolderManageSheet)
                MyBagsSheetState.Hidden -> onNavigateToSubRoute(MainSubRoute.HOME)
            }
        }

        LaunchedEffect(myBagsVm) {
            myBagsVm.effect.collect { eff ->
                when (eff) {
                    MyBagsEffect.NavigateToHome -> {
                        onNavigateToSubRoute(MainSubRoute.HOME)
                    }

                    MyBagsEffect.NavigateToCamera -> {
                        AnalyticsRegistry.current().logEvent("my_bags_open_camera")
                        onStartBagScan(MainSubRoute.MY_BAGS, null)
                    }

                    is MyBagsEffect.NavigateToQuickAdd -> {
                        AnalyticsRegistry.current().logEvent("my_bags_quick_add_tapped")
                        onOpenQuickAdd(eff.targetFolderId)
                    }

                    MyBagsEffect.NavigateToSettings -> {
                        AnalyticsRegistry.current().logEvent("my_bags_settings_tapped")
                        onOpenSettings(MainSubRoute.MY_BAGS)
                    }

                    is MyBagsEffect.OpenBagDetail -> {
                        onOpenBagDetail(eff.target, MainSubRoute.MY_BAGS)
                    }

                    is MyBagsEffect.ShowToast -> onShowToast(eff.message, null)
                }
            }
        }
    }

    MyBagsScreen(
        state = myBagsState,
        onIntent = if (isUnderlay) ({}) else myBagsVm::onIntent,
        bannerSlot = if (isUnderlay) {
            { _ -> }
        } else {
            { adModifier ->
                BannerAdSlotRegistry.current()
                    .NativeBannerSlot(NativeAdPlacement.MY_BAGS, adModifier)
            }
        },
    )
}

@Composable
internal fun BagDetailRouteHost(
    appComponent: AppComponent,
    routeStores: RouteViewModelStoreHolder,
    selectedBagDetailTargetKey: String,
    route: AppRootRoute,
    currentRoute: AppRootRoute,
    isQuickSearchOpen: Boolean,
    latestCurrentRoute: () -> AppRootRoute,
    latestBagTargetKey: () -> String,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    onNavigateReturn: () -> Unit,
    onOpenAddToBagSearch: (CardGroupId) -> Unit,
    onShowToast: (String, DurSignal?) -> Unit,
    onEnsureNotificationPermission: () -> Unit,
    onSwipeBackBlockedChanged: (Boolean) -> Unit = {},
) {
    val decodedTarget = decodeBagDetailTarget(selectedBagDetailTargetKey)
    if (decodedTarget == null) {
        LaunchedEffect(Unit) {
            onNavigateReturn()
        }
    } else {
        val storeKey = "bag_detail:${decodedTarget.storageKey}"
        val scopedOwner = remember(routeStores, storeKey) { routeStores.ownerFor(storeKey) }
        DisposableEffect(routeStores, storeKey) {
            onDispose {
                if (latestCurrentRoute() != AppRootRoute.BAG_DETAIL ||
                    decodeBagDetailTarget(latestBagTargetKey())?.storageKey != decodedTarget.storageKey
                ) {
                    routeStores.clearKey(storeKey)
                }
            }
        }
        CompositionLocalProvider(LocalViewModelStoreOwner provides scopedOwner) {
            val detailVm: BagDetailViewModel = viewModel(key = storeKey) {
                appComponent.bagDetailViewModelFactory(decodedTarget)
            }
            val detailState by detailVm.state.collectAsState()
            val blocksSwipe = detailState.isSheetVisible || detailState.isMutating
            val isBagDetailActive = route == currentRoute && !isQuickSearchOpen
            LaunchedEffect(blocksSwipe, isBagDetailActive) {
                if (isBagDetailActive) {
                    onSwipeBackBlockedChanged(blocksSwipe)
                }
            }

            LaunchedEffect(
                route,
                currentRoute,
                detailState.isLoaded,
                detailState.isMutating,
                detailState.medications.isEmpty(),
            ) {
                if (route == currentRoute &&
                    detailState.isLoaded &&
                    !detailState.isMutating &&
                    detailState.medications.isEmpty()
                ) {
                    onNavigateReturn()
                }
            }

            backHandler(route == currentRoute && !isQuickSearchOpen) {
                if (detailState.isMutating) return@backHandler
                if (detailState.isSheetVisible) {
                    detailVm.onIntent(BagDetailIntent.DismissSheet)
                } else {
                    onNavigateReturn()
                }
            }

            LaunchedEffect(detailVm) {
                detailVm.effect.collect { eff ->
                    when (eff) {
                        BagDetailEffect.NavigateBack -> {
                            if (latestCurrentRoute() == AppRootRoute.BAG_DETAIL) {
                                onNavigateReturn()
                            }
                        }
                        BagDetailEffect.AlarmEnabled -> {
                            onEnsureNotificationPermission()
                        }
                        is BagDetailEffect.OpenAddDrugSearch -> {
                            AnalyticsRegistry.current().logEvent("bag_detail_add_drug_tapped")
                            onOpenAddToBagSearch(eff.cardGroupId)
                        }
                        is BagDetailEffect.ShowToast -> onShowToast(eff.message, null)
                    }
                }
            }

            BagDetailScreen(
                state = detailState,
                onIntent = detailVm::onIntent,
            )
        }
    }
}
