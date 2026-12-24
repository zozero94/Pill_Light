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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.designsystem.CapsulePillIcon
import zero.friends.pilllight.core.designsystem.PillThumbnail
import zero.friends.pilllight.core.designsystem.YakBottomNavBar
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakMainTab
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.DoseTimelineSlot
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator

const val TIMELINE_PAGE_SIZE = 20
const val TIMELINE_PREFETCH_THRESHOLD = 3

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
    val scheduledEpochMinute: Long = 0L,
)

data class HomeUiState(
    val activeMedications: List<ActiveMedication> = emptyList(),
    val doseCards: List<HomeDoseCard> = emptyList(),
    val defaultCardIndex: Int = 0,
    val focusTargetCardId: String? = null,
    val hasMoreOlder: Boolean = false,
    val hasMoreNewer: Boolean = false,
    val isLoadingOlder: Boolean = false,
    val isLoadingNewer: Boolean = false,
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
    data object LoadOlderPage : HomeIntent
    data object LoadNewerPage : HomeIntent
    data object OpenCamera : HomeIntent
    data object OpenMyBags : HomeIntent
    data object OpenQuickAdd : HomeIntent
    data object OpenSettings : HomeIntent
}

sealed interface HomeEffect : UiEffect {
    data object NavigateToCamera : HomeEffect
    data object NavigateToMyBags : HomeEffect
    data object NavigateToQuickAdd : HomeEffect
    data object NavigateToSettings : HomeEffect
    data class ShowDoseTakenFeedback(val shiftedAlarm: Boolean) : HomeEffect
}

class HomeViewModel(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
    private val clockProvider: ClockProvider,
    private val drugCatalogRepository: DrugCatalogRepository? = null,
) : MviViewModel<HomeUiState, HomeIntent, HomeEffect>(HomeUiState()) {

    private var isSubmittingDose = false
    private var loadedSlots: List<DoseTimelineSlot> = emptyList()
    private var olderPageJob: Job? = null
    private var newerPageJob: Job? = null
    private var windowGeneration: Long = 0L
    private var olderLoadFailed = false
    private var newerLoadFailed = false
    private val attemptedImageBackfillIds = HashSet<String>()

    init {
        viewModelScope.launch {
            combine(
                medicationRepository.observeActiveMedications(),
                medicationRepository.observeTimelineChanges(),
                medicationRepository.observeStreakDays(),
            ) { list, _, streak -> list to streak }.collectLatest { (list, streak) ->
                reloadInitialWindow(list, streak)
            }
        }
    }

    override fun onIntent(intent: HomeIntent) {
        when (intent) {
            HomeIntent.Load -> {
                viewModelScope.launch {
                    val list = medicationRepository.getActiveMedications()
                    val streak = medicationRepository.getStreakDays()
                    reloadInitialWindow(list, streak)
                }
            }

            HomeIntent.TakeDoseNow -> handleTakeDoseNow(targetCardId = null)
            is HomeIntent.TakeDoseCard -> {
                val targetCard = currentState.doseCards.firstOrNull { it.id == intent.cardId }
                if (targetCard?.status == DoseCardStatus.ACTIVE && targetCard.remainingDoses > 0) {
                    handleTakeDoseNow(targetCardId = intent.cardId)
                }
            }

            HomeIntent.LoadOlderPage -> loadOlderPage()
            HomeIntent.LoadNewerPage -> loadNewerPage()
            HomeIntent.OpenCamera -> sendEffect(HomeEffect.NavigateToCamera)
            HomeIntent.OpenMyBags -> sendEffect(HomeEffect.NavigateToMyBags)
            HomeIntent.OpenQuickAdd -> sendEffect(HomeEffect.NavigateToQuickAdd)
            HomeIntent.OpenSettings -> sendEffect(HomeEffect.NavigateToSettings)
        }
    }

    private suspend fun reloadInitialWindow(list: List<ActiveMedication>, streak: Int) {
        olderPageJob?.cancel()
        newerPageJob?.cancel()
        windowGeneration += 1L
        val generation = windowGeneration
        olderLoadFailed = false
        newerLoadFailed = false

        val window = medicationRepository.loadInitialTimelineWindow(pageSize = TIMELINE_PAGE_SIZE)
        if (generation != windowGeneration) return
        loadedSlots = window.slots
        val cards = buildCardsFromSlots(loadedSlots)
        val defaultIdx = resolveDefaultCardIndex(cards)
        val focusId = cards.getOrNull(defaultIdx)?.id
        updateState {
            copy(
                activeMedications = list,
                doseCards = cards,
                defaultCardIndex = defaultIdx,
                focusTargetCardId = focusId,
                hasMoreOlder = window.hasMoreOlder,
                hasMoreNewer = window.hasMoreNewer,
                isLoadingOlder = false,
                isLoadingNewer = false,
                streakDays = streak,
            )
        }
        scheduleMissingImageBackfill(list)
    }

    private fun scheduleMissingImageBackfill(medications: List<ActiveMedication>) {
        val catalog = drugCatalogRepository ?: return
        val candidates = medications
            .filter { med ->
                med.drug.pillImageUrl.isNullOrBlank() &&
                    !med.drug.isNonPillDosageForm &&
                    attemptedImageBackfillIds.add(med.id)
            }
            .take(6)
        if (candidates.isEmpty()) return

        viewModelScope.launch {
            for (med in candidates) {
                try {
                    val targetStem = extractPreParenStem(med.drug.name)
                    if (targetStem.length < 2) continue
                    val remote = catalog.searchRemoteDrugs(med.drug.name)
                    val matched = remote.firstOrNull { candidate ->
                        val url = candidate.pillImageUrl
                        if (url.isNullOrBlank()) return@firstOrNull false
                        val candidateStem = extractPreParenStem(candidate.name)
                        candidateStem.length >= 2 &&
                            (candidateStem.startsWith(targetStem) || targetStem.startsWith(candidateStem))
                    } ?: continue

                    medicationRepository.updateMedication(
                        med.copy(
                            drug = med.drug.copy(
                                pillImageUrl = matched.pillImageUrl,
                                catalogRevision = med.drug.catalogRevision ?: matched.catalogRevision,
                            ),
                        ),
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort thumbnail hydration; never disturb home timeline on network failure
                }
            }
        }
    }

    private fun extractPreParenStem(name: String): String {
        val beforeParen = name.substringBefore('(').substringBefore('[')
        val withoutDosage = beforeParen.replace(BACKFILL_DOSAGE_REGEX, "")
        val withoutForm = withoutDosage.replace(BACKFILL_FORM_SUFFIX_REGEX, "")
        val chosen = if (withoutForm.trim().length >= 2) withoutForm else withoutDosage
        return chosen.replace(BACKFILL_NON_ALNUM_REGEX, "").uppercase()
    }

    private fun loadOlderPage() {
        val stateSnapshot = currentState
        if (stateSnapshot.isLoadingOlder || !stateSnapshot.hasMoreOlder || olderLoadFailed) return
        val oldestMinute = loadedSlots.firstOrNull()?.scheduledEpochMinute ?: return
        val generation = windowGeneration

        updateState { copy(isLoadingOlder = true) }
        olderPageJob?.cancel()
        olderPageJob = viewModelScope.launch {
            try {
                val olderWindow = medicationRepository.loadOlderTimelinePage(
                    beforeEpochMinute = oldestMinute,
                    limit = TIMELINE_PAGE_SIZE,
                )
                if (generation != windowGeneration) return@launch
                val merged = mergeSlotsChronologically(olderWindow.slots, loadedSlots)
                loadedSlots = merged
                val cards = buildCardsFromSlots(merged)
                val defaultIdx = resolveDefaultCardIndex(cards)
                updateState {
                    copy(
                        doseCards = cards,
                        defaultCardIndex = defaultIdx,
                        // Preserve focusTargetCardId so prepending older cards never jumps the pager
                        focusTargetCardId = focusTargetCardId ?: cards.getOrNull(defaultIdx)?.id,
                        hasMoreOlder = olderWindow.hasMoreOlder,
                        isLoadingOlder = false,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (generation == windowGeneration) {
                    olderLoadFailed = true
                    updateState { copy(isLoadingOlder = false) }
                }
            }
        }
    }

    private fun loadNewerPage() {
        val stateSnapshot = currentState
        if (stateSnapshot.isLoadingNewer || !stateSnapshot.hasMoreNewer || newerLoadFailed) return
        val newestMinute = loadedSlots.lastOrNull()?.scheduledEpochMinute ?: return
        val generation = windowGeneration

        updateState { copy(isLoadingNewer = true) }
        newerPageJob?.cancel()
        newerPageJob = viewModelScope.launch {
            try {
                val newerWindow = medicationRepository.loadNewerTimelinePage(
                    afterEpochMinute = newestMinute,
                    limit = TIMELINE_PAGE_SIZE,
                )
                if (generation != windowGeneration) return@launch
                val merged = mergeSlotsChronologically(loadedSlots, newerWindow.slots)
                loadedSlots = merged
                val cards = buildCardsFromSlots(merged)
                val defaultIdx = resolveDefaultCardIndex(cards)
                updateState {
                    copy(
                        doseCards = cards,
                        defaultCardIndex = defaultIdx,
                        focusTargetCardId = focusTargetCardId ?: cards.getOrNull(defaultIdx)?.id,
                        hasMoreNewer = newerWindow.hasMoreNewer,
                        isLoadingNewer = false,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (generation == windowGeneration) {
                    newerLoadFailed = true
                    updateState { copy(isLoadingNewer = false) }
                }
            }
        }
    }

    private fun handleTakeDoseNow(targetCardId: String?) {
        if (isSubmittingDose) return
        val activeCard = if (targetCardId != null) {
            currentState.doseCards.firstOrNull { it.id == targetCardId && it.status == DoseCardStatus.ACTIVE }
        } else {
            currentState.doseCards.firstOrNull { it.status == DoseCardStatus.ACTIVE }
        } ?: return
        if (activeCard.remainingDoses <= 0) return

        isSubmittingDose = true
        viewModelScope.launch {
            try {
                val nowMin = clockProvider.nowEpochMinutes()
                val outcome = medicationRepository.takeTimelineSlot(
                    scheduledEpochMinute = activeCard.scheduledEpochMinute,
                    takenAtEpochMinute = nowMin,
                )
                if (outcome.takenScheduleCount == 0) return@launch

                outcome.shiftedAlarms.forEach { (rxId, adjustedMinute) ->
                    alarmScheduler.rescheduleNextAlarm(rxId, adjustedMinute)
                }
                medicationRepository.incrementStreakDays()
                updateState {
                    copy(
                        lastShiftNotice = if (outcome.shiftedAlarm) {
                            "최소 복용 간격에 맞춰 다음 알람을 안전하게 뒤로 미뤘어요"
                        } else {
                            null
                        },
                    )
                }
                sendEffect(HomeEffect.ShowDoseTakenFeedback(shiftedAlarm = outcome.shiftedAlarm))
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                isSubmittingDose = false
            }
        }
    }

    private fun mergeSlotsChronologically(
        first: List<DoseTimelineSlot>,
        second: List<DoseTimelineSlot>,
    ): List<DoseTimelineSlot> {
        val byMinute = LinkedHashMap<Long, DoseTimelineSlot>(first.size + second.size)
        first.forEach { byMinute[it.scheduledEpochMinute] = it }
        second.forEach { byMinute[it.scheduledEpochMinute] = it }
        return byMinute.values.sortedBy { it.scheduledEpochMinute }
    }

    private fun resolveDefaultCardIndex(cards: List<HomeDoseCard>): Int {
        if (cards.isEmpty()) return 0
        val activeIdx = cards.indexOfFirst { it.status == DoseCardStatus.ACTIVE }
        return if (activeIdx >= 0) activeIdx else cards.lastIndex
    }

    private fun buildCardsFromSlots(slots: List<DoseTimelineSlot>): List<HomeDoseCard> {
        if (slots.isEmpty()) return emptyList()
        val nowMin = clockProvider.nowEpochMinutes()
        val localHm = clockProvider.currentHourMinute()
        val firstPendingIndex = slots.indexOfFirst { !it.isAllTaken }

        return slots.mapIndexed { idx, slot ->
            val status = when {
                slot.isAllTaken -> DoseCardStatus.PAST
                idx == firstPendingIndex -> DoseCardStatus.ACTIVE
                else -> DoseCardStatus.UPCOMING
            }
            val pendingSchedules = slot.schedules.filter { it.status == DoseScheduleStatus.PENDING }
            val visibleSchedules = if (pendingSchedules.isNotEmpty()) pendingSchedules else slot.schedules
            val primarySchedule = visibleSchedules.first()
            val distinctRxCount = visibleSchedules.map { it.prescriptionId }.distinct().size
            val totalDoses = primarySchedule.totalDoses.coerceAtLeast(1)
            val remainingAtSlot = if (slot.isAllTaken) {
                0
            } else {
                (totalDoses - primarySchedule.doseNumber + 1).coerceAtLeast(1)
            }
            val slotTimeLabel = DoseScheduleCalculator.formatSlotScheduleLabel(
                slotEpochMinute = slot.scheduledEpochMinute,
                nowEpochMinute = nowMin,
                localHourMinute = localHm,
            )
            val mealRelation = primarySchedule.mealRelation.ifBlank { "식후 30분" }

            val title = when (status) {
                DoseCardStatus.PAST -> {
                    if (firstPendingIndex < 0 && idx == slots.lastIndex) {
                        "모든 약 복용 완료 ✓"
                    } else {
                        "이전 약 복용 완료 ✓"
                    }
                }
                DoseCardStatus.ACTIVE -> "다음 약 복용 예정"
                DoseCardStatus.UPCOMING -> "다음 예정 약"
            }

            val subtitle = when (status) {
                DoseCardStatus.PAST -> {
                    val takenMin = slot.latestTakenAtEpochMinute ?: slot.scheduledEpochMinute
                    val takenLabel = DoseScheduleCalculator.formatTakenTimeLabel(takenMin, nowMin, localHm)
                    if (distinctRxCount > 1) {
                        "$takenLabel · 총 ${slot.drugs.size}종"
                    } else {
                        "$takenLabel · ${primarySchedule.doseNumber}/${totalDoses}포"
                    }
                }
                DoseCardStatus.ACTIVE -> {
                    if (distinctRxCount > 1) {
                        "$slotTimeLabel · $mealRelation · 총 ${slot.drugs.size}종"
                    } else {
                        "$slotTimeLabel · $mealRelation · 남은 약 ${remainingAtSlot}포 / ${totalDoses}포"
                    }
                }
                DoseCardStatus.UPCOMING -> {
                    if (distinctRxCount > 1) {
                        "$slotTimeLabel · $mealRelation · 총 ${slot.drugs.size}종"
                    } else {
                        "$slotTimeLabel · $mealRelation · ${primarySchedule.doseNumber}/${totalDoses}포"
                    }
                }
            }

            val ctaLabel = when (status) {
                DoseCardStatus.PAST -> "복용 완료 ✓"
                DoseCardStatus.ACTIVE -> "방금 1포 먹었어요 ✓"
                DoseCardStatus.UPCOMING -> "다음 복용 시간에 알림이 울려요"
            }

            HomeDoseCard(
                id = "slot-${slot.scheduledEpochMinute}",
                status = status,
                title = title,
                subtitle = subtitle,
                drugs = slot.drugs.map { HomeDrugItem(name = it.name, pillImageUrl = it.pillImageUrl) },
                ctaLabel = ctaLabel,
                remainingDoses = remainingAtSlot,
                totalDoses = totalDoses,
                scheduledEpochMinute = slot.scheduledEpochMinute,
            )
        }
    }
}

private val BACKFILL_DOSAGE_REGEX = Regex(
    "\\d+(\\.\\d+)?\\s*(mg|mcg|g|ml|iu|밀리그램|밀리그람|그램|밀리리터|정|캡슐|포|회)(\\s*/\\s*\\d*(\\.\\d+)?\\s*(mg|mcg|g|ml|iu|밀리그램|밀리그람|그램|밀리리터|정|캡슐|포))?",
    RegexOption.IGNORE_CASE,
)
private val BACKFILL_FORM_SUFFIX_REGEX = Regex("(이알서방정|서방정|장용정|연질캡슐|경질캡슐|캡슐|과립|현탁액|시럽|산|정)$")
private val BACKFILL_NON_ALNUM_REGEX = Regex("[^가-힣a-zA-Z0-9]")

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
    bannerSlot: @Composable (Modifier) -> Unit = {},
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
                    focusTargetCardId = state.focusTargetCardId,
                    hasMoreOlder = state.hasMoreOlder,
                    hasMoreNewer = state.hasMoreNewer,
                    isLoadingOlder = state.isLoadingOlder,
                    isLoadingNewer = state.isLoadingNewer,
                    shiftNotice = state.lastShiftNotice,
                    onTakeCard = { cardId -> onIntent(HomeIntent.TakeDoseCard(cardId)) },
                    onLoadOlder = { onIntent(HomeIntent.LoadOlderPage) },
                    onLoadNewer = { onIntent(HomeIntent.LoadNewerPage) },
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

        // Custom Native Advanced Ad Slot (Home only — collapses cleanly when unloaded; omitted on Camera & DUR Result)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(YakColors.CanvasBg)
                .padding(horizontal = 24.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            bannerSlot(Modifier.fillMaxWidth())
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
    focusTargetCardId: String?,
    hasMoreOlder: Boolean,
    hasMoreNewer: Boolean,
    isLoadingOlder: Boolean,
    isLoadingNewer: Boolean,
    shiftNotice: String?,
    onTakeCard: (String) -> Unit,
    onLoadOlder: () -> Unit,
    onLoadNewer: () -> Unit,
) {
    val safeInitial = defaultCardIndex.coerceIn(0, (cards.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { cards.size })

    // Snap ONLY when focusTargetCardId changes (initial load or ACTIVE advancing after taking a dose),
    // never when older/newer pages expand cards.size.
    LaunchedEffect(focusTargetCardId) {
        val targetId = focusTargetCardId ?: return@LaunchedEffect
        val targetIdx = cards.indexOfFirst { it.id == targetId }
        if (targetIdx >= 0 && pagerState.currentPage != targetIdx) {
            pagerState.animateScrollToPage(targetIdx)
        }
    }

    val currentHasMoreOlder by rememberUpdatedState(hasMoreOlder)
    val currentHasMoreNewer by rememberUpdatedState(hasMoreNewer)
    val currentIsLoadingOlder by rememberUpdatedState(isLoadingOlder)
    val currentIsLoadingNewer by rememberUpdatedState(isLoadingNewer)
    val currentOnLoadOlder by rememberUpdatedState(onLoadOlder)
    val currentOnLoadNewer by rememberUpdatedState(onLoadNewer)

    // Bidirectional 20-card prefetch when nearing either end of the loaded window
    LaunchedEffect(pagerState, focusTargetCardId) {
        snapshotFlow { pagerState.currentPage to pagerState.pageCount }
            .distinctUntilChanged()
            .collect { (page, count) ->
                if (count == 0) return@collect
                if (currentHasMoreOlder && !currentIsLoadingOlder && page <= TIMELINE_PREFETCH_THRESHOLD) {
                    currentOnLoadOlder()
                }
                if (currentHasMoreNewer && !currentIsLoadingNewer && page >= count - 1 - TIMELINE_PREFETCH_THRESHOLD) {
                    currentOnLoadNewer()
                }
            }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 24.dp),
            pageSpacing = 12.dp,
            verticalAlignment = Alignment.Top,
            key = { index -> cards.getOrNull(index)?.id ?: "idx-$index" },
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

        if (isLoadingOlder || isLoadingNewer) {
            Text(
                text = if (isLoadingOlder) "이전 복약 기록 불러오는 중..." else "다음 복약 일정 불러오는 중...",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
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
                        contentDescription = drug.name,
                        drugName = drug.name,
                        tint = iconTint,
                        containerColor = iconBoxBg,
                        modifier = Modifier.size(48.dp),
                        cornerRadius = 10.dp,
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
