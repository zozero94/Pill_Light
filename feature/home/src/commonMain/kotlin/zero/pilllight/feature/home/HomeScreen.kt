package zero.pilllight.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakBottomNavBar
import zero.pilllight.core.designsystem.YakCollapsingTopBarContainer
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakDurSignalIconBadge
import zero.pilllight.core.designsystem.YakEmptyCardAction
import zero.pilllight.core.designsystem.YakEmptyStateCard
import zero.pilllight.core.designsystem.YakMainTab
import zero.pilllight.core.designsystem.YakMainTopBar
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.DurSignal

@Composable
fun HomeScreen(
    state: HomeUiState,
    onIntent: (HomeIntent) -> Unit,
    modifier: Modifier = Modifier,
    bannerSlot: (@Composable (Modifier) -> Unit)? = null,
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .navigationBarsPadding(),
    ) {
        YakCollapsingTopBarContainer(
            scrollState = scrollState,
            resetKey = state.isEmpty,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            topBar = {
                YakMainTopBar(
                    onOpenSettings = { onIntent(HomeIntent.OpenSettings) },
                    settingsTestTag = YakTestTags.HOME_SETTINGS_BTN,
                ) {
                    if (!state.isEmpty && state.streakDays > 0) {
                        Box(
                            modifier = Modifier
                                .background(YakColors.StreakBadgeBg, RoundedCornerShape(999.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "🔥 ${state.streakDays}일 연속 복약 중",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.StreakBadgeInk,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clearAndSetSemantics {
                                    contentDescription = "${state.streakDays}일 연속 복약 중"
                                },
                            )
                        }
                    }
                }
            },
        ) { topBarPadding ->
            // Scrollable body: Top Weekly Calendar -> Empty Card (with scan + quick-add CTA) OR Dose Cards Pager
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(top = topBarPadding + 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Date-synced weekly calendar card (Sunday–Saturday) linked to dose pager & Monthly Calendar
                WeeklyCalendarCard(
                    monthLabel = state.calendarMonthLabel,
                    days = state.weeklyDays,
                    daysByPage = state.weeklyDaysByPage,
                    todayEpochDay = state.todayEpochDay,
                    selectedEpochDay = state.selectedEpochDay,
                    notice = state.calendarNotice,
                    onSelectDay = { epochDay -> onIntent(HomeIntent.SelectCalendarDay(epochDay)) },
                    onSwipeWeek = { weekStart -> onIntent(HomeIntent.SwipeCalendarWeek(weekStart)) },
                    onOpenMonthlyCalendar = { onIntent(HomeIntent.OpenMonthlyCalendar) },
                    onDismissNotice = { onIntent(HomeIntent.DismissCalendarNotice) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                )

                val durBanner = state.durBanner
                if (durBanner != null) {
                    val isDanger = durBanner.severity == DurSignal.DANGER
                    val bg = if (isDanger) YakColors.DangerRedTint else YakColors.WarnYellowTint
                    val ink = if (isDanger) YakColors.OnDangerRedTint else YakColors.OnWarnYellowTint
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(bg)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "약봉투 상세에서 확인",
                            ) {
                                onIntent(HomeIntent.OpenBagDetail(durBanner.targetBag))
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag(YakTestTags.HOME_DUR_BANNER),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            YakDurSignalIconBadge(
                                severity = durBanner.severity,
                                size = 24.dp,
                            )
                            Text(
                                text = durBanner.title,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = ink,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "확인 ›",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = ink,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                }

                if (state.isEmpty) {
                    val hasPrnMedications = state.activeMedications.isNotEmpty()
                    YakEmptyStateCard(
                        title = if (hasPrnMedications) "예정된 복약 알림이 없어요" else "아직 등록된 약이 없어요",
                        subtitle = if (hasPrnMedications) {
                            "등록한 필요시 복용 상비약 ${state.activeMedications.size}종은\n'내 약봉투' 탭에서 관리하고 있어요"
                        } else {
                            "약봉투를 촬영하면 성분 충돌 검사와\n복약 알림을 바로 시작할 수 있어요"
                        },
                        primaryAction = YakEmptyCardAction(
                            label = "약봉투 촬영하기",
                            onClick = { onIntent(HomeIntent.OpenCamera) },
                            testTag = YakTestTags.HOME_SCAN_BTN,
                            showCameraIcon = true,
                        ),
                        secondaryAction = YakEmptyCardAction(
                            label = "+ 약 추가하기",
                            onClick = { onIntent(HomeIntent.OpenQuickAdd) },
                            testTag = YakTestTags.HOME_ADD_SUPPLEMENT_BTN,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                    )
                } else {
                    DoseCardsPager(
                        cards = state.doseCards,
                        defaultCardIndex = state.defaultCardIndex,
                        focusTargetCardId = state.focusTargetCardId,
                        focusRequestSeq = state.focusRequestSeq,
                        hasMoreOlder = state.hasMoreOlder,
                        hasMoreNewer = state.hasMoreNewer,
                        isLoadingOlder = state.isLoadingOlder,
                        isLoadingNewer = state.isLoadingNewer,
                        isSubmittingDose = state.submissionState is DoseSubmissionState.Submitting,
                        doseActionNotice = state.doseActionNotice,
                        onTakeCard = { cardId -> onIntent(HomeIntent.TakeDoseCard(cardId)) },
                        onUndoCard = { cardId -> onIntent(HomeIntent.UndoDoseCard(cardId)) },
                        onOpenBagDetail = { target -> onIntent(HomeIntent.OpenBagDetail(target)) },
                        expandedCardIds = state.expandedCardIds,
                        expandedBagGroupIdsByCard = state.expandedBagGroupIdsByCard,
                        onToggleCardExpanded = { cardId -> onIntent(HomeIntent.ToggleCardDrugsExpanded(cardId)) },
                        onToggleBagGroupExpanded = { cardId, groupId ->
                            onIntent(HomeIntent.ToggleBagGroupExpanded(cardId, groupId))
                        },
                        onCardSettled = { cardId -> onIntent(HomeIntent.OnPagerCardVisible(cardId)) },
                        onLoadOlder = { onIntent(HomeIntent.LoadOlderPage) },
                        onLoadNewer = { onIntent(HomeIntent.LoadNewerPage) },
                    )
                }
            }
        }

        // Custom Native Advanced Ad Slot (Home/MyBags/MonthlyCalendar only — omitted on Camera, DUR Result & Bag Detail)
        if (bannerSlot != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(YakColors.CanvasBg)
                    .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                bannerSlot(Modifier.fillMaxWidth())
            }
        }

        // BottomNavBar (3 tabs: 홈·알리미 / 약봉투 찍기 / 내 약봉투)
        YakBottomNavBar(
            selectedTab = YakMainTab.HOME,
            onSelectTab = { tab ->
                when (tab) {
                    YakMainTab.HOME -> Unit
                    YakMainTab.CAMERA -> onIntent(HomeIntent.OpenCamera)
                    YakMainTab.MY_BAGS -> onIntent(HomeIntent.OpenMyBags)
                }
            },
        )
    }
}
