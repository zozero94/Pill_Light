package zero.pilllight.feature.alarmalert

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakBrandIcon
import zero.pilllight.core.designsystem.YakCheckBadgeIcon
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.designsystem.yakTopSystemBarInsets
import zero.pilllight.core.model.DrugSummary

private val CardShape = RoundedCornerShape(24.dp)
private val ButtonShape = RoundedCornerShape(18.dp)
private val ChipShape = RoundedCornerShape(999.dp)

@Composable
fun AlarmAlertScreen(
    state: AlarmAlertUiState,
    onIntent: (AlarmAlertIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    // No ads are ever shown on the full-screen alarm alert screen.
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(start = 24.dp, end = 24.dp, bottom = 20.dp)
            .testTag(YakTestTags.ALARM_ALERT_ROOT),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.windowInsetsTopHeight(yakTopSystemBarInsets()))
            Spacer(modifier = Modifier.height(36.dp))

            AlarmPulseHeader(isRinging = state.phase is AlarmAlertPhase.Ringing)

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.isSnoozeTrigger) {
                    BadgeChip(
                        label = "다시 알림",
                        containerColor = YakColors.WarnYellow,
                        contentColor = YakColors.OnYellowDark,
                    )
                }
                val mealLabel = when (val phase = state.phase) {
                    is AlarmAlertPhase.Ringing -> phase.mealRelation
                    is AlarmAlertPhase.Submitting -> phase.mealRelation
                    else -> null
                }
                if (!mealLabel.isNullOrBlank()) {
                    BadgeChip(
                        label = mealLabel,
                        containerColor = YakColors.SafeGreenTint,
                        contentColor = YakColors.OnSafeGreenTint,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "복약 시간이에요",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = YakColors.TextSecondary,
                modifier = Modifier.semantics { heading() },
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = state.formattedTime.ifBlank { "지금" },
                fontSize = 36.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YakColors.TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag(YakTestTags.ALARM_ALERT_TIME_TEXT),
            )

            Spacer(modifier = Modifier.height(24.dp))

            when (val phase = state.phase) {
                AlarmAlertPhase.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = YakColors.SafeGreen)
                    }
                }

                is AlarmAlertPhase.Ringing -> {
                    AlarmDrugCard(
                        drugs = phase.drugs,
                        remainingDoseLabel = phase.remainingDoseLabel,
                        showDrugNames = phase.showDrugNames,
                        isLockedDevice = state.isLockedDevice,
                        revealEnabled = !state.isBusy,
                        onToggleVisibility = { onIntent(AlarmAlertIntent.ClickToggleDrugVisibility) },
                    )
                }

                is AlarmAlertPhase.Submitting -> {
                    AlarmDrugCard(
                        drugs = phase.drugs,
                        remainingDoseLabel = phase.remainingDoseLabel,
                        showDrugNames = phase.showDrugNames,
                        isLockedDevice = state.isLockedDevice,
                        revealEnabled = false,
                        onToggleVisibility = {},
                    )
                }

                is AlarmAlertPhase.Completed -> {
                    StatusBannerCard(
                        title = "복용을 기록했어요",
                        titleLeadingIcon = {
                            YakCheckBadgeIcon(
                                size = 22.dp,
                                containerColor = YakColors.SafeGreen,
                                checkmarkColor = Color.White,
                                strokeWidth = 2.dp,
                            )
                        },
                        subtitle = if (phase.shiftedAlarm) {
                            "최소 복용 간격을 맞춰 다음 알람을 자동으로 늦췄어요."
                        } else {
                            "오늘도 잘 챙겨 드셨어요!"
                        },
                        containerColor = YakColors.SafeGreenTint,
                        titleColor = YakColors.OnSafeGreenTint,
                        liveRegionMode = LiveRegionMode.Polite,
                    )
                }

                is AlarmAlertPhase.Snoozed -> {
                    StatusBannerCard(
                        title = "${phase.minutes}분 뒤에 다시 알려드릴게요",
                        subtitle = "원래 복약 기록 시간은 그대로 유지됩니다.",
                        containerColor = YakColors.WarnYellow,
                        titleColor = YakColors.OnYellowDark,
                        subtitleColor = YakColors.OnYellowDark,
                        liveRegionMode = LiveRegionMode.Polite,
                    )
                }

                AlarmAlertPhase.AlreadyTaken -> {
                    StatusBannerCard(
                        title = "이미 복용 완료된 시간이에요",
                        subtitle = "알람을 자동으로 닫을게요.",
                        containerColor = YakColors.CardWhite,
                        titleColor = YakColors.TextPrimary,
                        liveRegionMode = LiveRegionMode.Polite,
                    )
                }

                is AlarmAlertPhase.Error -> {
                    StatusBannerCard(
                        title = "복약 정보를 확인하지 못했어요",
                        subtitle = phase.message,
                        containerColor = YakColors.DangerRedTint,
                        titleColor = YakColors.OnDangerRedTint,
                        liveRegionMode = LiveRegionMode.Assertive,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        val canAct = state.phase is AlarmAlertPhase.Ringing
        if (canAct || state.isBusy) {
            Button(
                onClick = { onIntent(AlarmAlertIntent.ClickTakeNow) },
                enabled = canAct,
                shape = ButtonShape,
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = YakColors.SafeGreen,
                    contentColor = Color.White,
                    disabledBackgroundColor = YakColors.SafeGreen.copy(alpha = 0.55f),
                    disabledContentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .testTag(YakTestTags.ALARM_ALERT_TAKE_NOW_BTN),
            ) {
                if (state.isBusy) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(22.dp),
                    )
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        YakCheckBadgeIcon(
                            size = 22.dp,
                            containerColor = Color.White.copy(alpha = 0.22f),
                            checkmarkColor = Color.White,
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = "방금 먹었어요",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                state.snoozeChoices.forEach { minutes ->
                    val isDefault = minutes == state.defaultSnoozeMinutes
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(ChipShape)
                            .background(
                                if (isDefault) YakColors.WarnYellow else YakColors.CardWhite,
                            )
                            .border(
                                width = 1.dp,
                                color = if (isDefault) YakColors.WarnYellow else YakColors.BorderSubtle,
                                shape = ChipShape,
                            )
                            .clickable(
                                enabled = canAct,
                                role = Role.Button,
                                onClick = { onIntent(AlarmAlertIntent.ClickSnooze(minutes)) },
                            )
                            .padding(horizontal = 6.dp, vertical = 8.dp)
                            .testTag("${YakTestTags.ALARM_ALERT_SNOOZE_CHIP_PREFIX}$minutes"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${minutes}분 뒤",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDefault) YakColors.OnYellowDark else YakColors.TextPrimary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }

        TextButton(
            onClick = { onIntent(AlarmAlertIntent.ClickDismiss) },
            enabled = !state.isBusy,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag(YakTestTags.ALARM_ALERT_DISMISS_BTN),
        ) {
            Text(
                text = if (state.phase is AlarmAlertPhase.Error) "닫기" else "이번 알람 끄기",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextMuted,
            )
        }
    }
}

@Composable
private fun AlarmPulseHeader(isRinging: Boolean) {
    val iconSize = 80.dp
    val iconCorner = 22.dp
    val haloShape = RoundedCornerShape(24.dp)

    Box(
        modifier = Modifier.size(112.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (!isRinging) {
            YakBrandIcon(
                size = iconSize,
                cornerRadius = iconCorner,
                contentDescription = null,
            )
            return@Box
        }

        val pulseTransition = rememberInfiniteTransition(label = "alarm_pulse")
        val ring1Scale = pulseTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.42f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200),
                repeatMode = RepeatMode.Restart,
            ),
            label = "alarm_ring1_scale",
        )
        val ring1Alpha = pulseTransition.animateFloat(
            initialValue = 0.40f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200),
                repeatMode = RepeatMode.Restart,
            ),
            label = "alarm_ring1_alpha",
        )
        val ring2Scale = pulseTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.42f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200),
                repeatMode = RepeatMode.Restart,
                initialStartOffset = StartOffset(600),
            ),
            label = "alarm_ring2_scale",
        )
        val ring2Alpha = pulseTransition.animateFloat(
            initialValue = 0.40f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200),
                repeatMode = RepeatMode.Restart,
                initialStartOffset = StartOffset(600),
            ),
            label = "alarm_ring2_alpha",
        )
        val iconScale = pulseTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.07f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "alarm_pulse_scale",
        )

        Box(
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    scaleX = ring1Scale.value
                    scaleY = ring1Scale.value
                    alpha = ring1Alpha.value
                }
                .background(YakColors.SafeGreenTint, haloShape)
                .border(2.dp, YakColors.SafeGreenBright, haloShape),
        )
        Box(
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    scaleX = ring2Scale.value
                    scaleY = ring2Scale.value
                    alpha = ring2Alpha.value
                }
                .background(YakColors.SafeGreenTint, haloShape)
                .border(2.dp, YakColors.SafeGreenBright, haloShape),
        )
        YakBrandIcon(
            size = iconSize,
            cornerRadius = iconCorner,
            contentDescription = null,
            modifier = Modifier.graphicsLayer {
                scaleX = iconScale.value
                scaleY = iconScale.value
            },
        )
    }
}

@Composable
private fun BadgeChip(
    label: String,
    containerColor: Color,
    contentColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(ChipShape)
            .background(containerColor)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
        )
    }
}

@Composable
private fun AlarmDrugCard(
    drugs: List<DrugSummary>,
    remainingDoseLabel: String,
    showDrugNames: Boolean,
    isLockedDevice: Boolean,
    revealEnabled: Boolean,
    onToggleVisibility: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, CardShape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "복용할 약 ${drugs.size}종",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
            )
            Text(
                text = remainingDoseLabel,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = YakColors.OnSafeGreenTint,
            )
        }

        if (!showDrugNames) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(YakColors.CardInnerRowBg)
                    .padding(horizontal = 16.dp, vertical = 18.dp)
                    .testTag(YakTestTags.ALARM_ALERT_LOCKED_MASK),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "잠금화면 보호 중",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextPrimary,
                )
                Text(
                    text = if (isLockedDevice) {
                        "잠금을 해제하면 복용할 약 이름을 확인할 수 있어요."
                    } else {
                        "개인정보 보호를 위해 약 이름을 숨겼어요."
                    },
                    fontSize = 13.sp,
                    color = YakColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
                TextButton(
                    onClick = onToggleVisibility,
                    enabled = revealEnabled,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(YakTestTags.ALARM_ALERT_REVEAL_DRUGS_BTN),
                ) {
                    Text(
                        text = if (isLockedDevice) "잠금 해제하고 보기" else "약 이름 보기",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.OnSafeGreenTint,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(YakTestTags.ALARM_ALERT_DRUG_LIST),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                drugs.forEach { drug ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(YakColors.CardInnerRowBg)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = drug.name,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = YakColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (drug.oneLineEfficacy.isNotBlank()) {
                            Text(
                                text = drug.oneLineEfficacy,
                                fontSize = 12.sp,
                                color = YakColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBannerCard(
    title: String,
    subtitle: String,
    containerColor: Color,
    titleColor: Color,
    subtitleColor: Color = YakColors.TextSecondary,
    liveRegionMode: LiveRegionMode = LiveRegionMode.Polite,
    titleLeadingIcon: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(containerColor)
            .padding(horizontal = 24.dp, vertical = 28.dp)
            .semantics { liveRegion = liveRegionMode }
            .testTag(YakTestTags.ALARM_ALERT_COMPLETED_BANNER),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (titleLeadingIcon != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                titleLeadingIcon()
                Text(
                    text = title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = titleColor,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Text(
                text = title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = titleColor,
                textAlign = TextAlign.Center,
            )
        }
        Text(
            text = subtitle,
            fontSize = 14.sp,
            lineHeight = 1.45.em,
            color = subtitleColor,
            textAlign = TextAlign.Center,
        )
    }
}
