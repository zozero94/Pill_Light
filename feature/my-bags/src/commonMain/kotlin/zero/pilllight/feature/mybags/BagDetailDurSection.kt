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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import zero.pilllight.core.designsystem.YakChevronRightIcon
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakDurSignalIconBadge
import zero.pilllight.core.designsystem.YakDurStatusChip
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurAlert
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurSignal

@Composable
internal fun BagDetailDurAlertSection(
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
            YakDurStatusChip(
                severity = alert.severity,
                label = typeLabel,
            )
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
internal fun DetailDrugCard(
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
internal fun BagScheduleActionButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(12.dp))
            .background(YakColors.SafeGreenTint)
            .border(1.dp, YakColors.SafeGreen.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(YakTestTags.BAG_DETAIL_EDIT_SCHEDULE_BTN),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.OnSafeGreenTint,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f, fill = false),
            )
            YakChevronRightIcon(
                tint = YakColors.OnSafeGreenTint,
                modifier = Modifier
                    .size(14.dp)
                    .clearAndSetSemantics {},
            )
        }
    }
}
