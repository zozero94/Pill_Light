package zero.friends.pilllight.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.designsystem.CapsulePillIcon
import zero.friends.pilllight.core.designsystem.PillThumbnail
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator

enum class DoseCardStatus {
    PAST,
    ACTIVE,
    UPCOMING,
}

data class HomeDrugItem(
    val name: String,
    val pillImageUrl: String? = null,
)

data class HomeDoseCard(
    val id: String,
    val status: DoseCardStatus,
    val title: String,
    val subtitle: String,
    val drugs: List<HomeDrugItem>,
    val ctaLabel: String,
    val remainingDoses: Int,
    val totalDoses: Int,
)

data class HomeUiState(
    val activeMedications: List<ActiveMedication> = emptyList(),
    val doseCards: List<HomeDoseCard> = emptyList(),
    val defaultCardIndex: Int = 0,
    val streakDays: Int = 0,
    val lastShiftNotice: String? = null,
) : UiState {
    val primaryMedication: ActiveMedication? get() = activeMedications.firstOrNull()
    val isEmpty: Boolean get() = doseCards.isEmpty()
}

sealed interface HomeIntent : UiIntent {
    data object Load : HomeIntent
    data object TakeDoseNow : HomeIntent
    data class TakeDoseCard(val cardId: String) : HomeIntent
    data object OpenCamera : HomeIntent
    data object OpenQuickAdd : HomeIntent
    data object OpenSettings : HomeIntent
}

sealed interface HomeEffect : UiEffect {
    data object NavigateToCamera : HomeEffect
    data object NavigateToQuickAdd : HomeEffect
    data object NavigateToSettings : HomeEffect
    data class ShowDoseTakenFeedback(val shiftedAlarm: Boolean) : HomeEffect
}

class HomeViewModel(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
    private val clockProvider: ClockProvider,
) : MviViewModel<HomeUiState, HomeIntent, HomeEffect>(HomeUiState()) {

    private var isSubmittingDose = false

    init {
        viewModelScope.launch {
            combine(
                medicationRepository.observeActiveMedications(),
                medicationRepository.observeStreakDays(),
            ) { list, streak -> list to streak }.collect { (list, streak) ->
                applySnapshot(list, streak)
            }
        }
    }

    override fun onIntent(intent: HomeIntent) {
        when (intent) {
            HomeIntent.Load -> {
                viewModelScope.launch {
                    val list = medicationRepository.getActiveMedications()
                    val streak = medicationRepository.getStreakDays()
                    applySnapshot(list, streak)
                }
            }

            HomeIntent.TakeDoseNow -> handleTakeDoseNow()
            is HomeIntent.TakeDoseCard -> {
                val targetCard = currentState.doseCards.firstOrNull { it.id == intent.cardId }
                if (targetCard?.status == DoseCardStatus.ACTIVE && targetCard.remainingDoses > 0) {
                    handleTakeDoseNow()
                }
            }

            HomeIntent.OpenCamera -> sendEffect(HomeEffect.NavigateToCamera)
            HomeIntent.OpenQuickAdd -> sendEffect(HomeEffect.NavigateToQuickAdd)
            HomeIntent.OpenSettings -> sendEffect(HomeEffect.NavigateToSettings)
        }
    }

    private fun applySnapshot(list: List<ActiveMedication>, streak: Int) {
        val cards = buildCardsFromMedications(list)
        val defaultIdx = cards.indexOfFirst { it.status == DoseCardStatus.ACTIVE }
            .takeIf { it >= 0 } ?: cards.lastIndex.coerceAtLeast(0)
        updateState {
            copy(
                activeMedications = list,
                doseCards = cards,
                defaultCardIndex = defaultIdx,
                streakDays = streak,
            )
        }
    }

    private fun handleTakeDoseNow() {
        val current = currentState.primaryMedication ?: return
        if (current.remainingDoses <= 0 || isSubmittingDose) return
        isSubmittingDose = true

        viewModelScope.launch {
            try {
                val nowMin = clockProvider.nowEpochMinutes()
                val adjustedNext = DoseScheduleCalculator.shiftNextAlarmIfTooClose(
                    takenAtEpochMinute = nowMin,
                    scheduledNextEpochMinute = current.nextAlarmEpochMinute,
                    dailyCount = current.dailyCount,
                )
                val shifted = adjustedNext > current.nextAlarmEpochMinute

                val updated = current.copy(
                    remainingDoses = (current.remainingDoses - 1).coerceAtLeast(0),
                    nextAlarmEpochMinute = adjustedNext,
                )
                medicationRepository.updateMedication(updated)
                if (shifted) {
                    alarmScheduler.rescheduleNextAlarm(updated.id, adjustedNext)
                }
                val newStreak = medicationRepository.incrementStreakDays()
                updateState {
                    copy(
                        streakDays = newStreak,
                        lastShiftNotice = if (shifted) "최소 복용 간격에 맞춰 다음 알람을 안전하게 뒤로 미뤘어요" else null,
                    )
                }
                sendEffect(HomeEffect.ShowDoseTakenFeedback(shiftedAlarm = shifted))
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                isSubmittingDose = false
            }
        }
    }

    private fun buildCardsFromMedications(medications: List<ActiveMedication>): List<HomeDoseCard> {
        if (medications.isEmpty()) return emptyList()
        val primary = medications.first()
        val drugs = medications.map { HomeDrugItem(name = it.drug.name, pillImageUrl = it.drug.pillImageUrl) }

        // If all doses are finished, show only a completed PAST summary card
        if (primary.remainingDoses <= 0) {
            return listOf(
                HomeDoseCard(
                    id = "past-${primary.id}",
                    status = DoseCardStatus.PAST,
                    title = "모든 약 복용 완료 ✓",
                    subtitle = "남은 약 0포 / ${primary.totalDoses}포 · 완주했어요",
                    drugs = drugs,
                    ctaLabel = "복용 완료 ✓",
                    remainingDoses = 0,
                    totalDoses = primary.totalDoses,
                ),
            )
        }

        val completedCount = (primary.totalDoses - primary.remainingDoses).coerceAtLeast(0)
        val cards = mutableListOf<HomeDoseCard>()
        if (completedCount > 0) {
            cards += HomeDoseCard(
                id = "past-${primary.id}",
                status = DoseCardStatus.PAST,
                title = "이전 약 복용 완료 ✓",
                subtitle = "식후 30분 · 복용 완료",
                drugs = drugs,
                ctaLabel = "복용 완료 ✓",
                remainingDoses = (primary.remainingDoses + 1).coerceAtMost(primary.totalDoses),
                totalDoses = primary.totalDoses,
            )
        }
        cards += HomeDoseCard(
            id = "active-${primary.id}",
            status = DoseCardStatus.ACTIVE,
            title = "다음 약 복용 예정",
            subtitle = "식후 30분 · 남은 약 ${primary.remainingDoses}포 / ${primary.totalDoses}포",
            drugs = drugs,
            ctaLabel = "방금 1포 먹었어요 ✓",
            remainingDoses = primary.remainingDoses,
            totalDoses = primary.totalDoses,
        )
        if (primary.remainingDoses > 1) {
            cards += HomeDoseCard(
                id = "upcoming-${primary.id}",
                status = DoseCardStatus.UPCOMING,
                title = "다음 예정 약",
                subtitle = "식후 30분 · 남은 약 ${primary.remainingDoses - 1}포 / ${primary.totalDoses}포",
                drugs = drugs,
                ctaLabel = "다음 복용 시간에 알림이 울려요",
                remainingDoses = primary.remainingDoses - 1,
                totalDoses = primary.totalDoses,
            )
        }
        return cards
    }
}

private val StreakBadgeYellow = Color(0xFFFFE083)
private val StreakBadgeInk = Color(0xFF231B00)
private val SoftSurfaceChip = Color(0xFFF1F3FF)
private val CardInnerRowBg = Color(0xFFF9F9FF)
private val PastCardSurface = Color(0xFFF3F4F6)
private val PastIconBoxBg = Color(0xFFE5E7EB)
private val WEEK_DAYS = listOf("월", "화", "수", "목", "금", "토", "일")

@Composable
fun HomeScreen(
    state: HomeUiState,
    onIntent: (HomeIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // TopAppBar: Traffic Light Emblem + (optional Streak Badge) + Settings button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clearAndSetSemantics { contentDescription = "약신호등" }
                    .background(YakColors.TrafficHousing, RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(YakColors.DotRed, CircleShape))
                Box(Modifier.size(10.dp).background(YakColors.DotYellow, CircleShape))
                Box(Modifier.size(10.dp).background(YakColors.DotGreen, CircleShape))
            }

            Spacer(Modifier.width(8.dp))

            Row(
                modifier = Modifier.weight(1f, fill = false),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!state.isEmpty && state.streakDays > 0) {
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .background(StreakBadgeYellow, RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "🔥 ${state.streakDays}일 연속 복약 중",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = StreakBadgeInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clearAndSetSemantics {
                                contentDescription = "${state.streakDays}일 연속 복약 중"
                            },
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onIntent(HomeIntent.OpenSettings) }
                        .semantics { contentDescription = "설정" },
                    contentAlignment = Alignment.Center,
                ) {
                    SettingsGearIcon(tint = YakColors.TextSecondary, modifier = Modifier.size(22.dp))
                }
            }
        }

        // Scrollable body
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.isEmpty) {
                EmptyMedicationCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                )
            } else {
                DoseCardsPager(
                    cards = state.doseCards,
                    defaultCardIndex = state.defaultCardIndex,
                    shiftNotice = state.lastShiftNotice,
                    onTakeCard = { cardId -> onIntent(HomeIntent.TakeDoseCard(cardId)) },
                )
            }

            // Secondary White Card: 약봉투 1초 촬영하기
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(YakColors.CardWhite)
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .clickable(role = Role.Button) { onIntent(HomeIntent.OpenCamera) }
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .testTag(YakTestTags.HOME_SCAN_BTN),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .background(YakColors.SafeGreenTintSoft, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        HomeCameraIcon(tint = YakColors.SafeGreenDark, modifier = Modifier.size(21.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "새로 받아온 약봉투가 있나요?",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 1.35.em,
                            color = YakColors.TextSecondary,
                        )
                        Text(
                            text = "약봉투 1초 촬영하기",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 1.35.em,
                            color = YakColors.TextPrimary,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                ArrowForwardIcon(tint = YakColors.TextSecondary, modifier = Modifier.size(20.dp))
            }

            // Compact Weekly Streak Strip (월~일)
            WeeklyStreakCard(
                completedDays = if (state.isEmpty) 0 else state.streakDays.coerceIn(0, 7),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            )
        }

        // Fixed 320x50 Banner Ad Placeholder (Home only)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(YakColors.CanvasBg)
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(320.dp)
                    .height(50.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SoftSurfaceChip)
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "AD · 320×50 배너 영역",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = YakColors.TextSecondary,
                )
            }
        }

        // BottomNavBar (Strict 2 tabs: 홈·알리미 / 약봉투 찍기)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(YakColors.CardWhite)
                .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(YakColors.SafeGreen)
                    .selectable(selected = true, role = Role.Tab, onClick = {})
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag(YakTestTags.NAV_TAB_HOME),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                HomeFilledIcon(tint = Color.White, modifier = Modifier.size(20.dp))
                Text(
                    text = "홈·알리미",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .selectable(
                        selected = false,
                        role = Role.Tab,
                        onClick = { onIntent(HomeIntent.OpenCamera) },
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag(YakTestTags.NAV_TAB_CAMERA),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                HomeCameraIcon(tint = YakColors.TextSecondary, modifier = Modifier.size(20.dp))
                Text(
                    text = "약봉투 찍기",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = YakColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun EmptyMedicationCard(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(YakColors.SafeGreenTintSoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            CapsulePillIcon(tint = YakColors.SafeGreenDark, modifier = Modifier.size(30.dp))
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "아직 등록된 약이 없어요",
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 1.35.em,
                color = YakColors.TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = "약봉투를 촬영하면 성분 충돌 검사와\n복약 알림을 바로 시작할 수 있어요",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 1.5.em,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DoseCardsPager(
    cards: List<HomeDoseCard>,
    defaultCardIndex: Int,
    shiftNotice: String?,
    onTakeCard: (String) -> Unit,
) {
    val safeInitial = defaultCardIndex.coerceIn(0, (cards.size - 1).coerceAtLeast(0))
    val defaultCardId = cards.getOrNull(safeInitial)?.id
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { cards.size })

    LaunchedEffect(defaultCardIndex, cards.size, defaultCardId) {
        val target = defaultCardIndex.coerceIn(0, (cards.size - 1).coerceAtLeast(0))
        if (pagerState.currentPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }

    HorizontalPager(
        state = pagerState,
        contentPadding = PaddingValues(horizontal = 24.dp),
        pageSpacing = 12.dp,
        key = { index -> cards.getOrNull(index)?.id ?: index },
        modifier = Modifier.fillMaxWidth(),
    ) { page ->
        val card = cards.getOrNull(page) ?: return@HorizontalPager
        DoseSchedulePagerCard(
            card = card,
            shiftNotice = if (card.status == DoseCardStatus.ACTIVE) shiftNotice else null,
            onTakeClick = { onTakeCard(card.id) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun DoseSchedulePagerCard(
    card: HomeDoseCard,
    shiftNotice: String?,
    onTakeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPast = card.status == DoseCardStatus.PAST
    val isActiveActionable = card.status == DoseCardStatus.ACTIVE && card.remainingDoses > 0

    // Left (past) card uses dimmed gray surface with WCAG AA readable text (no double alpha dimming);
    // Center (active) and Right (upcoming) cards share crisp active styling.
    val cardSurface = if (isPast) PastCardSurface else YakColors.CardWhite
    val titleColor = if (isPast) YakColors.TextSecondary else YakColors.TextPrimary
    val subColor = YakColors.TextSecondary
    val rowBg = if (isPast) PastIconBoxBg else CardInnerRowBg
    val iconBoxBg = if (isPast) YakColors.CardWhite else YakColors.SafeGreenTintSoft
    val iconTint = if (isPast) YakColors.TextSecondary else YakColors.SafeGreenDark
    val drugTextColor = if (isPast) YakColors.TextSecondary else YakColors.TextPrimary

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(cardSurface)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = card.title,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 1.32.em,
                letterSpacing = (-0.4).sp,
                color = titleColor,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = card.subtitle,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 1.42.em,
                color = subColor,
                modifier = if (card.status == DoseCardStatus.ACTIVE) {
                    Modifier.testTag(YakTestTags.HOME_REMAINING_TEXT)
                } else {
                    Modifier
                },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            card.drugs.forEach { drug ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(rowBg)
                        .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PillThumbnail(
                        imageUrl = drug.pillImageUrl,
                        contentDescription = null,
                        tint = iconTint,
                        containerColor = iconBoxBg,
                        modifier = Modifier.size(32.dp),
                    )
                    Text(
                        text = drug.name,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 1.35.em,
                        color = drugTextColor,
                    )
                }
            }
        }

        if (isActiveActionable) {
            Button(
                onClick = onTakeClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .testTag(YakTestTags.HOME_TAKE_NOW_BTN),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = YakColors.SafeGreenDark,
                    contentColor = Color.White,
                ),
            ) {
                Text(
                    text = card.ctaLabel,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 1.32.em,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isPast) PastIconBoxBg else SoftSurfaceChip)
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = card.ctaLabel,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }

        shiftNotice?.let { notice ->
            Text(
                text = notice,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 1.4.em,
                color = YakColors.SafeGreenDark,
            )
        }
    }
}

@Composable
private fun WeeklyStreakCard(
    completedDays: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clearAndSetSemantics {
                contentDescription = "이번 주 복약 현황, 7일 중 ${completedDays}일 완료"
            }
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WEEK_DAYS.forEachIndexed { index, label ->
            val checked = index < completedDays
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                    color = if (checked) YakColors.TextPrimary else YakColors.TextSecondary,
                )
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (checked) YakColors.SafeGreenDark else SoftSurfaceChip)
                        .then(
                            if (checked) Modifier else Modifier.border(1.dp, YakColors.BorderSubtle, CircleShape),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        CheckMarkIcon(tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeCameraIcon(tint: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val body = Path().apply {
                moveTo(w * 0.14f, h * 0.28f)
                lineTo(w * 0.31f, h * 0.28f)
                lineTo(w * 0.38f, h * 0.16f)
                lineTo(w * 0.62f, h * 0.16f)
                lineTo(w * 0.69f, h * 0.28f)
                lineTo(w * 0.86f, h * 0.28f)
                quadraticTo(w * 0.94f, h * 0.28f, w * 0.94f, h * 0.36f)
                lineTo(w * 0.94f, h * 0.78f)
                quadraticTo(w * 0.94f, h * 0.86f, w * 0.86f, h * 0.86f)
                lineTo(w * 0.14f, h * 0.86f)
                quadraticTo(w * 0.06f, h * 0.86f, w * 0.06f, h * 0.78f)
                lineTo(w * 0.06f, h * 0.36f)
                quadraticTo(w * 0.06f, h * 0.28f, w * 0.14f, h * 0.28f)
                close()
            }
            val lensCenter = Offset(w * 0.50f, h * 0.57f)
            val lensRadius = w * 0.17f
            onDrawBehind {
                drawPath(path = body, color = tint, style = stroke)
                drawCircle(color = tint, radius = lensRadius, center = lensCenter, style = stroke)
            }
        },
    )
}

@Composable
private fun HomeFilledIcon(tint: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val house = Path().apply {
                moveTo(w * 0.50f, h * 0.12f)
                lineTo(w * 0.88f, h * 0.45f)
                lineTo(w * 0.78f, h * 0.45f)
                lineTo(w * 0.78f, h * 0.86f)
                lineTo(w * 0.58f, h * 0.86f)
                lineTo(w * 0.58f, h * 0.60f)
                lineTo(w * 0.42f, h * 0.60f)
                lineTo(w * 0.42f, h * 0.86f)
                lineTo(w * 0.22f, h * 0.86f)
                lineTo(w * 0.22f, h * 0.45f)
                lineTo(w * 0.12f, h * 0.45f)
                close()
            }
            onDrawBehind {
                drawPath(path = house, color = tint)
            }
        },
    )
}

@Composable
private fun ArrowForwardIcon(tint: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokeWidth = 2.dp.toPx()
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val shaftStart = Offset(w * 0.18f, h * 0.50f)
            val shaftEnd = Offset(w * 0.80f, h * 0.50f)
            val head = Path().apply {
                moveTo(w * 0.54f, h * 0.22f)
                lineTo(w * 0.82f, h * 0.50f)
                lineTo(w * 0.54f, h * 0.78f)
            }
            onDrawBehind {
                drawLine(color = tint, start = shaftStart, end = shaftEnd, strokeWidth = strokeWidth, cap = StrokeCap.Round)
                drawPath(path = head, color = tint, style = stroke)
            }
        },
    )
}

@Composable
private fun CheckMarkIcon(tint: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val check = Path().apply {
                moveTo(w * 0.18f, h * 0.52f)
                lineTo(w * 0.42f, h * 0.76f)
                lineTo(w * 0.84f, h * 0.26f)
            }
            onDrawBehind {
                drawPath(path = check, color = tint, style = stroke)
            }
        },
    )
}

@Composable
private fun SettingsGearIcon(tint: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokeWidth = 1.9.dp.toPx()
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val center = Offset(w * 0.50f, h * 0.50f)
            val outerR = w * 0.28f
            val innerR = w * 0.11f
            val ticksPath = Path().apply {
                moveTo(w * 0.50f, h * 0.10f); lineTo(w * 0.50f, h * 0.20f)
                moveTo(w * 0.50f, h * 0.80f); lineTo(w * 0.50f, h * 0.90f)
                moveTo(w * 0.10f, h * 0.50f); lineTo(w * 0.20f, h * 0.50f)
                moveTo(w * 0.80f, h * 0.50f); lineTo(w * 0.90f, h * 0.50f)
                moveTo(w * 0.22f, h * 0.22f); lineTo(w * 0.29f, h * 0.29f)
                moveTo(w * 0.71f, h * 0.71f); lineTo(w * 0.78f, h * 0.78f)
                moveTo(w * 0.78f, h * 0.22f); lineTo(w * 0.71f, h * 0.29f)
                moveTo(w * 0.29f, h * 0.71f); lineTo(w * 0.22f, h * 0.78f)
            }
            onDrawBehind {
                drawCircle(color = tint, radius = outerR, center = center, style = stroke)
                drawCircle(color = tint, radius = innerR, center = center, style = stroke)
                drawPath(path = ticksPath, color = tint, style = stroke)
            }
        },
    )
}
