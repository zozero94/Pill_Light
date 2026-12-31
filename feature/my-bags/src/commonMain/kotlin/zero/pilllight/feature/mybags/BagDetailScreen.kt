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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.PillThumbnail
import zero.pilllight.core.designsystem.YakAddDrugOutlineButton
import zero.pilllight.core.designsystem.YakAnimatedBottomSheet
import zero.pilllight.core.designsystem.YakChevronDownIcon
import zero.pilllight.core.designsystem.YakCloseIconButton
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakCustomScheduleScreen
import zero.pilllight.core.designsystem.YakDurSignalIconBadge
import zero.pilllight.core.designsystem.YakEditPencilIcon
import zero.pilllight.core.designsystem.YakSingleLineInputRow
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.designsystem.yakTopSystemBarInsets
import zero.pilllight.core.model.BagFolder
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurAlert
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.ScheduleDuration
import zero.pilllight.domain.usecase.DoseScheduleCalculator

/**
 * Independent Bag Detail screen matching Stitch `791c33c707cc4d6cb0c916dbd31f5dfe`.
 * Strictly NO bottom navigation bar and NO banner ad.
 */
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
                                text = "알람 설정",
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
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(YakColors.SafeGreenTint)
                                    .clickable(enabled = !state.isMutating, role = Role.Button) {
                                        onIntent(BagDetailIntent.OpenScheduleSheet)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag(YakTestTags.BAG_DETAIL_EDIT_SCHEDULE_BTN),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text(
                                    text = "${state.alarmTimesSummary} · ${state.mealRelation} ›",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YakColors.OnSafeGreenTint,
                                )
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
                        } else {
                            val hasPreviousSchedule = state.savedScheduleSpec != null || state.totalDoses > 0
                            Text(
                                text = if (hasPreviousSchedule) {
                                    "알람이 꺼져 있어요 · 스위치를 켜면 일정을 다시 이어가요"
                                } else {
                                    "알람이 꺼져 있어요 · 스위치를 켜면 복용 일정을 시작해요"
                                },
                                fontSize = 13.sp,
                                color = YakColors.TextSecondary,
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
        ) { sheet ->
            when (sheet) {
                is BagDetailSheetState.RenameTitle -> {
                    RenameBagTitleSheetContent(
                        input = sheet.input,
                        onInputChange = { onIntent(BagDetailIntent.UpdateRenameInput(it)) },
                        onSave = { onIntent(BagDetailIntent.SubmitRename) },
                        onDismiss = { onIntent(BagDetailIntent.DismissSheet) },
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
        if (state.sheetState is BagDetailSheetState.EditSchedule) {
            val defaultDaily = state.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
            val fallbackTimes = DoseScheduleCalculator.defaultTimesForDailyCount(defaultDaily)
            val fallbackDays = (state.totalDoses / defaultDaily)
                .coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS)
            val initialSpec = state.savedScheduleSpec ?: CustomScheduleSpec(
                startDayOffset = 0,
                dailyTimesMinuteOfDay = fallbackTimes,
                totalDays = fallbackDays,
                duration = if (state.isUnlimited) {
                    ScheduleDuration.Unlimited
                } else {
                    ScheduleDuration.FixedDays(fallbackDays)
                },
            )
            YakCustomScheduleScreen(
                todayEpochDay = state.todayEpochDay,
                initialSpec = initialSpec,
                currentMinuteOfDay = state.currentMinuteOfDay,
                onApply = { spec -> onIntent(BagDetailIntent.ApplySchedule(spec)) },
                onBack = { onIntent(BagDetailIntent.DismissSheet) },
            )
        }
    }
}

@Composable
private fun BagDetailDurAlertSection(
    alerts: List<DurAlert>,
    modifier: Modifier = Modifier,
) {
    val hasDanger = alerts.any { it.severity == DurSignal.DANGER }
    val isIntraOnly = alerts.all(DurAlert::isIntraPrescription)
    val containerBg = if (hasDanger) YakColors.DangerRedTint else YakColors.WarnYellowTint
    val headerInk = if (hasDanger) YakColors.OnDangerRedTint else YakColors.OnWarnYellowTint
    val headline = when {
        hasDanger && isIntraOnly -> "이 약봉투 안에 함께 드시면 안 되는 약이 있어요"
        hasDanger -> "함께 드시면 안 되는 약이 있어요"
        isIntraOnly -> "이 약봉투 안에 겹치는 약이 있어요"
        else -> "복용 중인 약과 겹치는 약이 있어요"
    }
    val subline = if (hasDanger) {
        "아래 조합을 확인하고, 복용 전 의사·약사와 상의하세요."
    } else {
        "같은 성분이나 계열이 겹쳐 부작용이 커질 수 있어요."
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(containerBg)
            .padding(14.dp)
            .testTag(YakTestTags.BAG_DETAIL_DUR_BANNER),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                YakDurSignalIconBadge(
                    severity = if (hasDanger) DurSignal.DANGER else DurSignal.WARN,
                    size = 28.dp,
                    modifier = Modifier.padding(top = 0.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = headline,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = headerInk,
                    )
                    Text(
                        text = subline,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = headerInk,
                        lineHeight = 17.sp,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(YakColors.CardWhite)
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(999.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = "${alerts.size}건",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextPrimary,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            alerts.forEachIndexed { index, alert ->
                BagDetailDurAlertItemCard(
                    alert = alert,
                    modifier = Modifier.testTag("${YakTestTags.BAG_DETAIL_DUR_ALERT_ITEM_PREFIX}$index"),
                )
            }
        }
    }
}

@Composable
private fun BagDetailDurAlertItemCard(
    alert: DurAlert,
    modifier: Modifier = Modifier,
) {
    val isDanger = alert.severity == DurSignal.DANGER
    val pillBg = if (isDanger) YakColors.DangerRedTint else YakColors.WarnYellowTint
    val pillInk = if (isDanger) YakColors.OnDangerRedTint else YakColors.OnWarnYellowTint
    val typeLabel = when {
        isDanger -> "병용금기"
        alert.type == DurAlertType.EFFICACY_DUPLICATE -> "계열 중복"
        else -> "성분 중복"
    }
    val scopeLabel = if (alert.isIntraPrescription) "이 봉투 안" else "다른 복용 약"
    val connector = if (isDanger) " ↔ " else " + "
    val connectorColor = if (isDanger) YakColors.OnDangerRedTint else YakColors.TextMuted

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(pillBg)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                YakDurSignalIconBadge(
                    severity = alert.severity,
                    size = 14.dp,
                )
                Text(
                    text = typeLabel,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = pillInk,
                )
            }
            Text(
                text = scopeLabel,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = YakColors.TextMuted,
            )
        }

        val pairText = buildAnnotatedString {
            append(alert.newDrugName)
            withStyle(SpanStyle(color = connectorColor, fontWeight = FontWeight.ExtraBold)) {
                append(connector)
            }
            append(alert.conflictingDrugName)
        }
        Text(
            text = pairText,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = YakColors.TextPrimary,
            lineHeight = 19.sp,
        )

        if (alert.reason.isNotBlank()) {
            Text(
                text = alert.reason,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Normal,
                color = YakColors.TextSecondary,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun DetailDrugCard(
    drug: DrugSummary,
    onRemoveClick: (() -> Unit)? = null,
    removeEnabled: Boolean = true,
    removeTestTag: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(16.dp))
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillThumbnail(
            imageUrl = drug.pillImageUrl,
            contentDescription = drug.name,
            drugName = drug.name,
            containerColor = YakColors.CanvasBg,
            modifier = Modifier
                .size(48.dp)
                .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(10.dp)),
            cornerRadius = 10.dp,
            enableZoomOnClick = true,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val drugClass = drug.drugClass.trim()
            if (drugClass.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(YakColors.SoftSurfaceChip)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = drugClass,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YakColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = drug.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
            )
            val detail = listOf(drug.ingredientName, drug.oneLineEfficacy)
                .map { it.trim() }
                .filter { it.isNotBlank() && it != drugClass }
                .distinct()
                .joinToString(" · ")
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    fontSize = 12.5.sp,
                    color = YakColors.TextSecondary,
                    lineHeight = 18.sp,
                )
            }
            drug.cautionTag?.takeIf { it.isNotBlank() }?.let { tag ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(YakColors.WarnYellowTint)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = tag,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.OnWarnYellowTint,
                    )
                }
            }
        }
        if (onRemoveClick != null) {
            val interactionSource = remember { MutableInteractionSource() }
            val chipShape = RoundedCornerShape(10.dp)
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .alpha(if (removeEnabled) 1f else 0.45f)
                    .then(if (removeTestTag != null) Modifier.testTag(removeTestTag) else Modifier)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        enabled = removeEnabled,
                        role = Role.Button,
                        onClick = onRemoveClick,
                    )
                    .semantics { contentDescription = "${drug.name} 삭제" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .clip(chipShape)
                        .background(YakColors.CardInnerRowBg)
                        .border(1.dp, YakColors.BorderSubtle, chipShape)
                        .indication(
                            interactionSource = interactionSource,
                            indication = LocalIndication.current,
                        )
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "삭제",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YakColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            }
        }
    }
}

@Composable
private fun RenameBagTitleSheetContent(
    input: String,
    onInputChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "약봉투 이름 수정",
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            color = YakColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        YakCloseIconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag(YakTestTags.BAG_DETAIL_RENAME_CLOSE_BTN),
        )
    }
    YakSingleLineInputRow(
        value = input,
        onValueChange = onInputChange,
        placeholder = "약봉투 이름을 입력하세요",
        inputTestTag = YakTestTags.BAG_DETAIL_RENAME_INPUT,
        clearTestTag = YakTestTags.BAG_DETAIL_RENAME_CLEAR_BTN,
        clearContentDescription = "약봉투 이름 지우기",
    )
    Button(
        onClick = onSave,
        enabled = input.trim().isNotEmpty(),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(YakTestTags.BAG_DETAIL_RENAME_SAVE_BTN),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            backgroundColor = YakColors.SafeGreen,
            contentColor = Color.White,
        ),
    ) {
        Text("저장하기", fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectBagFolderSheetContent(
    folders: List<BagFolder>,
    selectedFolderId: FolderId?,
    onSelect: (FolderId?) -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "폴더 옮기기",
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            color = YakColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        YakCloseIconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag(YakTestTags.BAG_DETAIL_FOLDER_CLOSE_BTN),
        )
    }
    FlowRow(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChipSimple(
            label = "폴더 없음 (전체)",
            selected = selectedFolderId == null,
            modifier = Modifier.testTag(YakTestTags.BAG_DETAIL_FOLDER_NONE_CHIP),
            onClick = { onSelect(null) },
        )
        folders.forEach { folder ->
            FilterChipSimple(
                label = folder.name,
                selected = selectedFolderId == folder.id,
                modifier = Modifier.testTag("${YakTestTags.BAG_DETAIL_FOLDER_CHIP_PREFIX}${folder.id}"),
                onClick = { onSelect(folder.id) },
            )
        }
    }
}

@Composable
private fun FilterChipSimple(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) YakColors.SafeGreen else YakColors.CanvasBg)
            .border(1.dp, if (selected) YakColors.SafeGreen else YakColors.BorderSubtle, RoundedCornerShape(999.dp))
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) Color.White else YakColors.TextSecondary,
        )
    }
}

@Composable
private fun DestructiveConfirmSheetContent(
    title: String,
    description: String,
    confirmLabel: String,
    cancelTestTag: String,
    confirmTestTag: String,
    enabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Text(
        text = title,
        fontSize = 18.sp,
        fontWeight = FontWeight.ExtraBold,
        color = YakColors.TextPrimary,
        modifier = Modifier.semantics { heading() },
    )
    Text(
        text = description,
        fontSize = 13.5.sp,
        color = YakColors.TextSecondary,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .heightIn(min = 50.dp)
                .alpha(if (enabled) 1f else 0.45f)
                .clip(RoundedCornerShape(14.dp))
                .background(YakColors.SoftSurfaceChip)
                .clickable(enabled = enabled, role = Role.Button, onClick = onDismiss)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag(cancelTestTag),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "취소",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .heightIn(min = 50.dp)
                .alpha(if (enabled) 1f else 0.45f)
                .clip(RoundedCornerShape(14.dp))
                .background(YakColors.DangerRed)
                .clickable(enabled = enabled, role = Role.Button, onClick = onConfirm)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag(confirmTestTag),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = confirmLabel,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ConfirmDeleteSheetContent(
    isCompleted: Boolean,
    enabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DestructiveConfirmSheetContent(
        title = "이 약봉투를 삭제할까요?",
        description = if (isCompleted) {
            "삭제하면 복용 완료 기록과 약봉투 정보를 되돌릴 수 없어요."
        } else {
            "복용 중인 약봉투와 남은 알람·복용 기록이 모두 삭제되며 되돌릴 수 없어요."
        },
        confirmLabel = "영구 삭제",
        cancelTestTag = YakTestTags.BAG_DETAIL_DELETE_CANCEL_BTN,
        confirmTestTag = YakTestTags.BAG_DETAIL_DELETE_CONFIRM_BTN,
        enabled = enabled,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
private fun ConfirmRemoveDrugSheetContent(
    sheet: BagDetailSheetState.ConfirmRemoveDrug,
    enabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = if (sheet.isLastDrugInBag) {
        "마지막 약을 삭제할까요?"
    } else {
        "'${sheet.drugName}'을(를) 삭제할까요?"
    }
    val description = when {
        sheet.isLastDrugInBag ->
            "마지막 약을 삭제하면 이 약봉투와 남은 알람·복용 기록이 함께 삭제되며 되돌릴 수 없어요."
        sheet.willUnmergeRemainingBag && sheet.hasAlarm ->
            "이 약을 삭제하면 이 약의 알람 일정도 정리되고, 남은 약봉투는 원래 위치로 자동 분리돼요."
        sheet.willUnmergeRemainingBag ->
            "이 약을 삭제하면 남은 약봉투는 원래 위치로 자동 분리돼요."
        sheet.emptiesSubPrescription && sheet.hasAlarm ->
            "이 약을 삭제하면 함께 묶여 있던 이 약의 단독 알람 일정도 정리돼요. 나머지 약의 일정은 유지돼요."
        sheet.emptiesSubPrescription ->
            "이 약만 약봉투에서 삭제되며, 나머지 약봉투는 그대로 유지돼요."
        sheet.hasAlarm ->
            "이 약만 약봉투에서 삭제되며, 남은 약의 복용 일정과 알람은 그대로 유지돼요."
        else ->
            "이 약만 약봉투에서 삭제되며, 남은 약은 그대로 유지돼요."
    }
    val confirmLabel = if (sheet.isLastDrugInBag) "약봉투 삭제" else "삭제"

    DestructiveConfirmSheetContent(
        title = title,
        description = description,
        confirmLabel = confirmLabel,
        cancelTestTag = YakTestTags.BAG_DETAIL_REMOVE_DRUG_CANCEL_BTN,
        confirmTestTag = YakTestTags.BAG_DETAIL_REMOVE_DRUG_CONFIRM_BTN,
        enabled = enabled,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
