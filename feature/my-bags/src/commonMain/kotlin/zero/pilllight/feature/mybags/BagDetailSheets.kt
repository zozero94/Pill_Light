package zero.pilllight.feature.mybags

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakCloseIconButton
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakSingleLineInputRow
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.BagFolder
import zero.pilllight.core.model.FolderId

@Composable
internal fun RenameBagTitleSheetContent(
    input: String,
    onInputChange: (String) -> Unit,
    onSave: () -> Unit,
) {
    Text(
        text = "약봉투 이름 수정",
        fontSize = 18.sp,
        fontWeight = FontWeight.ExtraBold,
        color = YakColors.TextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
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
internal fun SelectBagFolderSheetContent(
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
internal fun ConfirmDeleteSheetContent(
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
internal fun ConfirmRemoveDrugSheetContent(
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
