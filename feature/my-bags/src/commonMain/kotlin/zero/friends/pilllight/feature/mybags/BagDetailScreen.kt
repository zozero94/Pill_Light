package zero.friends.pilllight.feature.mybags

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.friends.pilllight.core.designsystem.PillThumbnail
import zero.friends.pilllight.core.designsystem.YakAnimatedBottomSheet
import zero.friends.pilllight.core.designsystem.YakChevronDownIcon
import zero.friends.pilllight.core.designsystem.YakCloseIconButton
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakCustomScheduleScreen
import zero.friends.pilllight.core.designsystem.YakEditPencilIcon
import zero.friends.pilllight.core.designsystem.YakInputClearButton
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.CustomScheduleSpec
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.DurSignal
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator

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
                .statusBarsPadding()
                .navigationBarsPadding()
                .then(
                    if (state.sheetState !is BagDetailSheetState.Hidden) {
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
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onIntent(BagDetailIntent.NavigateBack) }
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
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(
                                enabled = !state.isMutating,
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

                // 2. Live DUR Alert Banner (strictly #1F2937 ink on #FEF9C3 yellow!)
                if (state.durAlerts.isNotEmpty()) {
                    val hasDanger = state.durAlerts.any { it.severity == DurSignal.DANGER }
                    val isIntraOnly = state.durAlerts.all { it.isIntraPrescription }
                    val bg = if (hasDanger) YakColors.DangerRedTint else YakColors.WarnYellowTint
                    val ink = if (hasDanger) YakColors.OnDangerRedTint else YakColors.OnWarnYellowTint
                    val firstAlert = state.durAlerts.first()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(bg)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = when {
                                hasDanger && isIntraOnly -> "⚠ 이 약봉투 안에 함께 드시면 안 되는 약이 있어요"
                                hasDanger -> "⚠ 복용 중인 약과 함께 드시면 안 돼요"
                                isIntraOnly -> "⚠ 이 약봉투 안에 성분이 겹치는 약이 있어요"
                                else -> "⚠ 복용 중인 약과 확인이 필요해요"
                            },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ink,
                        )
                        Text(
                            text = "${firstAlert.newDrugName} + ${firstAlert.conflictingDrugName}" +
                                if (state.durAlerts.size > 1) " 외 ${state.durAlerts.size - 1}건" else "",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = ink,
                        )
                    }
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
                                    uncheckedTrackColor = YakColors.BorderSubtle,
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

                            if (state.totalDoses > 0) {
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
                                        text = "${state.remainingDoses}/${state.totalDoses}포 남음",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = YakColors.OnSafeGreenTint,
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.lastTakenLabel ?: "필요할 때 드시면 기록해 주세요",
                                    fontSize = 13.sp,
                                    color = YakColors.TextSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(YakColors.SafeGreenTint)
                                        .clickable(enabled = !state.isMutating, role = Role.Button) {
                                            onIntent(BagDetailIntent.TakePrnDose)
                                        }
                                        .testTag(YakTestTags.BAG_DETAIL_PRN_TAKE_BTN)
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "1회 먹음",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = YakColors.OnSafeGreenTint,
                                    )
                                }
                            }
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
                        DetailDrugCard(drug = med.drug)
                    }

                    if (!state.isCompleted) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(YakColors.CardWhite)
                                .border(1.dp, YakColors.SafeGreen.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                .clickable(enabled = !state.isMutating, role = Role.Button) {
                                    onIntent(BagDetailIntent.OpenAddDrugSearch)
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .testTag(YakTestTags.BAG_DETAIL_ADD_DRUG_BTN),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "+ 약 추가하기",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.OnSafeGreenTint,
                            )
                        }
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
                if (state.isCompleted) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(YakColors.DangerRedTint)
                            .clickable(enabled = !state.isMutating, role = Role.Button) {
                                onIntent(BagDetailIntent.OpenDeleteConfirm)
                            }
                            .testTag(YakTestTags.BAG_DETAIL_DELETE_BTN),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "영구 삭제",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnDangerRedTint,
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(YakColors.DangerRedTint)
                            .clickable(enabled = !state.isMutating, role = Role.Button) {
                                onIntent(BagDetailIntent.CompleteGroup)
                            }
                            .testTag(YakTestTags.BAG_DETAIL_COMPLETE_BTN),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "복용 완료로 이동",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnDangerRedTint,
                        )
                    }
                }
            }
        }

        // Animated Modal Bottom Sheets (Rename / SelectFolder / ConfirmDelete)
        val activeBottomSheet = state.sheetState.takeUnless {
            it is BagDetailSheetState.Hidden || it is BagDetailSheetState.EditSchedule
        }
        YakAnimatedBottomSheet(
            sheetData = activeBottomSheet,
            onDismiss = { onIntent(BagDetailIntent.DismissSheet) },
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

                BagDetailSheetState.ConfirmDelete -> {
                    ConfirmDeleteSheetContent(
                        onConfirm = { onIntent(BagDetailIntent.ConfirmDeletePermanently) },
                        onDismiss = { onIntent(BagDetailIntent.DismissSheet) },
                    )
                }

                BagDetailSheetState.Hidden,
                BagDetailSheetState.EditSchedule,
                -> Unit
            }
        }

        // Fullscreen Custom Schedule Editor
        if (state.sheetState is BagDetailSheetState.EditSchedule) {
            val defaultDaily = state.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
            val fallbackTimes = DoseScheduleCalculator.defaultTimesForDailyCount(defaultDaily)
            val initialSpec = state.savedScheduleSpec ?: CustomScheduleSpec(
                startDayOffset = 0,
                dailyTimesMinuteOfDay = fallbackTimes,
                totalDays = (state.totalDoses / defaultDaily)
                    .coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS),
            )
            YakCustomScheduleScreen(
                todayEpochDay = state.todayEpochDay,
                initialSpec = initialSpec,
                onApply = { spec -> onIntent(BagDetailIntent.ApplySchedule(spec)) },
                onBack = { onIntent(BagDetailIntent.DismissSheet) },
            )
        }
    }
}

@Composable
private fun DetailDrugCard(drug: DrugSummary) {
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(YakColors.CardInnerRowBg)
            .border(
                width = 1.5.dp,
                color = if (input.isNotEmpty()) YakColors.SafeGreen else YakColors.BorderSubtle,
                shape = RoundedCornerShape(14.dp),
            )
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = input,
            onValueChange = onInputChange,
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, color = YakColors.TextPrimary),
            cursorBrush = SolidColor(YakColors.SafeGreen),
            modifier = Modifier
                .weight(1f)
                .testTag(YakTestTags.BAG_DETAIL_RENAME_INPUT),
            decorationBox = { inner ->
                if (input.isEmpty()) {
                    Text(
                        text = "약봉투 이름을 입력하세요",
                        fontSize = 15.sp,
                        color = YakColors.TextMuted,
                    )
                }
                inner()
            },
        )
        if (input.isNotEmpty()) {
            YakInputClearButton(
                onClick = { onInputChange("") },
                contentDescription = "약봉투 이름 지우기",
                modifier = Modifier.testTag(YakTestTags.BAG_DETAIL_RENAME_CLEAR_BTN),
            )
        }
    }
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
private fun ConfirmDeleteSheetContent(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Text("정말 삭제할까요?", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = YakColors.TextPrimary)
    Text(
        text = "삭제하면 복용 기록과 약봉투 정보를 되돌릴 수 없어요.",
        fontSize = 13.5.sp,
        color = YakColors.TextSecondary,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 50.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(YakColors.SoftSurfaceChip)
                .clickable(role = Role.Button, onClick = onDismiss)
                .testTag(YakTestTags.BAG_DETAIL_DELETE_CANCEL_BTN),
            contentAlignment = Alignment.Center,
        ) {
            Text("취소", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = YakColors.TextSecondary)
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 50.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(YakColors.DangerRed)
                .clickable(role = Role.Button, onClick = onConfirm)
                .testTag(YakTestTags.BAG_DETAIL_DELETE_CONFIRM_BTN),
            contentAlignment = Alignment.Center,
        ) {
            Text("삭제", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}
