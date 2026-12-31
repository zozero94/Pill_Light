package zero.pilllight.feature.mybags

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.isActive
import zero.pilllight.core.designsystem.YakAnimatedBottomSheet
import zero.pilllight.core.designsystem.YakBottomNavBar
import zero.pilllight.core.designsystem.YakCloseIconButton
import zero.pilllight.core.designsystem.YakCollapsingTopBarContainer
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakEmptyCardAction
import zero.pilllight.core.designsystem.YakEmptyStateCard
import zero.pilllight.core.designsystem.YakMainTab
import zero.pilllight.core.designsystem.YakMainTopBar
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.designsystem.yakTopSystemBarInsets

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MyBagsScreen(
    state: MyBagsUiState,
    onIntent: (MyBagsIntent) -> Unit,
    modifier: Modifier = Modifier,
    bannerSlot: (@Composable (Modifier) -> Unit)? = null,
) {
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val cardBoundsMap = remember { mutableMapOf<String, CardVerticalBounds>() }
    val activeDragOffsetYState = remember { mutableFloatStateOf(0f) }
    var activeDragStartBounds by remember { mutableStateOf<CardVerticalBounds?>(null) }
    var dragAutoScrollAccumulatedPx by remember { mutableFloatStateOf(0f) }
    var scrollViewportHeightPx by remember { mutableFloatStateOf(0f) }
    var cardsColumnTopInScrollPx by remember { mutableFloatStateOf(0f) }

    val visibleCards = remember(state.selectedFilter, state.activeCards, state.completedCards) {
        state.visibleCards
    }
    val showEmptyState = visibleCards.isEmpty()
    val showDragHint = !state.isCompletedTab && visibleCards.size >= 2 && !state.dragHintDismissed

    val currentStartBounds by rememberUpdatedState(activeDragStartBounds)
    val currentVisibleCardsForScroll by rememberUpdatedState(visibleCards)
    val currentTopInsets by rememberUpdatedState(yakTopSystemBarInsets())
    val isAnySheetOpen = state.isAnySheetOpen
    val draggingState = state.dragState as? CardDragState.Dragging

    LaunchedEffect(state.selectedFilter) {
        scrollState.scrollTo(0)
    }

    LaunchedEffect(draggingState?.draggedCardGroupId) {
        val draggedId = draggingState?.draggedCardGroupId ?: return@LaunchedEffect
        val edgeZonePx = with(density) { 80.dp.toPx() }
        val maxStepPer60HzFramePx = with(density) { 12.dp.toPx() }
        var lastFrameNanos = 0L
        while (isActive) {
            val frameNanos = withFrameNanos { it }
            val dtScale = if (lastFrameNanos == 0L) {
                1f
            } else {
                ((frameNanos - lastFrameNanos) / 16_666_667f).coerceIn(0.25f, 3f)
            }
            lastFrameNanos = frameNanos
            val liveBounds = cardBoundsMap[draggedId.value] ?: currentStartBounds ?: continue
            val effectiveDelta = activeDragOffsetYState.floatValue + dragAutoScrollAccumulatedPx
            val cardTopInViewport = cardsColumnTopInScrollPx + liveBounds.topPx + effectiveDelta - scrollState.value
            val cardBottomInViewport = cardTopInViewport + liveBounds.heightPx
            val scrollDelta = computeDragAutoScrollDeltaPx(
                cardTopInViewportPx = cardTopInViewport,
                cardBottomInViewportPx = cardBottomInViewport,
                viewportHeightPx = scrollViewportHeightPx,
                edgeZonePx = edgeZonePx,
                maxStepPx = maxStepPer60HzFramePx * dtScale,
                canScrollBackward = scrollState.canScrollBackward,
                canScrollForward = scrollState.canScrollForward,
                topInsetPx = currentTopInsets.getTop(density).toFloat(),
            )
            if (scrollDelta != 0f) {
                val consumed = scrollState.scrollBy(scrollDelta)
                if (consumed != 0f) {
                    dragAutoScrollAccumulatedPx += consumed
                    val updatedDelta = activeDragOffsetYState.floatValue + dragAutoScrollAccumulatedPx
                    val orderedBounds = currentVisibleCardsForScroll.mapNotNull {
                        cardBoundsMap[it.cardGroupId.value]
                    }
                    val dragTop = liveBounds.topPx + updatedDelta
                    val target = resolveMyBagDragTarget(
                        draggedCardGroupId = draggedId,
                        dragTopPx = dragTop,
                        dragBottomPx = dragTop + liveBounds.heightPx,
                        orderedBounds = orderedBounds,
                    )
                    onIntent(MyBagsIntent.UpdateDragTarget(target))
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(YakColors.CanvasBg)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .navigationBarsPadding()
                .then(
                    if (isAnySheetOpen) {
                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    } else {
                        Modifier
                    },
                ),
        ) {
            YakCollapsingTopBarContainer(
                scrollState = scrollState,
                resetKey = state.selectedFilter to showEmptyState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                topBar = {
                    YakMainTopBar(
                        onOpenSettings = { onIntent(MyBagsIntent.OpenSettings) },
                        settingsTestTag = YakTestTags.MY_BAGS_SETTINGS_BTN,
                    ) {
                        val plusColor = YakColors.TextPrimary
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { onIntent(MyBagsIntent.OpenQuickAdd) }
                                .semantics { contentDescription = "약 추가" }
                                .testTag(YakTestTags.MY_BAGS_ADD_SUPPLEMENT_TOP_BTN),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.size(16.dp)) {
                                val stroke = 2.dp.toPx()
                                drawLine(
                                    color = plusColor,
                                    start = Offset(size.width / 2f, 0f),
                                    end = Offset(size.width / 2f, size.height),
                                    strokeWidth = stroke,
                                    cap = StrokeCap.Round,
                                )
                                drawLine(
                                    color = plusColor,
                                    start = Offset(0f, size.height / 2f),
                                    end = Offset(size.width, size.height / 2f),
                                    strokeWidth = stroke,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                    }
                },
            ) { topBarPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { scrollViewportHeightPx = it.height.toFloat() },
                ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(start = 20.dp, end = 20.dp, top = topBarPadding + 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                // Page Title & Summary
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "내 약봉투",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.5).sp,
                        color = YakColors.TextPrimary,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = state.summaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.TextSecondary,
                    )
                }

                // Horizontal Filter Chips: [+] [전체] [User Folders...] [복용 완료]
                FilterChipsRow(
                    selectedFilter = state.selectedFilter,
                    folders = state.folders,
                    onClickAddFolder = { onIntent(MyBagsIntent.OpenCreateFolderSheet) },
                    onSelectFilter = { onIntent(MyBagsIntent.SelectFilter(it)) },
                    onLongPressFolder = { onIntent(MyBagsIntent.OpenFolderManageSheet(it)) },
                )

                // Feedback banner (merge / unmerge / PRN taken / folder created)
                AnimatedVisibility(
                    visible = !state.feedbackBanner.isNullOrBlank(),
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    state.feedbackBanner?.let { msg ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(YakColors.TrafficHousing)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = "안내 닫기",
                                ) { onIntent(MyBagsIntent.DismissFeedbackBanner) }
                                .semantics { liveRegion = LiveRegionMode.Polite }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag(YakTestTags.MY_BAGS_FEEDBACK_BANNER),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = msg,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "닫기",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.DotGreen,
                            )
                        }
                    }
                }

                // 1-Line Drag Hint Banner (when >= 2 active cards before first merge/dismiss)
                AnimatedVisibility(
                    visible = showDragHint,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(YakColors.SafeGreenTint)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag(YakTestTags.MY_BAGS_DRAG_HINT_BANNER),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "💡 카드를 길게 끌어 순서를 바꾸거나, 1/3 이상 포개면 합쳐져요",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 1.4.em,
                            color = YakColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        YakCloseIconButton(
                            onClick = { onIntent(MyBagsIntent.DismissDragHint) },
                            tint = YakColors.TextSecondary,
                            buttonSize = 48.dp,
                            iconSize = 15.dp,
                            contentDescription = "안내 닫기",
                            modifier = Modifier.testTag(YakTestTags.MY_BAGS_DRAG_HINT_CLOSE_BTN),
                        )
                    }
                }

                if (showEmptyState) {
                    MyBagsEmptyCard(
                        selectedFilter = state.selectedFilter,
                        onOpenCamera = { onIntent(MyBagsIntent.OpenCamera) },
                        onOpenQuickAdd = { onIntent(MyBagsIntent.OpenQuickAdd) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    )
                } else {
                    val currentVisibleCards by rememberUpdatedState(visibleCards)
                    val currentIsCompletedTab by rememberUpdatedState(state.isCompletedTab)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (draggingState != null) 1f else 0f)
                            .onGloballyPositioned { coords ->
                                cardsColumnTopInScrollPx = coords.positionInParent().y
                            },
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        var nonDraggedIndex = 0
                        val activeHover = draggingState?.hover
                        val mergeHover = activeHover as? DragHoverState.MergeTarget
                        val reorderHover = activeHover as? DragHoverState.ReorderAt
                        visibleCards.forEach { card ->
                            val isDragged = draggingState?.draggedCardGroupId == card.cardGroupId
                            val currentNonDraggedIndex = if (isDragged) -1 else nonDraggedIndex++
                            val isMergeHover = mergeHover?.targetCardGroupId == card.cardGroupId
                            val mergeBlockReason = if (isMergeHover) mergeHover.blockReason else null
                            val isMergeBlocked = mergeBlockReason != null
                            val showInsertionLineAbove = !isDragged &&
                                reorderHover?.insertIndex == currentNonDraggedIndex

                            if (showInsertionLineAbove) {
                                ReorderInsertionDivider()
                            }

                            key(card.cardGroupId.value) {
                            val dragScale by animateFloatAsState(
                                targetValue = when {
                                    isDragged -> 1.03f
                                    isMergeHover && !isMergeBlocked -> 1.015f
                                    else -> 1f
                                },
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                label = "bag_card_scale",
                            )
                            val animatedBorderColor by animateColorAsState(
                                targetValue = when {
                                    isMergeBlocked -> YakColors.DangerRed
                                    isMergeHover -> YakColors.SafeGreen
                                    isDragged -> YakColors.SafeGreen
                                    else -> YakColors.BorderSubtle
                                },
                                animationSpec = tween(durationMillis = 180),
                                label = "bag_card_border",
                            )
                            val animatedBorderWidth by animateDpAsState(
                                targetValue = if (isMergeHover || isDragged) 2.5.dp else 1.dp,
                                animationSpec = tween(durationMillis = 180),
                                label = "bag_card_border_w",
                            )
                            val shakeOffsetX by animateFloatAsState(
                                targetValue = if (isMergeBlocked) 8f else 0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioHighBouncy,
                                    stiffness = Spring.StiffnessHigh,
                                ),
                                label = "bag_card_shake",
                            )

                            MyBagCardItem(
                                card = card,
                                isExpanded = card.bagDetailTarget in state.expandedCardTargets,
                                showDragHandle = !state.isCompletedTab,
                                isDragged = isDragged,
                                isMergeHover = isMergeHover,
                                mergeBlockReason = mergeBlockReason,
                                borderColor = animatedBorderColor,
                                borderWidth = animatedBorderWidth,
                                onCardClick = { onIntent(MyBagsIntent.OpenBagDetail(card.cardGroupId)) },
                                onToggleExpanded = {
                                    onIntent(MyBagsIntent.ToggleCardExpanded(card.bagDetailTarget))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(if (isDragged) 10f else 0f)
                                    .onGloballyPositioned { coords ->
                                        val top = coords.positionInParent().y
                                        val bottom = top + coords.size.height.toFloat()
                                        cardBoundsMap[card.cardGroupId.value] = CardVerticalBounds(
                                            cardGroupId = card.cardGroupId,
                                            topPx = top,
                                            bottomPx = bottom,
                                        )
                                    }
                                    .graphicsLayer {
                                        translationY = if (isDragged) {
                                            activeDragOffsetYState.floatValue + dragAutoScrollAccumulatedPx
                                        } else {
                                            0f
                                        }
                                        translationX = if (isMergeBlocked) shakeOffsetX else 0f
                                        scaleX = dragScale
                                        scaleY = dragScale
                                    }
                                    .then(
                                        if (isDragged) {
                                            Modifier.shadow(12.dp, RoundedCornerShape(20.dp))
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .pointerInput(card.cardGroupId.value, currentIsCompletedTab) {
                                        if (currentIsCompletedTab) return@pointerInput
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                activeDragOffsetYState.floatValue = 0f
                                                dragAutoScrollAccumulatedPx = 0f
                                                activeDragStartBounds = cardBoundsMap[card.cardGroupId.value]
                                                onIntent(MyBagsIntent.StartDrag(card.cardGroupId))
                                            },
                                            onDragEnd = {
                                                activeDragOffsetYState.floatValue = 0f
                                                dragAutoScrollAccumulatedPx = 0f
                                                activeDragStartBounds = null
                                                onIntent(MyBagsIntent.EndDragAndCommit)
                                            },
                                            onDragCancel = {
                                                activeDragOffsetYState.floatValue = 0f
                                                dragAutoScrollAccumulatedPx = 0f
                                                activeDragStartBounds = null
                                                onIntent(MyBagsIntent.CancelDrag)
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                activeDragOffsetYState.floatValue += dragAmount.y
                                                val effectiveDelta = activeDragOffsetYState.floatValue +
                                                    dragAutoScrollAccumulatedPx
                                                val orderedBounds = currentVisibleCards.mapNotNull {
                                                    cardBoundsMap[it.cardGroupId.value]
                                                }
                                                val liveBounds = cardBoundsMap[card.cardGroupId.value]
                                                    ?: activeDragStartBounds
                                                    ?: return@detectDragGesturesAfterLongPress
                                                val dragTopPx = liveBounds.topPx + effectiveDelta
                                                val target = resolveMyBagDragTarget(
                                                    draggedCardGroupId = card.cardGroupId,
                                                    dragTopPx = dragTopPx,
                                                    dragBottomPx = dragTopPx + liveBounds.heightPx,
                                                    orderedBounds = orderedBounds,
                                                )
                                                onIntent(MyBagsIntent.UpdateDragTarget(target))
                                            },
                                        )
                                    }
                                    .testTag("${YakTestTags.MY_BAGS_CARD_PREFIX}${card.cardGroupId}"),
                            )
                            }
                        }

                        if (reorderHover != null && reorderHover.insertIndex >= nonDraggedIndex) {
                            ReorderInsertionDivider()
                        }
                    }
                }
                }
                }
            }

            // Custom Native Advanced Ad Slot (pinned above BottomNavBar, matching HomeScreen)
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

            // Shared 3-tab BottomNavBar
            YakBottomNavBar(
                selectedTab = YakMainTab.MY_BAGS,
                onSelectTab = { tab ->
                    when (tab) {
                        YakMainTab.HOME -> onIntent(MyBagsIntent.NavigateHome)
                        YakMainTab.CAMERA -> onIntent(MyBagsIntent.OpenCamera)
                        YakMainTab.MY_BAGS -> Unit
                    }
                },
            )
        }

        val activeBottomSheet = state.sheetState.takeUnless { it is MyBagsSheetState.Hidden }
        YakAnimatedBottomSheet(
            sheetData = activeBottomSheet,
            onDismiss = {
                when (state.sheetState) {
                    is MyBagsSheetState.CreateFolder -> onIntent(MyBagsIntent.CloseCreateFolderSheet)
                    is MyBagsSheetState.FolderManage -> onIntent(MyBagsIntent.CloseFolderManageSheet)
                    MyBagsSheetState.Hidden -> Unit
                }
            },
            sheetModifierFor = { sheet ->
                if (sheet is MyBagsSheetState.CreateFolder) {
                    Modifier.testTag(YakTestTags.FOLDER_SHEET_CONTAINER)
                } else {
                    Modifier
                }
            },
            scrollableFor = { sheet -> sheet !is MyBagsSheetState.CreateFolder },
            contentSpacingFor = { sheet -> if (sheet is MyBagsSheetState.CreateFolder) 0.dp else 14.dp },
            verticalPaddingFor = { sheet -> if (sheet is MyBagsSheetState.CreateFolder) 14.dp else 18.dp },
        ) { sheet ->
            when (sheet) {
                is MyBagsSheetState.CreateFolder -> {
                    CreateFolderBottomSheetContent(
                        sheetState = sheet,
                        activeCards = state.activeCards,
                        onNameChanged = { onIntent(MyBagsIntent.UpdateFolderName(it)) },
                        onClearName = { onIntent(MyBagsIntent.ClearFolderName) },
                        onSelectRecommended = { onIntent(MyBagsIntent.SelectRecommendedFolderName(it)) },
                        onToggleCard = { onIntent(MyBagsIntent.ToggleFolderCardSelection(it)) },
                        onSubmit = { onIntent(MyBagsIntent.SubmitCreateFolder) },
                        onDismiss = { onIntent(MyBagsIntent.CloseCreateFolderSheet) },
                    )
                }

                is MyBagsSheetState.FolderManage -> {
                    FolderManageBottomSheetContent(
                        state = sheet,
                        onRenameInput = { onIntent(MyBagsIntent.UpdateManageFolderRename(it)) },
                        onSubmitRename = { onIntent(MyBagsIntent.SubmitRenameFolder) },
                        onDelete = { onIntent(MyBagsIntent.DeleteFolder(sheet.folder.id)) },
                        onDismiss = { onIntent(MyBagsIntent.CloseFolderManageSheet) },
                    )
                }

                MyBagsSheetState.Hidden -> Unit
            }
        }
    }
}

@Composable
private fun MyBagsEmptyCard(
    selectedFilter: BagFilterTab,
    onOpenCamera: () -> Unit,
    onOpenQuickAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (title, subtitle, showActions) = when (selectedFilter) {
        BagFilterTab.AllActive -> Triple(
            "아직 등록된 약봉투가 없어요",
            "처방받은 약봉투와 상비약 묶음을\n한곳에서 모아 알람으로 관리할 수 있어요",
            true,
        )

        is BagFilterTab.Folder -> Triple(
            "'${selectedFilter.name}' 폴더가 비어 있어요",
            "전체 탭에서 약 카드를 눌러 이 폴더로 옮기거나\n새 약을 바로 추가할 수 있어요",
            true,
        )

        BagFilterTab.Completed -> Triple(
            "아직 복용 완료된 약이 없어요",
            "끝까지 다 먹은 처방약 봉투가\n이곳에 자동으로 정리돼요",
            false,
        )
    }

    YakEmptyStateCard(
        title = title,
        subtitle = subtitle,
        modifier = modifier,
        primaryAction = if (showActions) {
            YakEmptyCardAction(
                label = "약봉투 촬영하기",
                onClick = onOpenCamera,
                testTag = YakTestTags.MY_BAGS_EMPTY_SCAN_BTN,
                showCameraIcon = true,
            )
        } else {
            null
        },
        secondaryAction = if (showActions) {
            YakEmptyCardAction(
                label = "+ 약 추가하기",
                onClick = onOpenQuickAdd,
                testTag = YakTestTags.MY_BAGS_EMPTY_QUICK_ADD_BTN,
            )
        } else {
            null
        },
    )
}
