package zero.pilllight.feature.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import zero.pilllight.core.designsystem.LocalYakColors
import zero.pilllight.core.designsystem.PillThumbnail
import zero.pilllight.core.designsystem.YakCheckBadgeIcon
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.domain.usecase.visibleCollapsedItems

@Composable
internal fun DoseCardsPager(
    cards: List<HomeDoseCard>,
    defaultCardIndex: Int,
    focusTargetCardId: DoseCardId?,
    focusRequestSeq: Long,
    hasMoreOlder: Boolean,
    hasMoreNewer: Boolean,
    isLoadingOlder: Boolean,
    isLoadingNewer: Boolean,
    isSubmittingDose: Boolean,
    doseActionNotice: DoseActionNotice,
    onTakeCard: (DoseCardId) -> Unit,
    onUndoCard: (DoseCardId) -> Unit,
    onOpenBagDetail: (BagDetailTarget) -> Unit,
    expandedCardIds: Set<DoseCardId>,
    expandedBagGroupIdsByCard: Map<DoseCardId, Set<String>>,
    onToggleCardExpanded: (DoseCardId) -> Unit,
    onToggleBagGroupExpanded: (DoseCardId, String) -> Unit,
    onCardSettled: (DoseCardId) -> Unit,
    onLoadOlder: () -> Unit,
    onLoadNewer: () -> Unit,
) {
    val safeInitial = defaultCardIndex.coerceIn(0, (cards.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { cards.size })
    var isProgrammaticScroll by remember { mutableStateOf(false) }

    val currentHasMoreOlder by rememberUpdatedState(hasMoreOlder)
    val currentHasMoreNewer by rememberUpdatedState(hasMoreNewer)
    val currentIsLoadingOlder by rememberUpdatedState(isLoadingOlder)
    val currentIsLoadingNewer by rememberUpdatedState(isLoadingNewer)
    val currentOnLoadOlder by rememberUpdatedState(onLoadOlder)
    val currentOnLoadNewer by rememberUpdatedState(onLoadNewer)
    val currentCards by rememberUpdatedState(cards)
    val currentOnCardSettled by rememberUpdatedState(onCardSettled)

    // Snap when focusTargetCardId or explicit focusRequestSeq changes (initial load, ACTIVE advancing, or calendar day tap).
    // After animation finishes or is interrupted by user touch, reconcile with the actual settled card.
    LaunchedEffect(focusTargetCardId, focusRequestSeq) {
        val targetId = focusTargetCardId ?: return@LaunchedEffect
        val targetIdx = currentCards.indexOfFirst { it.id == targetId }
        if (targetIdx >= 0 && pagerState.currentPage != targetIdx) {
            isProgrammaticScroll = true
            try {
                pagerState.animateScrollToPage(targetIdx)
            } finally {
                isProgrammaticScroll = false
                currentCards.getOrNull(pagerState.settledPage)?.let { settledCard ->
                    if (settledCard.id != targetId) {
                        currentOnCardSettled(settledCard.id)
                    }
                }
            }
        }
    }

    // Sync settled pager card back to weekly calendar by card ID (handles prepend & window shrink cleanly)
    LaunchedEffect(pagerState) {
        snapshotFlow {
            val settled = pagerState.settledPage
            settled to currentCards.getOrNull(settled)?.id
        }
            .distinctUntilChanged()
            .drop(1)
            .collect { (_, cardId) ->
                if (!isProgrammaticScroll && cardId != null) {
                    currentOnCardSettled(cardId)
                }
            }
    }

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
            contentPadding = PaddingValues(horizontal = 20.dp),
            pageSpacing = 12.dp,
            verticalAlignment = Alignment.Top,
            key = { index -> cards.getOrNull(index)?.id?.value ?: "idx-$index" },
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val card = cards.getOrNull(page) ?: return@HorizontalPager
            val cardNotice = when (doseActionNotice) {
                DoseActionNotice.None -> null
                is DoseActionNotice.ShiftedNextAlarm ->
                    doseActionNotice.message.takeIf { card.status == DoseCardStatus.ACTIVE }
                is DoseActionNotice.DoseUndone ->
                    doseActionNotice.message.takeIf { card.id == doseActionNotice.cardId && card.status != DoseCardStatus.PAST }
            }
            val isCurrentSettledPage = page == pagerState.settledPage
            DoseSchedulePagerCard(
                card = card,
                isDrugsExpanded = isCurrentSettledPage && (card.id in expandedCardIds),
                expandedBagGroupIds = if (isCurrentSettledPage && card.isMultiBagSlot) {
                    expandedBagGroupIdsByCard[card.id].orEmpty()
                } else {
                    emptySet()
                },
                isSubmittingDose = isSubmittingDose,
                actionNotice = cardNotice,
                onTakeClick = { onTakeCard(card.id) },
                onUndoClick = { onUndoCard(card.id) },
                onOpenBagDetail = onOpenBagDetail,
                onToggleCardExpanded = { onToggleCardExpanded(card.id) },
                onToggleBagGroupExpanded = { groupId -> onToggleBagGroupExpanded(card.id, groupId) },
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
    isDrugsExpanded: Boolean,
    expandedBagGroupIds: Set<String>,
    isSubmittingDose: Boolean,
    actionNotice: String?,
    onTakeClick: () -> Unit,
    onUndoClick: () -> Unit,
    onOpenBagDetail: (BagDetailTarget) -> Unit,
    onToggleCardExpanded: () -> Unit,
    onToggleBagGroupExpanded: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPast = card.status == DoseCardStatus.PAST
    val isActiveActionable = card.status == DoseCardStatus.ACTIVE && card.remainingDoses > 0

    // Left (past) card uses dimmed gray surface with WCAG AA readable text (no double alpha dimming);
    // Center (active) and Right (upcoming) cards share crisp active styling.
    val cardSurface = if (isPast) YakColors.PastCardSurface else YakColors.CardWhite
    val titleColor = if (isPast) YakColors.TextSecondary else YakColors.TextPrimary
    val subColor = YakColors.TextSecondary
    val rowBg = if (isPast) YakColors.PastIconBoxBg else YakColors.CardInnerRowBg
    val iconBoxBg = if (isPast) YakColors.CardWhite else YakColors.SafeGreenTintSoft
    val drugTextColor = if (isPast) YakColors.TextSecondary else YakColors.TextPrimary
    val hiddenCount = hiddenDrugCountForHomeCard(card.drugs.size)
    val visibleDrugs = remember(card.drugs, isDrugsExpanded) {
        visibleDrugsForHomeCard(card.drugs, isDrugsExpanded)
    }
    val hasDistinctDrugTargets = remember(card.drugs, card.bagDetailTarget) {
        card.drugs.any { it.bagDetailTarget != null && it.bagDetailTarget != card.bagDetailTarget }
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(cardSurface)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .testTag("${YakTestTags.HOME_DOSE_CARD_PREFIX}${card.id}")
            .then(
                if (!card.isMultiBagSlot && card.bagDetailTarget != null) {
                    Modifier.clickable(
                        role = Role.Button,
                        onClickLabel = "약봉투 상세 보기",
                    ) {
                        onOpenBagDetail(card.bagDetailTarget)
                    }
                } else {
                    Modifier
                },
            )
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Header
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (card.bagTitle.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (isPast) YakColors.PastIconBoxBg else YakColors.SafeGreenTint)
                            .semantics(mergeDescendants = true) {
                                contentDescription = "약봉투: ${card.bagTitle}"
                            }
                            .testTag("${YakTestTags.HOME_DOSE_BAG_TITLE_PREFIX}${card.id}")
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = card.bagTitle,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isPast) YakColors.TextSecondary else YakColors.OnSafeGreenTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (card.isMultiBagSlot) {
                        Box(
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (isPast) YakColors.PastIconBoxBg else YakColors.SoftSurfaceChip)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "${card.bagGroups.size}개 봉투",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextSecondary,
                            )
                        }
                    } else if (card.bagDetailTarget != null) {
                        Text(
                            text = "상세 ›",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isPast) YakColors.TextSecondary else YakColors.TextMuted,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .clearAndSetSemantics {},
                        )
                    }
                }
            }
            Text(
                text = card.title.removeSuffix(" ✓"),
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 1.32.em,
                letterSpacing = (-0.4).sp,
                color = titleColor,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = card.subtitle,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 1.42.em,
                color = subColor,
                modifier = if (card.status == DoseCardStatus.ACTIVE) {
                    Modifier
                        .semantics(mergeDescendants = true) {}
                        .testTag(YakTestTags.HOME_REMAINING_TEXT)
                } else {
                    Modifier
                },
            )
        }

        // 2. Primary CTA above drug list so thumb position never shifts regardless of drug count
        if (isActiveActionable) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures {} },
            ) {
                Button(
                    onClick = onTakeClick,
                    enabled = !isSubmittingDose,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag(YakTestTags.HOME_TAKE_NOW_BTN),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = YakColors.SafeGreenDark,
                        contentColor = Color.White,
                    ),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        YakCheckBadgeIcon(
                            size = 20.dp,
                            containerColor = Color.White.copy(alpha = 0.22f),
                            checkmarkColor = Color.White,
                            strokeWidth = 1.9.dp,
                        )
                        Text(
                            text = card.ctaLabel.removeSuffix(" ✓"),
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 1.32.em,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else if (isPast) {
            val undoBorderColor = if (LocalYakColors.current.isDark) {
                YakColors.OnSafeGreenTint.copy(alpha = 0.45f)
            } else {
                YakColors.SafeGreen.copy(alpha = 0.40f)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures {} },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .alpha(if (!isSubmittingDose) 1f else 0.45f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(YakColors.CardWhite)
                        .border(1.dp, undoBorderColor, RoundedCornerShape(14.dp))
                        .clickable(
                            enabled = !isSubmittingDose,
                            role = Role.Button,
                            onClickLabel = "복용 완료 취소",
                            onClick = onUndoClick,
                        )
                        .testTag("${YakTestTags.HOME_UNDO_DOSE_BTN_PREFIX}${card.id}")
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        YakCheckBadgeIcon(
                            size = 20.dp,
                            containerColor = YakColors.SafeGreenTint,
                            checkmarkColor = YakColors.OnSafeGreenTint,
                            strokeWidth = 1.9.dp,
                        )
                        Text(
                            text = card.ctaLabel.removeSuffix(" ✓"),
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(YakColors.SoftSurfaceChip)
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(14.dp))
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

        actionNotice?.let { notice ->
            Text(
                text = notice,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 1.4.em,
                color = YakColors.OnSafeGreenTint,
                modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            )
        }

        // 3. Divider + Multi-bag Summary Rows (Option 2) or Compact Drug List
        if (card.isMultiBagSlot) {
            val hiddenBagCount = hiddenDrugCountForHomeCard(card.bagGroups.size)
            val visibleBagGroups = remember(card.bagGroups, isDrugsExpanded) {
                visibleCollapsedItems(card.bagGroups, isDrugsExpanded, HOME_COLLAPSED_DRUG_LIMIT)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(YakColors.DividerSubtle),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (hiddenBagCount > 0) Modifier.animateContentSize() else Modifier),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                visibleBagGroups.forEachIndexed { groupIdx, group ->
                    val isBagExpanded = group.id in expandedBagGroupIds
                    val showSummaryLine = group.drugs.size > 1 ||
                        (group.summaryLine.isNotBlank() && group.summaryLine != group.title)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(rowBg)
                            .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(12.dp))
                            .animateContentSize(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("${YakTestTags.HOME_DOSE_BAG_GROUP_PREFIX}${card.id}_$groupIdx")
                                .let { base ->
                                    if (group.bagDetailTarget != null) {
                                        base.clickable(
                                            role = Role.Button,
                                            onClickLabel = "${group.title} 상세 보기",
                                        ) {
                                            onOpenBagDetail(group.bagDetailTarget)
                                        }
                                    } else {
                                        base.semantics(mergeDescendants = true) {}
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PillThumbnail(
                                imageUrl = group.primaryThumbnailUrl,
                                contentDescription = group.title,
                                drugName = group.drugs.firstOrNull()?.name ?: group.title,
                                containerColor = iconBoxBg,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clearAndSetSemantics {},
                                cornerRadius = 8.dp,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = group.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 1.32.em,
                                    color = drugTextColor,
                                    maxLines = if (showSummaryLine) 1 else 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (showSummaryLine) {
                                    Text(
                                        text = group.summaryLine,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = subColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (group.bagDetailTarget != null) {
                                Text(
                                    text = "상세 ›",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isPast) YakColors.TextSecondary else YakColors.TextMuted,
                                    modifier = Modifier.clearAndSetSemantics {},
                                )
                            }
                        }

                        if (group.drugs.size > 1) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(YakColors.DividerSubtle),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("${YakTestTags.HOME_EXPAND_BAG_GROUP_BTN_PREFIX}${card.id}_$groupIdx")
                                    .clickable(role = Role.Button) {
                                        onToggleBagGroupExpanded(group.id)
                                    }
                                    .clearAndSetSemantics {
                                        role = Role.Button
                                        stateDescription = if (isBagExpanded) "펼쳐짐" else "접힘"
                                        contentDescription = if (isBagExpanded) {
                                            "${group.title} 약 목록 접기"
                                        } else {
                                            "${group.title} ${group.drugs.size}종 모두 보기"
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text(
                                    text = if (isBagExpanded) "약 목록 접기 ▴" else "${group.drugs.size}종 모두 보기 ▾",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isPast) YakColors.TextSecondary else YakColors.OnSafeGreenTint,
                                )
                            }
                            if (isBagExpanded) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
                                ) {
                                    group.drugs.forEach { drug ->
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isPast) YakColors.TextMuted else YakColors.SafeGreen),
                                            )
                                            Text(
                                                text = drug.name,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                lineHeight = 1.35.em,
                                                color = drugTextColor,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (hiddenBagCount > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isPast) YakColors.PastIconBoxBg else YakColors.SafeGreenTint)
                            .testTag("${YakTestTags.HOME_EXPAND_DRUGS_BTN_PREFIX}${card.id}")
                            .clickable(role = Role.Button, onClick = onToggleCardExpanded)
                            .clearAndSetSemantics {
                                role = Role.Button
                                stateDescription = if (isDrugsExpanded) "펼쳐짐" else "접힘"
                                contentDescription = if (isDrugsExpanded) {
                                    "약봉투 목록 접기"
                                } else {
                                    "약봉투 ${hiddenBagCount}개 더 보기"
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isDrugsExpanded) "접기 ▴" else "+ ${hiddenBagCount}개 더 보기 ▾",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isPast) YakColors.TextSecondary else YakColors.OnSafeGreenTint,
                        )
                    }
                }
            }
        } else if (card.drugs.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(YakColors.DividerSubtle),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (hiddenCount > 0) Modifier.animateContentSize() else Modifier),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hiddenCount > 0) {
                    Text(
                        text = "이번에 드실 약 ${card.drugs.size}종",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.TextSecondary,
                    )
                }

                visibleDrugs.forEachIndexed { drugIdx, drug ->
                    val rowTarget = drug.bagDetailTarget
                    val rowModifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(rowBg)
                        .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(12.dp))
                        .testTag("${YakTestTags.HOME_DOSE_DRUG_ROW_PREFIX}${card.id}_$drugIdx")
                        .let { base ->
                            if (hasDistinctDrugTargets && rowTarget != null) {
                                base.clickable(role = Role.Button) { onOpenBagDetail(rowTarget) }
                            } else {
                                base.semantics(mergeDescendants = true) {}
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                    Row(
                        modifier = rowModifier,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PillThumbnail(
                            imageUrl = drug.pillImageUrl,
                            contentDescription = drug.name,
                            drugName = drug.name,
                            containerColor = iconBoxBg,
                            modifier = Modifier
                                .size(36.dp)
                                .clearAndSetSemantics {},
                            cornerRadius = 8.dp,
                        )
                        Text(
                            text = drug.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 1.35.em,
                            color = drugTextColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (hiddenCount > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isPast) YakColors.PastIconBoxBg else YakColors.SafeGreenTint)
                            .testTag("${YakTestTags.HOME_EXPAND_DRUGS_BTN_PREFIX}${card.id}")
                            .clickable(role = Role.Button, onClick = onToggleCardExpanded)
                            .clearAndSetSemantics {
                                role = Role.Button
                                stateDescription = if (isDrugsExpanded) "펼쳐짐" else "접힘"
                                contentDescription = if (isDrugsExpanded) {
                                    "약 목록 접기"
                                } else {
                                    "약 ${hiddenCount}종 더 보기"
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isDrugsExpanded) "접기 ▴" else "+ ${hiddenCount}종 더 보기 ▾",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isPast) YakColors.TextSecondary else YakColors.OnSafeGreenTint,
                        )
                    }
                }
            }
        }
    }
}
