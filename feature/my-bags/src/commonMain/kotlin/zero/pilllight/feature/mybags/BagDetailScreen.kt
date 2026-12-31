package zero.pilllight.feature.mybags

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakAddDrugOutlineButton
import zero.pilllight.core.designsystem.YakAnimatedBottomSheet
import zero.pilllight.core.designsystem.YakChevronDownIcon
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakCustomScheduleScreen
import zero.pilllight.core.designsystem.YakEditPencilIcon
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.designsystem.yakTopSystemBarInsets

@Composable
fun BagDetailScreen(
    state: BagDetailUiState,
    onIntent: (BagDetailIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .windowInsetsPadding(yakTopSystemBarInsets())
                .navigationBarsPadding()
                .then(
                    if (state.isSheetVisible) {
                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    } else {
                        Modifier
                    },
                ),
        ) {
            // 1. Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .alpha(if (state.isMutating) 0.45f else 1f)
                        .clip(CircleShape)
                        .clickable(enabled = !state.isMutating, role = Role.Button) {
                            onIntent(BagDetailIntent.NavigateBack)
                        }
                        .semantics { contentDescription = "뒤로가기" }
                        .testTag(YakTestTags.BAG_DETAIL_BACK_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "‹",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.TextPrimary,
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .alpha(if (state.isMutating) 0.45f else 1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            enabled = !state.isMutating,
                            role = Role.Button,
                            onClickLabel = "이름 수정",
                        ) {
                            onIntent(BagDetailIntent.OpenRenameSheet)
                        }
                        .testTag(YakTestTags.BAG_DETAIL_RENAME_BTN)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = state.title.ifBlank { "약봉투 상세" },
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = YakColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(YakColors.SoftSurfaceChip)
                            .clearAndSetSemantics {},
                        contentAlignment = Alignment.Center,
                    ) {
                        YakEditPencilIcon(
                            tint = YakColors.TextSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                if (!state.isCompleted && state.folders.isNotEmpty()) {
                    val folderInteractionSource = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .alpha(if (state.isMutating) 0.45f else 1f)
                            .clickable(
                                enabled = !state.isMutating,
                                interactionSource = folderInteractionSource,
                                indication = null,
                                role = Role.Button,
                                onClickLabel = "폴더 옮기기",
                            ) {
                                onIntent(BagDetailIntent.OpenFolderSheet)
                            }
                            .testTag(YakTestTags.BAG_DETAIL_FOLDER_BTN),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .widthIn(min = 78.dp, max = 148.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(YakColors.SoftSurfaceChip)
                                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(999.dp))
                                .indication(
                                    interactionSource = folderInteractionSource,
                                    indication = LocalIndication.current,
                                )
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = state.currentFolderName ?: "전체",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            YakChevronDownIcon(
                                tint = YakColors.TextSecondary,
                                modifier = Modifier
                                    .size(12.dp)
                                    .clearAndSetSemantics {},
                            )
                        }
                    }
                }
            }

            // Scrollable Body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                state.feedbackBanner?.let { msg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(YakColors.SafeGreenTint)
                            .clickable(role = Role.Button) { onIntent(BagDetailIntent.DismissFeedbackBanner) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag(YakTestTags.BAG_DETAIL_FEEDBACK_BANNER),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = msg,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
                            modifier = Modifier.weight(1f),
                        )
                        Text("확인", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = YakColors.OnSafeGreenTint)
                    }
                }

                // 2. Live DUR Alert Section (shows explanation & every overlapping drug pair without truncation)
                val displayDurAlerts = remember(state.durAlerts) {
                    deduplicateDurAlertsForDisplay(state.durAlerts)
                }
                if (displayDurAlerts.isNotEmpty()) {
                    BagDetailDurAlertSection(alerts = displayDurAlerts)
                }

                // 3. Alarm & Progress Card
                if (!state.isCompleted) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(YakColors.CardWhite)
                            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .toggleable(
                                    value = state.alarmEnabled,
                                    enabled = !state.isMutating,
                                    role = Role.Switch,
                                    onValueChange = { onIntent(BagDetailIntent.ToggleAlarm(it)) },
                                )
                                .testTag(YakTestTags.BAG_DETAIL_ALARM_SWITCH),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "복용 알람",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextPrimary,
                            )
                            Switch(
                                checked = state.alarmEnabled,
                                onCheckedChange = null,
                                enabled = !state.isMutating,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = YakColors.SafeGreen,
                                    uncheckedThumbColor = Color.White,
                                    uncheckedTrackColor = YakColors.SwitchTrackOff,
                                ),
                            )
                        }

                        if (state.alarmEnabled) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(YakColors.CardInnerRowBg)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = state.alarmTimesSummary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YakColors.TextPrimary,
                                )
                                if (state.mealRelation.isNotBlank()) {
                                    Text(
                                        text = state.mealRelation,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = YakColors.TextSecondary,
                                    )
                                }
                            }

                            if (state.isUnlimited) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(YakColors.CardInnerRowBg)
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "계속 복용 중",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = YakColors.TextSecondary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "종료일 없음",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = YakColors.OnSafeGreenTint,
                                    )
                                }
                            } else if (state.totalDoses > 0) {
                                val fraction = (state.remainingDoses.toFloat() / state.totalDoses.toFloat())
                                    .coerceIn(0f, 1f)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(YakColors.SoftSurfaceChip),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth(fraction)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(YakColors.SafeGreen),
                                        )
                                    }
                                    Text(
                                        text = "${state.remainingDoses}/${state.totalDoses}회 남음",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = YakColors.OnSafeGreenTint,
                                    )
                                }
                            }

                            BagScheduleActionButton(
                                label = "복용 일정 변경",
                                enabled = !state.isMutating,
                                onClick = { onIntent(BagDetailIntent.OpenScheduleSheet) },
                            )
                        } else {
                            Text(
                                text = "알람이 꺼져 있어요",
                                fontSize = 13.sp,
                                color = YakColors.TextSecondary,
                            )
                            BagScheduleActionButton(
                                label = "복용 일정 설정하고 알람 켜기",
                                enabled = !state.isMutating,
                                onClick = { onIntent(BagDetailIntent.OpenScheduleSheet) },
                            )
                        }
                    }
                }

                // 4. Included Drugs List
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "포함된 약 (${state.medications.size}종)",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextPrimary,
                        )
                        if (state.isMerged && !state.isCompleted) {
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !state.isMutating, role = Role.Button) {
                                        onIntent(BagDetailIntent.UnmergeGroup)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag(YakTestTags.BAG_DETAIL_UNMERGE_BTN),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "묶음 분리",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = YakColors.TextSecondary,
                                )
                            }
                        }
                    }

                    state.medications.forEach { med ->
                        DetailDrugCard(
                            drug = med.drug,
                            onRemoveClick = if (!state.isCompleted) {
                                { onIntent(BagDetailIntent.OpenRemoveDrugConfirm(med.id)) }
                            } else {
                                null
                            },
                            removeEnabled = !state.isMutating,
                            removeTestTag = "${YakTestTags.BAG_DETAIL_REMOVE_DRUG_BTN_PREFIX}${med.id.value}",
                        )
                    }

                    if (!state.isCompleted) {
                        YakAddDrugOutlineButton(
                            onClick = { onIntent(BagDetailIntent.OpenAddDrugSearch) },
                            enabled = !state.isMutating,
                            testTag = YakTestTags.BAG_DETAIL_ADD_DRUG_BTN,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }

            // 5. Pinned Bottom Management Action
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(YakColors.CanvasBg)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .alpha(if (state.isMutating) 0.45f else 1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(YakColors.DangerRedTint)
                            .clickable(enabled = !state.isMutating, role = Role.Button) {
                                onIntent(BagDetailIntent.OpenDeleteConfirm)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag(YakTestTags.BAG_DETAIL_DELETE_BTN),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "영구 삭제",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnDangerRedTint,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (state.isCompleted) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(YakColors.SafeGreen)
                                .clickable(enabled = !state.isMutating, role = Role.Button) {
                                    onIntent(BagDetailIntent.RestoreCompletedBag)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag(YakTestTags.BAG_DETAIL_RESTORE_BTN),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "복용 완료 취소",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(YakColors.CardWhite)
                                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(14.dp))
                                .clickable(enabled = !state.isMutating, role = Role.Button) {
                                    onIntent(BagDetailIntent.CompleteGroup)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag(YakTestTags.BAG_DETAIL_COMPLETE_BTN),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "복용 완료로 이동",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // Animated Modal Bottom Sheets (Rename / SelectFolder / ConfirmDelete / ConfirmRemoveDrug)
        val activeBottomSheet = state.sheetState as? BagDetailSheetState.ModalSheet
        YakAnimatedBottomSheet(
            sheetData = activeBottomSheet,
            onDismiss = { if (!state.isMutating) onIntent(BagDetailIntent.DismissSheet) },
            dragToDismissEnabled = !state.isMutating,
        ) { sheet ->
            when (sheet) {
                is BagDetailSheetState.RenameTitle -> {
                    RenameBagTitleSheetContent(
                        input = sheet.input,
                        onInputChange = { onIntent(BagDetailIntent.UpdateRenameInput(it)) },
                        onSave = { onIntent(BagDetailIntent.SubmitRename) },
                    )
                }

                BagDetailSheetState.SelectFolder -> {
                    SelectBagFolderSheetContent(
                        folders = state.folders,
                        selectedFolderId = state.currentFolderId,
                        onSelect = { onIntent(BagDetailIntent.AssignFolder(it)) },
                        onDismiss = { onIntent(BagDetailIntent.DismissSheet) },
                    )
                }

                is BagDetailSheetState.ConfirmDelete -> {
                    ConfirmDeleteSheetContent(
                        isCompleted = sheet.isCompleted,
                        enabled = !state.isMutating,
                        onConfirm = { onIntent(BagDetailIntent.ConfirmDeletePermanently) },
                        onDismiss = { onIntent(BagDetailIntent.DismissSheet) },
                    )
                }

                is BagDetailSheetState.ConfirmRemoveDrug -> {
                    ConfirmRemoveDrugSheetContent(
                        sheet = sheet,
                        enabled = !state.isMutating,
                        onConfirm = { onIntent(BagDetailIntent.ConfirmRemoveDrug) },
                        onDismiss = { onIntent(BagDetailIntent.DismissSheet) },
                    )
                }
            }
        }

        // Fullscreen Custom Schedule Editor
        when (val sheet = state.sheetState) {
            is BagDetailSheetState.EditSchedule -> {
                YakCustomScheduleScreen(
                    todayEpochDay = state.todayEpochDay,
                    initialSpec = sheet.initialSpec,
                    currentMinuteOfDay = state.currentMinuteOfDay,
                    onApply = { spec -> onIntent(BagDetailIntent.ApplySchedule(spec)) },
                    onBack = { onIntent(BagDetailIntent.DismissSheet) },
                )
            }

            else -> Unit
        }
    }
}
