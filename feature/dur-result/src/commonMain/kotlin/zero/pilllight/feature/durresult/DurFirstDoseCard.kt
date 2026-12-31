package zero.pilllight.feature.durresult

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.FirstDoseSlot
import zero.pilllight.domain.usecase.DoseScheduleCalculator

@Composable
internal fun FirstDoseSelectionCard(
    state: DurResultUiState,
    isCompactConflictMode: Boolean,
    onSelectSlot: (FirstDoseSlot) -> Unit,
    onOpenCustomSchedule: () -> Unit,
    onOpenMixedDosageGuide: () -> Unit,
    onDismissTooltip: () -> Unit,
) {
    val cardTitle = if (isCompactConflictMode) {
        "첫 복용 시간"
    } else {
        "첫 복용을 언제 시작할까요?"
    }
    val customSelection = state.scheduleSelection as? DurScheduleSelection.Custom

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = cardTitle,
                fontSize = if (isCompactConflictMode) 15.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !state.isRegisteringAlarms, role = Role.Button) {
                        onOpenCustomSchedule()
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .testTag(YakTestTags.DUR_CUSTOM_SCHEDULE_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (customSelection != null) "수정 ›" else "직접 설정하기 ›",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = YakColors.OnSafeGreenTint,
                )
            }
        }

        AnimatedVisibility(
            visible = state.hasMixedDrugDosages,
            enter = fadeIn(tween(durationMillis = 220)) +
                expandVertically(animationSpec = tween(durationMillis = 220)),
            exit = fadeOut(tween(durationMillis = 180)) +
                shrinkVertically(animationSpec = tween(durationMillis = 200)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MixedDosageBannerShape)
                    .background(YakColors.WarnYellowTint)
                    .border(1.dp, YakColors.WarnYellow.copy(alpha = 0.45f), MixedDosageBannerShape)
                    .pointerInput(state.isRegisteringAlarms) {
                        if (!state.isRegisteringAlarms) {
                            detectTapGestures { onOpenMixedDosageGuide() }
                        }
                    }
                    .padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp)
                    .testTag(YakTestTags.DUR_MIXED_DOSAGE_BANNER),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val dangerHighlightColor = YakColors.OnDangerRedTint
                Text(
                    text = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                color = dangerHighlightColor,
                                fontWeight = FontWeight.Bold,
                            ),
                        ) {
                            append("약마다 복용 일수·횟수가 달라요.")
                        }
                        append(" 알람은 아래 일정 하나로 같이 울려요.")
                    },
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 18.sp,
                    color = YakColors.OnWarnYellowTint,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 6.dp),
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !state.isRegisteringAlarms, role = Role.Button) {
                            onOpenMixedDosageGuide()
                        }
                        .semantics { contentDescription = "개별 알람 등록 방법 안내" }
                        .testTag(YakTestTags.DUR_MIXED_DOSAGE_INFO_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    InfoCircleOutlineIcon(
                        tint = YakColors.OnWarnYellowTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        if (customSelection != null) {
            val spec = customSelection.spec
            val recurrenceText = DoseScheduleCalculator.formatRecurrenceSummary(spec)
            val timesText = spec.dailyTimesMinuteOfDay
                .joinToString(" · ") { DoseScheduleCalculator.formatMinuteOfDayKorean(it) }
            val startLabel = when (spec.startDayOffset) {
                0 -> "오늘"
                1 -> "내일"
                else -> "${spec.startDayOffset}일 뒤"
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(YakColors.SafeGreenTint)
                    .border(1.dp, YakColors.SafeGreen, RoundedCornerShape(12.dp))
                    .clickable(enabled = !state.isRegisteringAlarms, role = Role.Button) {
                        onOpenCustomSchedule()
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                val durationLabel = if (spec.isUnlimited) "무제한" else "${spec.effectiveFixedDays}일"
                Text(
                    text = "$startLabel 시작 · $recurrenceText ($timesText) · $durationLabel",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.OnSafeGreenTint,
                    lineHeight = 18.sp,
                )
            }
        }

        val rec = state.recommendation
        val options = rec?.options.orEmpty()
        val targetSlot = rec?.recommendedSlot ?: FirstDoseSlot.IMMEDIATE_CURRENT_MEAL
        val tooltipText = rec?.tooltipMessage.orEmpty()

        Column(modifier = Modifier.fillMaxWidth()) {
            AnimatedVisibility(
                visible = !isCompactConflictMode &&
                    state.isTooltipVisible &&
                    rec != null &&
                    rec.showProximityTooltip &&
                    tooltipText.isNotBlank(),
                enter = fadeIn(tween(durationMillis = 220)),
                exit = fadeOut(tween(durationMillis = 220)) +
                    shrinkVertically(
                        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onDismissTooltip() }
                        .testTag(YakTestTags.DUR_TOOLTIP_BUBBLE),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(YakColors.TrafficHousing, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "💡 $tooltipText",
                            fontSize = 12.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 18.sp,
                        )
                    }
                    if (options.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            options.forEach { opt ->
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.TopCenter,
                                ) {
                                    if (opt.slot == targetSlot) {
                                        TooltipDownArrow(color = YakColors.TrafficHousing)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { opt ->
                    val selected = state.scheduleSelection is DurScheduleSelection.Preset && opt.slot == state.selectedSlot
                    val chipsEnabled = !state.isRegisteringAlarms
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .alpha(if (chipsEnabled) 1f else 0.45f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) YakColors.SafeGreenTint else YakColors.CardInnerRowBg)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .selectable(
                                selected = selected,
                                enabled = chipsEnabled,
                                role = Role.RadioButton,
                                onClick = { onSelectSlot(opt.slot) },
                            )
                            .padding(vertical = 10.dp, horizontal = 6.dp)
                            .testTag("${YakTestTags.DUR_SLOT_CHIP_PREFIX}${opt.slot.name}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = opt.title,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) YakColors.TextPrimary else YakColors.TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = opt.subtitle,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) YakColors.OnSafeGreenTint else YakColors.TextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        if (!isCompactConflictMode) {
            state.alarmPlan?.let { plan ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(YakColors.CanvasBg, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (plan.totalDoses <= 0) {
                            "첫 복용: ${plan.firstDoseLabel} → ${plan.completionLabel}"
                        } else {
                            "첫 복용: ${plan.firstDoseLabel} → 완주: ${plan.completionLabel}"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YakColors.OnSafeGreenTint,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
internal fun DurBottomActionBar(
    state: DurResultUiState,
    onConfirmRegisterAlarms: () -> Unit,
    onRequestRegisterAllWithConflicts: () -> Unit,
    onDismissWithoutAlarms: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(YakColors.CanvasBg)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "본 앱은 의료기기가 아니며 AI 인식 및 식약처 공공데이터 기반 참고 정보입니다. 정확한 복약 지도는 의사·약사와 상담하세요.",
            fontSize = 11.sp,
            color = YakColors.TextMuted,
            textAlign = TextAlign.Center,
        )

        val regError = state.registrationError
        if (!regError.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(YakColors.DangerRedTint)
                    .border(1.dp, YakColors.DangerRed.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Text(
                    text = regError,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = YakColors.OnDangerRedTint,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        val actionsEnabled = !state.isRegisteringAlarms
        val customSpec = (state.scheduleSelection as? DurScheduleSelection.Custom)?.spec
        val isUnlimited = customSpec?.isUnlimited == true || (state.alarmPlan?.totalDoses ?: 1) <= 0
        val totalDrugCount = state.prescription?.drugs?.size ?: 0
        val includeAllLabel = when {
            state.isRegisteringWithConflicts -> "알람 저장 중..."
            isUnlimited -> "충돌 약 포함 전체 ${totalDrugCount}종 무제한 알람 켜기"
            else -> "충돌 약 포함 전체 ${totalDrugCount}종 알람 켜기"
        }
        when {
            !state.hasConflicts -> {
                val totalDays = customSpec?.effectiveFixedDays ?: state.evaluatedContent?.effectiveTotalDays
                val ctaLabel = when {
                    state.isRegisteringAlarms -> "알람 저장 중..."
                    isUnlimited -> "이대로 무제한 알람 한 번에 켜기"
                    totalDays != null && totalDays > 0 -> "이대로 ${totalDays}일치 알람 한 번에 켜기"
                    else -> "이대로 알람 한 번에 켜기"
                }
                Button(
                    onClick = onConfirmRegisterAlarms,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag(YakTestTags.DUR_REGISTER_ALARMS_BTN),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = YakColors.SafeGreen,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(ctaLabel, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
            }

            state.isEfficacyOnlyWarn -> {
                Button(
                    onClick = onConfirmRegisterAlarms,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag(YakTestTags.DUR_REGISTER_ALARMS_BTN),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = YakColors.SafeGreen,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = when {
                            state.isRegisteringAlarms -> "알람 저장 중..."
                            isUnlimited -> "주의사항 확인하고 무제한 알람 켜기"
                            else -> "주의사항 확인하고 전체 알람 켜기"
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .alpha(if (actionsEnabled) 1f else 0.45f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = actionsEnabled, role = Role.Button) { onDismissWithoutAlarms() }
                        .testTag(YakTestTags.DUR_DISMISS_WITHOUT_ALARM_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "알람 켜지 않고 닫기",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.TextMuted,
                    )
                }
            }

            state.safeDrugs.isNotEmpty() -> {
                Button(
                    onClick = onConfirmRegisterAlarms,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag(YakTestTags.DUR_REGISTER_ALARMS_BTN),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = YakColors.SafeGreen,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = when {
                            state.isRegisteringSafeOnly -> "알람 저장 중..."
                            isUnlimited -> "안전한 ${state.safeDrugs.size}종만 무제한 알람 켜기"
                            else -> "충돌 약 빼고 안전한 ${state.safeDrugs.size}종만 알람 켜기"
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
                DurIncludeConflictActionButton(
                    label = includeAllLabel,
                    hasDanger = state.hasDanger,
                    enabled = actionsEnabled,
                    minHeight = 50.dp,
                    onClick = onRequestRegisterAllWithConflicts,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .alpha(if (actionsEnabled) 1f else 0.45f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = actionsEnabled, role = Role.Button) { onDismissWithoutAlarms() }
                        .testTag(YakTestTags.DUR_DISMISS_WITHOUT_ALARM_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "알람 켜지 않고 닫기",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.TextMuted,
                    )
                }
            }

            else -> {
                DurIncludeConflictActionButton(
                    label = includeAllLabel,
                    hasDanger = state.hasDanger,
                    enabled = actionsEnabled,
                    minHeight = 56.dp,
                    onClick = onRequestRegisterAllWithConflicts,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .alpha(if (actionsEnabled) 1f else 0.45f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = actionsEnabled, role = Role.Button) { onDismissWithoutAlarms() }
                        .testTag(YakTestTags.DUR_DISMISS_WITHOUT_ALARM_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "알람 켜지 않고 닫기",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.TextMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun DurIncludeConflictActionButton(
    label: String,
    hasDanger: Boolean,
    enabled: Boolean,
    minHeight: Dp,
    onClick: () -> Unit,
) {
    val bgColor = if (hasDanger) YakColors.CardWhite else YakColors.WarnYellowTint
    val borderColor = if (hasDanger) YakColors.DangerRed else YakColors.WarnYellow
    val textColor = if (hasDanger) YakColors.OnDangerRedTint else YakColors.OnWarnYellowTint
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(bgColor)
            .border(width = 1.5.dp, color = borderColor, shape = shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag(YakTestTags.DUR_REGISTER_ALL_WITH_CONFLICTS_BTN)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun TooltipDownArrow(color: Color) {
    Spacer(
        modifier = Modifier
            .size(width = 14.dp, height = 7.dp)
            .drawWithCache {
                val topOverlap = -1.dp.toPx()
                val path = Path().apply {
                    moveTo(0f, topOverlap)
                    lineTo(size.width, topOverlap)
                    lineTo(size.width / 2f, size.height)
                    close()
                }
                onDrawBehind {
                    drawPath(path = path, color = color)
                }
            },
    )
}

@Composable
private fun InfoCircleOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokeWidth = 1.7.dp.toPx()
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val center = Offset(w * 0.50f, h * 0.50f)
            val radius = (minOf(w, h) * 0.50f) - strokeWidth * 0.7f
            val dotCenter = Offset(w * 0.50f, h * 0.30f)
            val dotRadius = strokeWidth * 0.65f
            val lineStart = Offset(w * 0.50f, h * 0.45f)
            val lineEnd = Offset(w * 0.50f, h * 0.71f)
            onDrawBehind {
                drawCircle(color = tint, radius = radius, center = center, style = stroke)
                drawCircle(color = tint, radius = dotRadius, center = dotCenter)
                drawLine(color = tint, start = lineStart, end = lineEnd, strokeWidth = strokeWidth, cap = StrokeCap.Round)
            }
        },
    )
}
