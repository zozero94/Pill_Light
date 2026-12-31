package zero.pilllight.feature.medicinesearch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.PillThumbnail
import zero.pilllight.core.designsystem.YakCloseIconButton
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakSingleLineInputRow
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.DrugSummary

@Composable
internal fun ManualAddBottomSheetContent(
    sheet: ManualAddSheetState.Visible,
    isReplaceMode: Boolean,
    enabled: Boolean,
    onInputChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = if (isReplaceMode) "약 이름 직접 바꾸기" else "약 이름 직접 추가"
    val ctaLabel = if (isReplaceMode) "이 이름으로 바꾸기" else "이 이름으로 추가하기"
    val hint = sheet.validationHint
    val isWarningHint = hint.isWarning
    val hintMessage = when (hint) {
        ManualNameValidationHint.Empty -> "2글자 이상 완성된 이름으로 입력해 주세요"
        ManualNameValidationHint.TooShort -> "한 글자만 더 입력해 주세요"
        ManualNameValidationHint.IncompleteJamo -> "초성·모음만 있는 글자는 등록할 수 없어요"
        ManualNameValidationHint.SymbolOnly -> "기호만으로는 등록할 수 없어요"
        is ManualNameValidationHint.Valid -> "'${hint.normalizedName}' 이름으로 등록돼요"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            color = YakColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        YakCloseIconButton(
            onClick = onDismiss,
            enabled = enabled,
            tint = YakColors.TextPrimary,
            modifier = Modifier.testTag(YakTestTags.SEARCH_MANUAL_SHEET_CLOSE_BTN),
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        YakSingleLineInputRow(
            value = sheet.input,
            onValueChange = onInputChange,
            onClear = onClear,
            enabled = enabled,
            placeholder = "예: 해외직구 비타민D",
            inputTestTag = YakTestTags.SEARCH_MANUAL_SHEET_INPUT,
            clearTestTag = YakTestTags.SEARCH_MANUAL_SHEET_CLEAR_BTN,
            clearContentDescription = "약 이름 지우기",
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isWarningHint) {
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(6.dp))
                        .background(YakColors.WarnYellowTint)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = hintMessage,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.OnWarnYellowTint,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = hintMessage,
                    fontSize = 12.sp,
                    fontWeight = if (hint is ManualNameValidationHint.Valid) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (hint is ManualNameValidationHint.Valid) YakColors.OnSafeGreenTint else YakColors.TextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = "${sheet.input.length}/$MAX_QUERY_LENGTH",
                fontSize = 12.sp,
                color = YakColors.TextMuted,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .semantics {
                        contentDescription = "${MAX_QUERY_LENGTH}자 중 ${sheet.input.length}자 입력"
                    },
            )
        }
    }

    SearchNoticeBanner(notice = sheet.notice)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(NoticeCardShape)
            .background(YakColors.SoftSurfaceChip)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "ℹ️",
            fontSize = 12.5.sp,
            modifier = Modifier.clearAndSetSemantics {},
        )
        Text(
            text = "성분 정보가 없어 성분 충돌 확인은 건너뛰어요",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = YakColors.TextSecondary,
        )
    }

    Button(
        onClick = onSubmit,
        enabled = enabled && sheet.canSubmit,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(YakTestTags.SEARCH_MANUAL_SHEET_SUBMIT_BTN),
        shape = RoundedCornerShape(14.dp),
        elevation = ButtonDefaults.elevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
        ),
        colors = ButtonDefaults.buttonColors(
            backgroundColor = YakColors.SafeGreen,
            contentColor = Color.White,
            disabledBackgroundColor = YakColors.BorderSubtle,
            disabledContentColor = YakColors.TextMuted,
        ),
    ) {
        Text(
            text = ctaLabel,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun MedicineSearchResultRow(
    drug: DrugSummary,
    isReplaceMode: Boolean,
    enabled: Boolean,
    onActionClick: () -> Unit,
) {
    val normalizedClass = drug.drugClass.trim()
    val detailText = remember(drug.ingredientName, drug.oneLineEfficacy, normalizedClass) {
        val ingredient = drug.ingredientName.trim()
        val efficacy = drug.oneLineEfficacy.trim()
        when {
            efficacy == normalizedClass -> ingredient
            ingredient.isNotEmpty() && efficacy.isNotEmpty() -> "$ingredient · $efficacy"
            ingredient.isNotEmpty() -> ingredient
            else -> efficacy
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, YakColors.BorderSubtle, ResultCardShape)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillThumbnail(
            imageUrl = drug.pillImageUrl,
            contentDescription = drug.name,
            containerColor = YakColors.CanvasBg,
            modifier = Modifier
                .size(44.dp)
                .clearAndSetSemantics {},
            drugName = drug.name,
            cornerRadius = 10.dp,
            enableZoomOnClick = false,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (normalizedClass.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .background(YakColors.SoftSurfaceChip, ResultChipShape)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = normalizedClass,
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detailText.isNotBlank()) {
                Text(
                    text = detailText,
                    fontSize = 12.sp,
                    color = YakColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        SearchActionPillButton(
            label = if (isReplaceMode) "선택" else "+ 추가",
            onClickLabel = if (isReplaceMode) "${drug.name} 선택" else "${drug.name} 추가",
            enabled = enabled,
            isPrimaryEmphasis = false,
            testTag = "${YakTestTags.SEARCH_RESULT_ADD_PREFIX}${drug.itemSeq}",
            onClick = onActionClick,
        )
    }
}

@Composable
internal fun ManualAddDrugCard(
    drugName: String,
    isReplaceMode: Boolean,
    enabled: Boolean,
    onActionClick: () -> Unit,
) {
    val actionHeader = if (isReplaceMode) {
        "입력한 이름으로 직접 바꾸기"
    } else {
        "입력한 이름으로 직접 추가"
    }
    val actionLabel = if (isReplaceMode) "선택" else "+ 추가"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ResultCardShape)
            .background(YakColors.CardInnerRowBg)
            .border(1.dp, YakColors.BorderSubtle, ResultCardShape)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = actionHeader,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.OnSafeGreenTint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = drugName,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "성분 정보 없이 이름으로만 등록해요",
                fontSize = 12.sp,
                color = YakColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SearchActionPillButton(
            label = actionLabel,
            onClickLabel = "$drugName $actionHeader",
            enabled = enabled,
            isPrimaryEmphasis = true,
            testTag = YakTestTags.SEARCH_MANUAL_ADD_BTN,
            onClick = onActionClick,
        )
    }
}
