package zero.friends.pilllight.feature.mybags

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.isActive
import zero.friends.pilllight.core.designsystem.PillThumbnail
import zero.friends.pilllight.core.designsystem.YakAnimatedBottomSheet
import zero.friends.pilllight.core.designsystem.YakBottomNavBar
import zero.friends.pilllight.core.designsystem.YakCheckIcon
import zero.friends.pilllight.core.designsystem.YakCloseIconButton
import zero.friends.pilllight.core.designsystem.YakCollapsingTopBarContainer
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakEmptyCardAction
import zero.friends.pilllight.core.designsystem.YakEmptyStateCard
import zero.friends.pilllight.core.designsystem.YakInputClearButton
import zero.friends.pilllight.core.designsystem.YakMainTab
import zero.friends.pilllight.core.designsystem.YakMainTopBar
import zero.friends.pilllight.core.designsystem.YakPlusIcon
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.FolderId

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MyBagsScreen(
    state: MyBagsUiState,
    onIntent: (MyBagsIntent) -> Unit,
    modifier: Modifier = Modifier,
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
                            val isMergeBlocked = isMergeHover && mergeHover.isBlocked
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
                                showDragHandle = !state.isCompletedTab,
                                isDragged = isDragged,
                                isMergeHover = isMergeHover,
                                isMergeBlocked = isMergeBlocked,
                                borderColor = animatedBorderColor,
                                borderWidth = animatedBorderWidth,
                                onCardClick = { onIntent(MyBagsIntent.OpenCardActionSheet(card.cardGroupId)) },
                                onPrnTakeClick = { onIntent(MyBagsIntent.TakePrnDose(card.primaryPrescriptionId)) },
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

                Spacer(Modifier.height(16.dp))
                }
                }
            }

            // Shared 3-tab BottomNavBar (no ad banner on MyBags per AGENTS.md)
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
                    is MyBagsSheetState.CardQuickAction -> onIntent(MyBagsIntent.CloseCardActionSheet)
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

                is MyBagsSheetState.CardQuickAction -> {
                    val selectedCard = sheet.card
                    CardQuickActionSheetContent(
                        card = selectedCard,
                        folders = state.folders,
                        onUnmerge = { onIntent(MyBagsIntent.UnmergeCardGroup(selectedCard.cardGroupId)) },
                        onAssignFolder = { folderId ->
                            onIntent(MyBagsIntent.AssignCardToFolder(selectedCard.cardGroupId, folderId))
                        },
                        onComplete = { onIntent(MyBagsIntent.CompleteCardGroup(selectedCard.cardGroupId)) },
                        onDismiss = { onIntent(MyBagsIntent.CloseCardActionSheet) },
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FilterChipsRow(
    selectedFilter: BagFilterTab,
    folders: List<BagFolder>,
    onClickAddFolder: () -> Unit,
    onSelectFilter: (BagFilterTab) -> Unit,
    onLongPressFolder: (BagFolder) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Dashed green [+] button with >= 48dp touch target
        val addFolderBorderColor = YakColors.OnSafeGreenTint
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RoundedCornerShape(999.dp))
                .clickable(role = Role.Button, onClick = onClickAddFolder)
                .padding(vertical = 6.dp)
                .semantics { contentDescription = "새 폴더 추가" }
                .testTag(YakTestTags.MY_BAGS_ADD_FOLDER_BTN),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(YakColors.CardWhite)
                    .drawWithCache {
                        val strokePx = 1.5.dp.toPx()
                        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f)
                        val borderStroke = Stroke(width = strokePx, pathEffect = dash)
                        val topLeft = Offset(strokePx / 2f, strokePx / 2f)
                        val rectSize = Size(size.width - strokePx, size.height - strokePx)
                        val corner = CornerRadius(size.height / 2f, size.height / 2f)
                        onDrawBehind {
                            drawRoundRect(
                                color = addFolderBorderColor,
                                topLeft = topLeft,
                                size = rectSize,
                                cornerRadius = corner,
                                style = borderStroke,
                            )
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                YakPlusIcon(tint = YakColors.OnSafeGreenTint, modifier = Modifier.size(16.dp))
            }
        }

        // Fixed "전체" chip
        FilterPillChip(
            label = "전체",
            selected = selectedFilter is BagFilterTab.AllActive,
            onClick = { onSelectFilter(BagFilterTab.AllActive) },
            modifier = Modifier.testTag(YakTestTags.MY_BAGS_FILTER_ALL),
        )

        // User-created folders between "전체" and "복용 완료"
        folders.forEach { folder ->
            val isSelected = selectedFilter is BagFilterTab.Folder && selectedFilter.folderId == folder.id
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .combinedClickable(
                        role = Role.Tab,
                        onLongClickLabel = "폴더 관리 열기",
                        onClick = { onSelectFilter(BagFilterTab.Folder(folder.id, folder.name)) },
                        onLongClick = { onLongPressFolder(folder) },
                    )
                    .semantics { selected = isSelected }
                    .padding(vertical = 6.dp)
                    .testTag("${YakTestTags.MY_BAGS_FILTER_FOLDER_PREFIX}${folder.id}"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isSelected) YakColors.SafeGreen else YakColors.CardWhite)
                        .then(
                            if (isSelected) {
                                Modifier
                            } else {
                                Modifier.border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(999.dp))
                            },
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = folder.name,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isSelected) Color.White else YakColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }

        // Fixed "복용 완료" chip at rightmost
        FilterPillChip(
            label = "복용 완료",
            selected = selectedFilter is BagFilterTab.Completed,
            onClick = { onSelectFilter(BagFilterTab.Completed) },
            modifier = Modifier.testTag(YakTestTags.MY_BAGS_FILTER_COMPLETED),
        )
    }
}

@Composable
private fun FilterPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 36.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (selected) YakColors.SafeGreen else YakColors.CardWhite)
                .then(
                    if (selected) {
                        Modifier
                    } else {
                        Modifier.border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(999.dp))
                    },
                )
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) Color.White else YakColors.TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ReorderInsertionDivider() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(20f)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(YakColors.SafeGreenBright, CircleShape),
        )
        Box(
            Modifier
                .weight(1f)
                .height(3.dp)
                .background(YakColors.SafeGreenBright),
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(YakColors.SafeGreen)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Text(
                text = "여기에 놓기",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
        Box(
            Modifier
                .weight(1f)
                .height(3.dp)
                .background(YakColors.SafeGreenBright),
        )
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(YakColors.SafeGreenBright, CircleShape),
        )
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

@Composable
private fun MyBagCardItem(
    card: MyBagCardUi,
    showDragHandle: Boolean,
    isDragged: Boolean,
    isMergeHover: Boolean,
    isMergeBlocked: Boolean,
    borderColor: Color,
    borderWidth: Dp,
    onCardClick: () -> Unit,
    onPrnTakeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isDrugsExpanded by rememberSaveable(card.bagDetailTarget.storageKey) { mutableStateOf(false) }

    LaunchedEffect(isDragged) {
        if (isDragged && isDrugsExpanded) {
            isDrugsExpanded = false
        }
    }
    val effectiveExpanded = isDrugsExpanded && !isDragged

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(borderWidth, borderColor, RoundedCornerShape(20.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = "약봉투 상세 보기",
                onClick = onCardClick,
            ),
    ) {
        // Animated merge drop-zone strip when >= 1/3 overlapped
        AnimatedVisibility(
            visible = isMergeHover,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isMergeBlocked) YakColors.DangerRedTint else YakColors.SafeGreenTint)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = if (isMergeBlocked) {
                        "⛔ 병용금기 조합이라 합칠 수 없어요"
                    } else {
                        "➕ 놓으면 한 알람 묶음으로 합쳐져요"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isMergeBlocked) YakColors.OnDangerRedTint else YakColors.OnSafeGreenTint,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Card Header: drag handle + status/caution badge + "상세 ›"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    if (showDragHandle) {
                        DragHandleDotsIcon(
                            tint = YakColors.TextMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    when {
                        card.isCompleted -> {
                            StatusBadge(
                                text = "복용 완료 ✓",
                                background = YakColors.SoftSurfaceChip,
                                textColor = YakColors.TextSecondary,
                            )
                        }

                        card.cautionBadgeText != null -> {
                            StatusBadge(
                                text = "⚠ ${card.cautionBadgeText}",
                                background = YakColors.WarnYellowTint,
                                textColor = YakColors.OnWarnYellowTint,
                            )
                        }

                        card.isMerged -> {
                            StatusBadge(
                                text = "● 묶음 알람 · ${card.mergedBagCount}종 합침",
                                background = YakColors.SafeGreenTint,
                                textColor = YakColors.OnSafeGreenTint,
                            )
                        }

                        !card.alarmEnabled -> {
                            StatusBadge(
                                text = "🔕 알람 없음 · 필요시 복용",
                                background = YakColors.SoftSurfaceChip,
                                textColor = YakColors.TextSecondary,
                            )
                        }

                        card.folderName != null -> {
                            StatusBadge(
                                text = card.folderName,
                                background = YakColors.SoftSurfaceChip,
                                textColor = YakColors.TextSecondary,
                            )
                        }

                        else -> {
                            StatusBadge(
                                text = "복용 중",
                                background = YakColors.SafeGreenTint,
                                textColor = YakColors.OnSafeGreenTint,
                            )
                        }
                    }
                }

                Spacer(Modifier.width(8.dp))
                Text(
                    text = "상세 ›",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = YakColors.TextMuted,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }

            // Card Title + Alarm Chip
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = card.title,
                    fontSize = if (card.isMerged) 18.sp else 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = YakColors.TextPrimary,
                )

                card.alarmChipText?.let { alarmChip ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(YakColors.SafeGreenTint)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "⏰ $alarmChip",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.OnSafeGreenTint,
                            )
                        }
                        if (card.isMerged && card.mealRelation.isNotBlank()) {
                            Text(
                                text = "· ${card.mealRelation}",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = YakColors.TextSecondary,
                            )
                        }
                    }
                }
            }

            // Card Body: Bundled rows (max 3 + expand) vs Single/PRN (progress/PRN action + max 3 drugs + expand)
            if (card.isMerged) {
                val hiddenSubCount = hiddenItemCountForMyBagCard(card.subGroups.size)
                val visibleSubGroups = remember(card.subGroups, effectiveExpanded) {
                    visibleItemsForMyBagCard(card.subGroups, effectiveExpanded)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (hiddenSubCount > 0) Modifier.animateContentSize() else Modifier),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hiddenSubCount > 0) {
                        MyBagExpandHeaderRow(
                            countLabel = "묶인 약봉투 ${card.subGroups.size}개",
                            hiddenCount = hiddenSubCount,
                            unitSuffix = "개",
                            expanded = effectiveExpanded,
                            cardGroupId = card.cardGroupId,
                            onToggle = { isDrugsExpanded = !isDrugsExpanded },
                        )
                    }
                    visibleSubGroups.forEach { sub ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(YakColors.CardInnerRowBg)
                                .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                PillThumbnail(
                                    imageUrl = sub.thumbnailUrl,
                                    contentDescription = sub.label,
                                    drugName = sub.label,
                                    containerColor = YakColors.CardWhite,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(8.dp))
                                        .clearAndSetSemantics {},
                                    cornerRadius = 8.dp,
                                )
                                Text(
                                    text = sub.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YakColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = sub.remainingLabel,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.OnSafeGreenTint,
                            )
                        }
                    }
                }
            } else {
                // Secondary status / PRN take row
                if (!card.alarmEnabled && !card.isCompleted) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = card.lastTakenLabel ?: "아직 복용 기록 없음",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = YakColors.TextSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(YakColors.SafeGreenTint)
                                .clickable(role = Role.Button, onClick = onPrnTakeClick)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("${YakTestTags.MY_BAGS_PRN_TAKE_PREFIX}${card.primaryPrescriptionId}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "1회 먹음",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.OnSafeGreenTint,
                            )
                        }
                    }
                } else {
                    val progressLine = buildList {
                        card.doseProgressText?.takeIf { it.isNotBlank() }?.let(::add)
                        if (card.isCompleted) {
                            card.lastTakenLabel?.takeIf { it.isNotBlank() }?.let(::add)
                        } else if (card.mealRelation.isNotBlank()) {
                            add(card.mealRelation)
                        }
                    }.joinToString(" · ")
                    if (progressLine.isNotBlank()) {
                        Text(
                            text = progressLine,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = YakColors.TextSecondary,
                        )
                    }
                }

                // Divider + Compact Drug List (shows max 3 by default, expandable when >= 4)
                if (card.allDrugs.isNotEmpty()) {
                    val hiddenDrugCount = hiddenItemCountForMyBagCard(card.allDrugs.size)
                    val visibleDrugs = remember(card.allDrugs, effectiveExpanded) {
                        visibleItemsForMyBagCard(card.allDrugs, effectiveExpanded)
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
                            .then(if (hiddenDrugCount > 0) Modifier.animateContentSize() else Modifier),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (hiddenDrugCount > 0) {
                            MyBagExpandHeaderRow(
                                countLabel = "포함된 약 ${card.allDrugs.size}종",
                                hiddenCount = hiddenDrugCount,
                                unitSuffix = "종",
                                expanded = effectiveExpanded,
                                cardGroupId = card.cardGroupId,
                                onToggle = { isDrugsExpanded = !isDrugsExpanded },
                            )
                        }
                        visibleDrugs.forEach { drug ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(YakColors.CardInnerRowBg)
                                    .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PillThumbnail(
                                    imageUrl = drug.pillImageUrl,
                                    contentDescription = drug.name,
                                    drugName = drug.name,
                                    containerColor = YakColors.SafeGreenTintSoft,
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
                                    color = YakColors.TextPrimary,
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
}

@Composable
private fun MyBagExpandHeaderRow(
    countLabel: String,
    hiddenCount: Int,
    unitSuffix: String,
    expanded: Boolean,
    cardGroupId: CardGroupId,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = countLabel,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .testTag("${YakTestTags.MY_BAGS_EXPAND_DRUGS_BTN_PREFIX}$cardGroupId")
                .clickable(role = Role.Button, onClick = onToggle)
                .clearAndSetSemantics {
                    role = Role.Button
                    stateDescription = if (expanded) "펼쳐짐" else "접힘"
                    contentDescription = if (expanded) {
                        "${countLabel} 목록 접기"
                    } else {
                        "${countLabel}, ${hiddenCount}${unitSuffix} 더 보기"
                    }
                }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (expanded) "접기 ▴" else "+ ${hiddenCount}${unitSuffix} 더 보기 ▾",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.OnSafeGreenTint,
            )
        }
    }
}

@Composable
private fun StatusBadge(
    text: String,
    background: Color,
    textColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.CreateFolderBottomSheetContent(
    sheetState: MyBagsSheetState.CreateFolder,
    activeCards: List<MyBagCardUi>,
    onNameChanged: (String) -> Unit,
    onClearName: () -> Unit,
    onSelectRecommended: (String) -> Unit,
    onToggleCard: (CardGroupId) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    Spacer(Modifier.height(14.dp))

    // Header
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
                    text = "새 폴더 만들기",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = YakColors.TextPrimary,
                )
                YakCloseIconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag(YakTestTags.FOLDER_SHEET_CLOSE_BTN),
                )
            }

            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // 1. Folder Name Input + Recommended Chips
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "폴더 이름",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextSecondary,
                        )
                        Text(
                            text = "${sheetState.name.length} / ${MyBagsSheetState.CreateFolder.MAX_NAME_LENGTH}자",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = YakColors.TextMuted,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(YakColors.CardInnerRowBg)
                            .border(
                                width = 1.5.dp,
                                color = if (sheetState.name.isNotEmpty()) YakColors.SafeGreen else YakColors.BorderSubtle,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicTextField(
                            value = sheetState.name,
                            onValueChange = onNameChanged,
                            singleLine = true,
                            textStyle = TextStyle(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextPrimary,
                            ),
                            cursorBrush = SolidColor(YakColors.SafeGreen),
                            modifier = Modifier
                                .weight(1f)
                                .testTag(YakTestTags.FOLDER_NAME_INPUT),
                            decorationBox = { inner ->
                                if (sheetState.name.isEmpty()) {
                                    Text(
                                        text = "폴더 이름을 입력하세요",
                                        fontSize = 15.sp,
                                        color = YakColors.TextMuted,
                                    )
                                }
                                inner()
                            },
                        )
                        if (sheetState.name.isNotEmpty()) {
                            YakInputClearButton(
                                onClick = onClearName,
                                contentDescription = "폴더 이름 지우기",
                                modifier = Modifier.testTag(YakTestTags.FOLDER_NAME_CLEAR_BTN),
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        sheetState.recommendedNames.forEach { rec ->
                            val isSelected = sheetState.name.trim() == rec
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(role = Role.Button) { onSelectRecommended(rec) }
                                    .padding(vertical = 6.dp)
                                    .testTag("${YakTestTags.FOLDER_RECOMMEND_CHIP_PREFIX}$rec"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (isSelected) YakColors.SafeGreenTint else YakColors.SoftSurfaceChip)
                                        .then(
                                            if (isSelected) {
                                                Modifier.border(1.dp, YakColors.SafeGreen, RoundedCornerShape(999.dp))
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = rec,
                                        fontSize = 12.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) YakColors.OnSafeGreenTint else YakColors.TextSecondary,
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Selectable Active Medications List
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "바로 담아둘 약 (선택)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextPrimary,
                        )
                        Text(
                            text = "${sheetState.selectedCardGroupIds.size}개 선택됨",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
                        )
                    }

                    if (activeCards.isEmpty()) {
                        Text(
                            text = "아직 등록된 약이 없어 빈 폴더로 먼저 만들 수 있어요.",
                            fontSize = 13.sp,
                            color = YakColors.TextMuted,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            activeCards.forEach { card ->
                                val isSelected = card.cardGroupId in sheetState.selectedCardGroupIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (isSelected) YakColors.CardWhite else YakColors.CardInnerRowBg)
                                        .border(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                            shape = RoundedCornerShape(14.dp),
                                        )
                                        .toggleable(
                                            value = isSelected,
                                            role = Role.Checkbox,
                                            onValueChange = { onToggleCard(card.cardGroupId) },
                                        )
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                        .testTag("${YakTestTags.FOLDER_CARD_ROW_PREFIX}${card.cardGroupId}"),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) YakColors.SafeGreen else YakColors.CardWhite)
                                            .then(
                                                if (isSelected) {
                                                    Modifier
                                                } else {
                                                    Modifier.border(1.5.dp, YakColors.BorderSubtle, CircleShape)
                                                },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (isSelected) {
                                            YakCheckIcon(tint = Color.White, modifier = Modifier.size(12.dp))
                                        }
                                    }

                                    PillThumbnail(
                                        imageUrl = card.primaryThumbnailUrl,
                                        contentDescription = card.title,
                                        drugName = card.primaryDrugName,
                                        containerColor = YakColors.SoftSurfaceChip,
                                        modifier = Modifier.size(36.dp),
                                        cornerRadius = 8.dp,
                                        enableZoomOnClick = false,
                                    )

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = card.title,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = YakColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = card.primaryDrugName,
                                            fontSize = 12.sp,
                                            color = YakColors.TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    if (card.folderName != null) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(YakColors.SoftSurfaceChip)
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        ) {
                                            Text(
                                                text = "현재: ${card.folderName}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = YakColors.TextSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            text = "다른 폴더에 있던 약을 선택하면 새 폴더로 옮겨지며, 울리는 알람 시각은 바뀌지 않아요.",
                            fontSize = 11.5.sp,
                            lineHeight = 1.45.em,
                            color = YakColors.TextMuted,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Button(
                onClick = onSubmit,
                enabled = sheetState.canSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag(YakTestTags.FOLDER_CREATE_SUBMIT_BTN),
                shape = RoundedCornerShape(16.dp),
                elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = YakColors.SafeGreen,
                    contentColor = Color.White,
                    disabledBackgroundColor = YakColors.BorderSubtle,
                    disabledContentColor = YakColors.TextMuted,
                ),
            ) {
                Text(
                    text = sheetState.submitButtonLabel,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardQuickActionSheetContent(
    card: MyBagCardUi,
    folders: List<BagFolder>,
    onUnmerge: () -> Unit,
    onAssignFolder: (FolderId?) -> Unit,
    onComplete: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = card.title,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            color = YakColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        YakCloseIconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag(YakTestTags.CARD_ACTION_SHEET_CLOSE_BTN),
        )
    }

    if (card.isCompleted) {
        Text(
            text = "복용이 완료되어 보관함에 저장된 약봉투예요.",
            fontSize = 14.sp,
            color = YakColors.TextSecondary,
        )
    } else {
        if (card.isMerged) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(YakColors.SafeGreenTint)
                    .clickable(role = Role.Button, onClick = onUnmerge)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag(YakTestTags.CARD_ACTION_UNMERGE_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "개별 카드로 분리하기 (원래 폴더로 복귀)",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.OnSafeGreenTint,
                )
            }
        }

        if (folders.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "폴더 옮기기",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextSecondary,
                )
                FlowRow(
                    modifier = Modifier.selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterPillChip(
                        label = "폴더 없음 (전체)",
                        selected = card.folderId == null,
                        onClick = { onAssignFolder(null) },
                        modifier = Modifier.testTag(YakTestTags.CARD_ACTION_FOLDER_NONE_CHIP),
                    )
                    folders.forEach { folder ->
                        FilterPillChip(
                            label = folder.name,
                            selected = card.folderId == folder.id,
                            onClick = { onAssignFolder(folder.id) },
                            modifier = Modifier.testTag("${YakTestTags.CARD_ACTION_FOLDER_CHIP_PREFIX}${folder.id}"),
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(YakColors.DangerRedTint)
                .clickable(role = Role.Button, onClick = onComplete)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag(YakTestTags.CARD_ACTION_COMPLETE_BTN),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "복용 종료 (복용 완료로 이동)",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.OnDangerRedTint,
            )
        }
    }
}

@Composable
private fun FolderManageBottomSheetContent(
    state: MyBagsSheetState.FolderManage,
    onRenameInput: (String) -> Unit,
    onSubmitRename: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val folder = state.folder
    val canSave = state.renameInput.trim().isNotEmpty()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "'${folder.name}' 폴더 관리",
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            color = YakColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        YakCloseIconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag(YakTestTags.FOLDER_MANAGE_CLOSE_BTN),
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(YakColors.CardInnerRowBg)
            .border(1.5.dp, YakColors.SafeGreen, RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = state.renameInput,
            onValueChange = onRenameInput,
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, color = YakColors.TextPrimary),
            cursorBrush = SolidColor(YakColors.SafeGreen),
            modifier = Modifier
                .weight(1f)
                .testTag(YakTestTags.FOLDER_MANAGE_NAME_INPUT),
            decorationBox = { inner ->
                if (state.renameInput.isEmpty()) {
                    Text(
                        text = "폴더 이름을 입력하세요",
                        fontSize = 15.sp,
                        color = YakColors.TextMuted,
                    )
                }
                inner()
            },
        )
        if (state.renameInput.isNotEmpty()) {
            YakInputClearButton(
                onClick = { onRenameInput("") },
                contentDescription = "폴더 이름 지우기",
                modifier = Modifier.testTag(YakTestTags.FOLDER_MANAGE_CLEAR_BTN),
            )
        }
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = canSave, role = Role.Button, onClick = onSubmitRename)
                .testTag(YakTestTags.FOLDER_MANAGE_SAVE_BTN),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "저장",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (canSave) YakColors.OnSafeGreenTint else YakColors.TextMuted,
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(YakColors.DangerRedTint)
            .clickable(role = Role.Button, onClick = onDelete)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(YakTestTags.FOLDER_MANAGE_DELETE_BTN),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "폴더 삭제하기 (안의 약은 '전체'에 그대로 남아요)",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.OnDangerRedTint,
        )
    }
}

@Composable
private fun DragHandleDotsIcon(tint: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val r = size.minDimension * 0.085f
            val xs = listOf(size.width * 0.32f, size.width * 0.68f)
            val ys = listOf(size.height * 0.22f, size.height * 0.50f, size.height * 0.78f)
            onDrawBehind {
                for (x in xs) {
                    for (y in ys) {
                        drawCircle(color = tint, radius = r, center = Offset(x, y))
                    }
                }
            }
        },
    )
}
