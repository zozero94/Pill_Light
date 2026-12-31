package zero.pilllight.feature.durresult

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.PillThumbnail
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakDurStatusChip
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.DrugOrigin
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurSignal

@Composable
internal fun ScannedDrugCard(
    drug: DrugSummary,
    actionsEnabled: Boolean = true,
    editEnabled: Boolean = actionsEnabled,
    onEditClick: () -> Unit,
    onRemoveClick: () -> Unit,
) {
    val origin = drug.origin
    val isUnverifiedOcr = origin == DrugOrigin.UnverifiedOcr
    val normalizedClass = drug.drugClass.trim()
    val subtitleText = when (origin) {
        DrugOrigin.ManualCustom -> "성분 정보가 없어 성분 충돌 확인은 건너뛰어요"
        DrugOrigin.UnverifiedOcr -> {
            if (drug.oneLineEfficacy.isBlank() || drug.oneLineEfficacy.startsWith("처방약 (약봉투")) {
                "봉투에 적힌 약 이름과 같은지 확인해 주세요"
            } else if (drug.oneLineEfficacy.trim() == normalizedClass) {
                ""
            } else {
                drug.oneLineEfficacy.trim()
            }
        }
        DrugOrigin.MfdsVerified,
        DrugOrigin.HealthFunctionalFood,
        -> if (drug.oneLineEfficacy.trim() == normalizedClass) "" else drug.oneLineEfficacy.trim()
    }
    val neutralBadge: Pair<String, String>? = when (origin) {
        DrugOrigin.UnverifiedOcr -> null
        DrugOrigin.ManualCustom -> "직접 입력" to "${YakTestTags.DUR_MANUAL_BADGE_PREFIX}${drug.itemSeq}"
        DrugOrigin.MfdsVerified,
        DrugOrigin.HealthFunctionalFood,
        -> normalizedClass.takeIf { it.isNotBlank() }?.let {
            it to "${YakTestTags.DUR_DRUG_CLASS_CHIP_PREFIX}${drug.itemSeq}"
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
            .border(
                width = if (isUnverifiedOcr) 1.5.dp else 1.dp,
                color = if (isUnverifiedOcr) YakColors.WarnYellow else YakColors.BorderSubtle,
                shape = RoundedCornerShape(20.dp),
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PillThumbnail(
            imageUrl = drug.pillImageUrl,
            contentDescription = drug.name,
            drugName = drug.name,
            containerColor = when (origin) {
                DrugOrigin.UnverifiedOcr -> YakColors.WarnYellowTint
                DrugOrigin.ManualCustom -> YakColors.CardInnerRowBg
                DrugOrigin.MfdsVerified,
                DrugOrigin.HealthFunctionalFood,
                -> YakColors.SafeGreenTintSoft
            },
            modifier = Modifier
                .size(52.dp)
                .then(
                    if (isUnverifiedOcr) {
                        Modifier.border(1.dp, YakColors.WarnYellow, RoundedCornerShape(14.dp))
                    } else {
                        Modifier
                    },
                ),
            cornerRadius = 14.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isUnverifiedOcr) {
                YakDurStatusChip(
                    severity = DurSignal.WARN,
                    label = "식약처 미확인",
                    fontSize = 11.sp,
                    modifier = Modifier
                        .padding(bottom = 2.dp)
                        .testTag("${YakTestTags.DUR_UNVERIFIED_BADGE_PREFIX}${drug.itemSeq}"),
                )
            } else if (neutralBadge != null) {
                Box(
                    modifier = Modifier
                        .padding(bottom = 2.dp)
                        .background(YakColors.SoftSurfaceChip, RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag(neutralBadge.second),
                ) {
                    Text(
                        text = neutralBadge.first,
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
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitleText.isNotBlank()) {
                Text(
                    text = subtitleText,
                    fontSize = 13.sp,
                    color = YakColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val caution = drug.cautionTag
            if (!caution.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .background(YakColors.WarnYellowTint, RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = caution,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YakColors.OnWarnYellowTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (isUnverifiedOcr) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .alpha(if (editEnabled) 1f else 0.45f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(YakColors.SafeGreenTint)
                        .clickable(enabled = editEnabled, role = Role.Button) { onEditClick() }
                        .semantics { contentDescription = "${drug.name} 검색해서 수정" }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("${YakTestTags.DUR_EDIT_DRUG_BTN_PREFIX}${drug.itemSeq}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "수정",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.OnSafeGreenTint,
                        maxLines = 1,
                    )
                }
                RemoveRecognizedDrugButton(drug = drug, enabled = actionsEnabled, onRemoveClick = onRemoveClick)
            }
        } else {
            RemoveRecognizedDrugButton(drug = drug, enabled = actionsEnabled, onRemoveClick = onRemoveClick)
        }
    }
}


@Composable
private fun RemoveRecognizedDrugButton(
    drug: DrugSummary,
    enabled: Boolean = true,
    onRemoveClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(10.dp))
            .background(YakColors.CardInnerRowBg)
            .clickable(enabled = enabled, role = Role.Button) { onRemoveClick() }
            .semantics { contentDescription = "${drug.name} 목록에서 제외" }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("${YakTestTags.DUR_REMOVE_DRUG_BTN_PREFIX}${drug.itemSeq}"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "제외",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.TextSecondary,
            maxLines = 1,
        )
    }
}
