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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.PillThumbnail
import zero.pilllight.core.designsystem.YakCheckboxIcon
import zero.pilllight.core.designsystem.YakCloseIconButton
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakSingleLineInputRow
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.CardGroupId

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.CreateFolderBottomSheetContent(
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

            YakSingleLineInputRow(
                value = sheetState.name,
                onValueChange = onNameChanged,
                onClear = onClearName,
                placeholder = "폴더 이름을 입력하세요",
                inputTestTag = YakTestTags.FOLDER_NAME_INPUT,
                clearTestTag = YakTestTags.FOLDER_NAME_CLEAR_BTN,
                clearContentDescription = "폴더 이름 지우기",
                textStyle = TextStyle(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextPrimary,
                ),
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                sheetState.recommendedNames.forEach { rec ->
                    val isSelected = sheetState.name.trim() == rec
                    val recInteractionSource = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(
                                interactionSource = recInteractionSource,
                                indication = null,
                                role = Role.Button,
                            ) { onSelectRecommended(rec) }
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
                                .indication(
                                    interactionSource = recInteractionSource,
                                    indication = LocalIndication.current,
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
                            YakCheckboxIcon(
                                checked = isSelected,
                                size = 22.dp,
                            )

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

@Composable
internal fun FolderManageBottomSheetContent(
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

    YakSingleLineInputRow(
        value = state.renameInput,
        onValueChange = onRenameInput,
        placeholder = "폴더 이름을 입력하세요",
        inputTestTag = YakTestTags.FOLDER_MANAGE_NAME_INPUT,
        clearTestTag = YakTestTags.FOLDER_MANAGE_CLEAR_BTN,
        clearContentDescription = "폴더 이름 지우기",
        borderHighlighted = canSave,
        trailingContent = {
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = canSave, role = Role.Button, onClick = onSubmitRename)
                    .padding(horizontal = 10.dp)
                    .testTag(YakTestTags.FOLDER_MANAGE_SAVE_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "저장",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (canSave) YakColors.OnSafeGreenTint else YakColors.TextMuted,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        },
    )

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
