package zero.pilllight.feature.mybags

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.PillThumbnail
import zero.pilllight.core.designsystem.YakCheckBadgeIcon
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakDurSignalIconBadge
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DurSignal

@Composable
internal fun MyBagCardItem(
    card: MyBagCardUi,
    isExpanded: Boolean,
    showDragHandle: Boolean,
    isDragged: Boolean,
    isMergeHover: Boolean,
    mergeBlockReason: MergeBlockReason?,
    borderColor: Color,
    borderWidth: Dp,
    onCardClick: () -> Unit,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val effectiveExpanded = isExpanded && !isDragged
    var retainedMergeBlockReason by remember { mutableStateOf<MergeBlockReason?>(null) }
    SideEffect {
        if (isMergeHover) {
            retainedMergeBlockReason = mergeBlockReason
        }
    }
    val displayBlockReason = if (isMergeHover) mergeBlockReason else retainedMergeBlockReason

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
            val stripBg = when (displayBlockReason) {
                MergeBlockReason.CONTRAINDICATED -> YakColors.DangerRedTint
                MergeBlockReason.MIXED_ALARM -> YakColors.WarnYellowTint
                null -> YakColors.SafeGreenTint
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(stripBg)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                when (displayBlockReason) {
                    MergeBlockReason.CONTRAINDICATED -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            YakDurSignalIconBadge(
                                severity = DurSignal.DANGER,
                                size = 18.dp,
                            )
                            Text(
                                text = "병용금기 조합이라 합칠 수 없어요",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.OnDangerRedTint,
                            )
                        }
                    }

                    MergeBlockReason.MIXED_ALARM -> {
                        Text(
                            text = "알람 약과 무알람 상비약은 합칠 수 없어요",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnWarnYellowTint,
                        )
                    }

                    null -> {
                        Text(
                            text = "➕ 놓으면 한 알람 묶음으로 합쳐져요",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
                        )
                    }
                }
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
                                text = "복용 완료",
                                background = YakColors.SoftSurfaceChip,
                                textColor = YakColors.TextSecondary,
                                leadingIcon = {
                                    YakCheckBadgeIcon(
                                        size = 15.dp,
                                        containerColor = YakColors.SafeGreenTint,
                                        checkmarkColor = YakColors.OnSafeGreenTint,
                                        strokeWidth = 1.6.dp,
                                    )
                                },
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val severity = card.cautionSeverity
                    if (!card.isCompleted && severity != null && severity in listOf(DurSignal.DANGER, DurSignal.WARN)) {
                        val cautionA11y = if (severity == DurSignal.DANGER) {
                            "병용금기 주의"
                        } else {
                            "성분 또는 계열 중복 주의"
                        }
                        YakDurSignalIconBadge(
                            severity = severity,
                            size = 26.dp,
                            contentDescription = cautionA11y,
                            modifier = Modifier
                                .semantics(mergeDescendants = true) {}
                                .testTag("${YakTestTags.MY_BAGS_DUR_ICON_PREFIX}${card.cardGroupId}"),
                        )
                    }
                    Text(
                        text = "상세 ›",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.TextMuted,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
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
                        Text(
                            text = "묶인 약봉투 ${card.subGroups.size}개",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = sub.label,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = YakColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    sub.frequencyNote?.let { note ->
                                        Text(
                                            text = "($note)",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = YakColors.TextSecondary,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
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
                    if (hiddenSubCount > 0) {
                        MyBagExpandFooterButton(
                            countLabel = "묶인 약봉투 ${card.subGroups.size}개",
                            hiddenCount = hiddenSubCount,
                            unitSuffix = "개",
                            expanded = effectiveExpanded,
                            cardGroupId = card.cardGroupId,
                            onToggle = onToggleExpanded,
                        )
                    }
                }
            } else {
                // Secondary status row
                if (card.alarmEnabled || card.isCompleted) {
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
                            Text(
                                text = "포함된 약 ${card.allDrugs.size}종",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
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
                        if (hiddenDrugCount > 0) {
                            MyBagExpandFooterButton(
                                countLabel = "포함된 약 ${card.allDrugs.size}종",
                                hiddenCount = hiddenDrugCount,
                                unitSuffix = "종",
                                expanded = effectiveExpanded,
                                cardGroupId = card.cardGroupId,
                                onToggle = onToggleExpanded,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MyBagExpandFooterButton(
    countLabel: String,
    hiddenCount: Int,
    unitSuffix: String,
    expanded: Boolean,
    cardGroupId: CardGroupId,
    onToggle: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(YakColors.SafeGreenTint)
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
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (expanded) "접기 ▴" else "+ ${hiddenCount}${unitSuffix} 더 보기 ▾",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.OnSafeGreenTint,
        )
    }
}

@Composable
private fun StatusBadge(
    text: String,
    background: Color,
    textColor: Color,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        if (leadingIcon != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leadingIcon()
                Text(
                    text = text,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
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
