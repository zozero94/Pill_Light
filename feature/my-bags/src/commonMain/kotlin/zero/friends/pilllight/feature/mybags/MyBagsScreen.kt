package zero.friends.pilllight.feature.mybags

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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import zero.friends.pilllight.core.designsystem.PillThumbnail
import zero.friends.pilllight.core.designsystem.YakBottomNavBar
import zero.friends.pilllight.core.designsystem.YakCapsuleBadgeIcon
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakMainTab
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.BagFolder

private val ScrimColor = Color(0x73141B2B)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MyBagsScreen(
    state: MyBagsUiState,
    onIntent: (MyBagsIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val cardBoundsMap = remember { mutableMapOf<String, CardVerticalBounds>() }
    var activeDragOffsetY by remember { mutableFloatStateOf(0f) }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(YakColors.CanvasBg)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // TopAppBar: Traffic-light emblem + "+ 상비약 추가" + Settings
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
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
                    Box(Modifier.size(9.dp).background(YakColors.DotRed, CircleShape))
                    Box(Modifier.size(9.dp).background(YakColors.DotYellow, CircleShape))
                    Box(Modifier.size(9.dp).background(YakColors.DotGreen, CircleShape))
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) { onIntent(MyBagsIntent.OpenQuickAdd) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag(YakTestTags.MY_BAGS_ADD_SUPPLEMENT_TOP_BTN),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "+ 상비약 추가",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.SafeGreen,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { onIntent(MyBagsIntent.OpenSettings) }
                            .semantics { contentDescription = "설정" }
                            .testTag(YakTestTags.MY_BAGS_SETTINGS_BTN),
                        contentAlignment = Alignment.Center,
                    ) {
                        SettingsGearIcon(tint = YakColors.TextSecondary, modifier = Modifier.size(21.dp))
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 4.dp),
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
                                .clip(RoundedCornerShape(12.dp))
                                .background(YakColors.TrafficHousing)
                                .clickable { onIntent(MyBagsIntent.DismissFeedbackBanner) }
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
                    visible = state.showDragHint,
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
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { onIntent(MyBagsIntent.DismissDragHint) }
                                .semantics { contentDescription = "안내 닫기" }
                                .testTag(YakTestTags.MY_BAGS_DRAG_HINT_CLOSE_BTN),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "✕",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextSecondary,
                            )
                        }
                    }
                }

                if (state.showEmptyState) {
                    MyBagsEmptyCard(
                        selectedFilter = state.selectedFilter,
                        onOpenCamera = { onIntent(MyBagsIntent.OpenCamera) },
                        onOpenQuickAdd = { onIntent(MyBagsIntent.OpenQuickAdd) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    )
                } else {
                    val visibleCards = state.visibleCards
                    val currentVisibleCards by rememberUpdatedState(visibleCards)
                    val currentIsCompletedTab by rememberUpdatedState(state.isCompletedTab)

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        var nonDraggedIndex = 0
                        visibleCards.forEach { card ->
                            val isDragged = state.dragState.draggedCardGroupId == card.cardGroupId
                            val currentNonDraggedIndex = if (isDragged) -1 else nonDraggedIndex++
                            val isMergeHover = state.dragState.hoverMergeTargetId == card.cardGroupId
                            val isMergeBlocked = isMergeHover && state.dragState.isHoverMergeBlockedByDur
                            val showInsertionLineAbove = !isDragged &&
                                state.dragState.reorderInsertIndex == currentNonDraggedIndex

                            if (showInsertionLineAbove) {
                                ReorderInsertionDivider()
                            }

                            key(card.cardGroupId) {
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
                                        cardBoundsMap[card.cardGroupId] = CardVerticalBounds(
                                            cardGroupId = card.cardGroupId,
                                            topPx = top,
                                            bottomPx = bottom,
                                        )
                                    }
                                    .graphicsLayer {
                                        translationY = if (isDragged) activeDragOffsetY else 0f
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
                                    .pointerInput(card.cardGroupId, currentIsCompletedTab) {
                                        if (currentIsCompletedTab) return@pointerInput
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                activeDragOffsetY = 0f
                                                onIntent(MyBagsIntent.StartDrag(card.cardGroupId))
                                            },
                                            onDragEnd = {
                                                activeDragOffsetY = 0f
                                                onIntent(MyBagsIntent.EndDragAndCommit)
                                            },
                                            onDragCancel = {
                                                activeDragOffsetY = 0f
                                                onIntent(MyBagsIntent.CancelDrag)
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                activeDragOffsetY += dragAmount.y
                                                val orderedBounds = currentVisibleCards.mapNotNull {
                                                    cardBoundsMap[it.cardGroupId]
                                                }
                                                val selfBounds = cardBoundsMap[card.cardGroupId] ?: return@detectDragGesturesAfterLongPress
                                                val target = resolveMyBagDragTarget(
                                                    draggedCardGroupId = card.cardGroupId,
                                                    dragTopPx = selfBounds.topPx + activeDragOffsetY,
                                                    dragBottomPx = selfBounds.bottomPx + activeDragOffsetY,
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

                        val nonDraggedCount = visibleCards.count { it.cardGroupId != state.dragState.draggedCardGroupId }
                        if (state.dragState.reorderInsertIndex != null &&
                            state.dragState.reorderInsertIndex >= nonDraggedCount
                        ) {
                            ReorderInsertionDivider()
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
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

        // Modal 1: 새 폴더 만들기 바텀시트 (Stitch 12d28c0cc8dd45e1adad38094a358581)
        if (state.createFolderSheet.isVisible) {
            CreateFolderBottomSheet(
                sheetState = state.createFolderSheet,
                activeCards = state.activeCards,
                onNameChanged = { onIntent(MyBagsIntent.UpdateFolderName(it)) },
                onClearName = { onIntent(MyBagsIntent.ClearFolderName) },
                onSelectRecommended = { onIntent(MyBagsIntent.SelectRecommendedFolderName(it)) },
                onToggleCard = { onIntent(MyBagsIntent.ToggleFolderCardSelection(it)) },
                onSubmit = { onIntent(MyBagsIntent.SubmitCreateFolder) },
                onDismiss = { onIntent(MyBagsIntent.CloseCreateFolderSheet) },
            )
        }

        // Modal 2: 카드 빠른 관리 시트 (상세 › 탭 시 분리 · 폴더 이동 · 복용 완료)
        state.cardActionSheet.card?.let { selectedCard ->
            CardQuickActionSheet(
                card = selectedCard,
                folders = state.folders,
                onUnmerge = { onIntent(MyBagsIntent.UnmergeCardGroup(selectedCard.cardGroupId)) },
                onAssignFolder = { folderId -> onIntent(MyBagsIntent.AssignCardToFolder(selectedCard.cardGroupId, folderId)) },
                onComplete = { onIntent(MyBagsIntent.CompleteCardGroup(selectedCard.cardGroupId)) },
                onDismiss = { onIntent(MyBagsIntent.CloseCardActionSheet) },
            )
        }

        // Modal 3: 폴더 길게 누르기 관리 시트 (이름 수정 · 삭제)
        state.folderManageSheet.folder?.let { folder ->
            FolderManageBottomSheet(
                state = state.folderManageSheet,
                onRenameInput = { onIntent(MyBagsIntent.UpdateManageFolderRename(it)) },
                onSubmitRename = { onIntent(MyBagsIntent.SubmitRenameFolder) },
                onDelete = { onIntent(MyBagsIntent.DeleteFolder(folder.id)) },
                onDismiss = { onIntent(MyBagsIntent.CloseFolderManageSheet) },
            )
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
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Dashed green [+] button
        val addFolderBorderColor = YakColors.SafeGreen
        Box(
            modifier = Modifier
                .height(34.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(YakColors.CardWhite)
                .drawWithCache {
                    val strokePx = 1.5.dp.toPx()
                    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f)
                    val corner = size.height / 2f
                    onDrawBehind {
                        drawRoundRect(
                            color = addFolderBorderColor,
                            topLeft = Offset(strokePx / 2f, strokePx / 2f),
                            size = Size(size.width - strokePx, size.height - strokePx),
                            cornerRadius = CornerRadius(corner, corner),
                            style = Stroke(width = strokePx, pathEffect = dash),
                        )
                    }
                }
                .clickable(role = Role.Button, onClick = onClickAddFolder)
                .padding(horizontal = 12.dp)
                .semantics { contentDescription = "새 폴더 추가" }
                .testTag(YakTestTags.MY_BAGS_ADD_FOLDER_BTN),
            contentAlignment = Alignment.Center,
        ) {
            PlusIcon(tint = YakColors.SafeGreen, modifier = Modifier.size(16.dp))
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
                    .height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isSelected) YakColors.SafeGreen else YakColors.CardWhite)
                    .then(
                        if (isSelected) {
                            Modifier
                        } else {
                            Modifier.border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(999.dp))
                        },
                    )
                    .combinedClickable(
                        role = Role.Tab,
                        onClick = { onSelectFilter(BagFilterTab.Folder(folder.id, folder.name)) },
                        onLongClick = { onLongPressFolder(folder) },
                    )
                    .padding(horizontal = 16.dp)
                    .testTag("${YakTestTags.MY_BAGS_FILTER_FOLDER_PREFIX}${folder.id}"),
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
            .height(34.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) YakColors.SafeGreen else YakColors.CardWhite)
            .then(
                if (selected) {
                    Modifier
                } else {
                    Modifier.border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(999.dp))
                },
            )
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp),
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

@Composable
private fun ReorderInsertionDivider() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .weight(1f)
                .height(2.5.dp)
                .background(YakColors.SafeGreen, RoundedCornerShape(999.dp)),
        )
        Text(
            text = "여기로 순서 이동",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.SafeGreenDark,
        )
        Box(
            Modifier
                .weight(1f)
                .height(2.5.dp)
                .background(YakColors.SafeGreen, RoundedCornerShape(999.dp)),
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

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        YakCapsuleBadgeIcon(
            modifier = Modifier.size(64.dp),
            cornerRadius = 18.dp,
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 1.35.em,
                color = YakColors.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 1.5.em,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }

        if (showActions) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onOpenCamera,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag(YakTestTags.MY_BAGS_EMPTY_SCAN_BTN),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = YakColors.SafeGreenDark,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = "약봉투 1초 촬영하기",
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(YakColors.SafeGreenTint)
                        .clickable(role = Role.Button, onClick = onOpenQuickAdd)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag(YakTestTags.MY_BAGS_EMPTY_QUICK_ADD_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "+ 상비약·영양제 초성으로 추가",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.SafeGreenDark,
                    )
                }
            }
        }
    }
}

@Composable
private fun MyBagCardItem(
    card: MyBagCardUi,
    showDragHandle: Boolean,
    isMergeHover: Boolean,
    isMergeBlocked: Boolean,
    borderColor: Color,
    borderWidth: androidx.compose.ui.unit.Dp,
    onCardClick: () -> Unit,
    onPrnTakeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(borderWidth, borderColor, RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onCardClick),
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
                    color = if (isMergeBlocked) YakColors.TextPrimary else YakColors.SafeGreenDark,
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
                                textColor = YakColors.SafeGreenDark,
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
                                textColor = YakColors.SafeGreenDark,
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

                if (card.alarmChipText != null) {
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
                                text = "⏰ ${card.alarmChipText}",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.SafeGreenDark,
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

            // Card Body: Bundled rows vs PRN row with [1회 먹음] vs Single row
            when {
                card.isMerged -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        card.subGroups.forEach { sub ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(YakColors.CardInnerRowBg)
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
                                        tint = YakColors.SafeGreenDark,
                                        containerColor = YakColors.CardWhite,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(8.dp)),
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
                                    color = YakColors.SafeGreen,
                                )
                            }
                        }
                    }
                }

                !card.alarmEnabled && !card.isCompleted -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            PillThumbnail(
                                imageUrl = card.primaryThumbnailUrl,
                                contentDescription = card.primaryDrugName,
                                drugName = card.primaryDrugName,
                                tint = YakColors.SafeGreenDark,
                                containerColor = YakColors.CardInnerRowBg,
                                modifier = Modifier
                                    .size(36.dp)
                                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(8.dp)),
                                cornerRadius = 8.dp,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = card.primaryDrugName,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YakColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = card.lastTakenLabel ?: "아직 복용 기록 없음",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = YakColors.TextMuted,
                                )
                            }
                        }

                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(YakColors.SafeGreenTint)
                                .clickable(role = Role.Button, onClick = onPrnTakeClick)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("${YakTestTags.MY_BAGS_PRN_TAKE_PREFIX}${card.primaryPrescriptionId}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "1회 먹음",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.SafeGreenDark,
                            )
                        }
                    }
                }

                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PillThumbnail(
                            imageUrl = card.primaryThumbnailUrl,
                            contentDescription = card.primaryDrugName,
                            drugName = card.primaryDrugName,
                            tint = YakColors.SafeGreenDark,
                            containerColor = YakColors.CardInnerRowBg,
                            modifier = Modifier
                                .size(36.dp)
                                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(8.dp)),
                            cornerRadius = 8.dp,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = card.singleSummaryText,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = YakColors.TextSecondary,
                            )
                            if (card.isCompleted && card.lastTakenLabel != null) {
                                Text(
                                    text = card.lastTakenLabel,
                                    fontSize = 12.sp,
                                    color = YakColors.TextMuted,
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
private fun CreateFolderBottomSheet(
    sheetState: CreateFolderSheetState,
    activeCards: List<MyBagCardUi>,
    onNameChanged: (String) -> Unit,
    onClearName: () -> Unit,
    onSelectRecommended: (String) -> Unit,
    onToggleCard: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ScrimColor)
            .clickable(onClick = onDismiss)
            .imePadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(YakColors.CardWhite)
                .clickable(enabled = false, onClick = {})
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .testTag(YakTestTags.FOLDER_SHEET_CONTAINER),
        ) {
            // Drag Handle Bar
            Box(
                modifier = Modifier
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(YakColors.BorderSubtle)
                    .align(Alignment.CenterHorizontally),
            )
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
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .testTag(YakTestTags.FOLDER_SHEET_CLOSE_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", fontSize = 18.sp, color = YakColors.TextMuted)
                }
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
                            text = "${sheetState.name.length} / ${CreateFolderSheetState.MAX_NAME_LENGTH}자",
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
                            .padding(horizontal = 14.dp),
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
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClick = onClearName)
                                    .testTag(YakTestTags.FOLDER_NAME_CLEAR_BTN),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("⊗", fontSize = 17.sp, color = YakColors.TextMuted)
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sheetState.recommendedNames.forEach { rec ->
                            val isSelected = sheetState.name.trim() == rec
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
                                    .clickable(role = Role.Button) { onSelectRecommended(rec) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                                    .testTag("${YakTestTags.FOLDER_RECOMMEND_CHIP_PREFIX}$rec"),
                            ) {
                                Text(
                                    text = rec,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) YakColors.SafeGreenDark else YakColors.TextSecondary,
                                )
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
                            color = YakColors.SafeGreen,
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
                                        .clickable(role = Role.Checkbox) { onToggleCard(card.cardGroupId) }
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
                                            Text("✓", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                        }
                                    }

                                    PillThumbnail(
                                        imageUrl = card.primaryThumbnailUrl,
                                        contentDescription = card.title,
                                        drugName = card.primaryDrugName,
                                        tint = YakColors.SafeGreenDark,
                                        containerColor = YakColors.SoftSurfaceChip,
                                        modifier = Modifier.size(36.dp),
                                        cornerRadius = 8.dp,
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
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardQuickActionSheet(
    card: MyBagCardUi,
    folders: List<BagFolder>,
    onUnmerge: () -> Unit,
    onAssignFolder: (String?) -> Unit,
    onComplete: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ScrimColor)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(YakColors.CardWhite)
                .clickable(enabled = false, onClick = {})
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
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
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .semantics { contentDescription = "닫기" }
                        .testTag(YakTestTags.CARD_ACTION_SHEET_CLOSE_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "✕",
                        fontSize = 18.sp,
                        color = YakColors.TextMuted,
                    )
                }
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
                            color = YakColors.SafeGreenDark,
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
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        color = YakColors.DangerRed,
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderManageBottomSheet(
    state: FolderManageSheetState,
    onRenameInput: (String) -> Unit,
    onSubmitRename: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val folder = state.folder ?: return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ScrimColor)
            .clickable(onClick = onDismiss)
            .imePadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(YakColors.CardWhite)
                .clickable(enabled = false, onClick = {})
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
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
                )
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .semantics { contentDescription = "닫기" }
                        .testTag(YakTestTags.FOLDER_MANAGE_CLOSE_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "✕",
                        fontSize = 18.sp,
                        color = YakColors.TextMuted,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(YakColors.CardInnerRowBg)
                    .border(1.5.dp, YakColors.SafeGreen, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp),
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
                )
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClick = onSubmitRename)
                        .testTag(YakTestTags.FOLDER_MANAGE_SAVE_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "저장",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.SafeGreen,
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
                    color = YakColors.DangerRed,
                )
            }
        }
    }
}

@Composable
private fun PlusIcon(tint: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = 2.dp.toPx()
            val w = size.width
            val h = size.height
            onDrawBehind {
                drawLine(tint, Offset(w * 0.5f, h * 0.18f), Offset(w * 0.5f, h * 0.82f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.18f, h * 0.5f), Offset(w * 0.82f, h * 0.5f), stroke, StrokeCap.Round)
            }
        },
    )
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
