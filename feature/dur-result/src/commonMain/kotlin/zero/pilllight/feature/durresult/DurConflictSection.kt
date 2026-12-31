package zero.pilllight.feature.durresult

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakDurSignalIconBadge
import zero.pilllight.core.designsystem.YakDurStatusChip
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.designsystem.YakTrafficLightEmblem
import zero.pilllight.core.model.BagScanStage
import zero.pilllight.core.model.DurAlert
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurSignal

private val DurBadgeBg = Color(0xFF7FFC97)
private val DurBadgeText = Color(0xFF005320)
internal const val LOTTIE_ASPECT_RATIO = 480f / 220f
@Composable
internal fun DurResultTopHeader(
    onQuickAddClick: () -> Unit,
    showQuickAdd: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YakTrafficLightEmblem()

        if (showQuickAdd) {
            val plusColor = YakColors.TextPrimary
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onQuickAddClick() }
                    .semantics { contentDescription = "약 추가" }
                    .testTag(YakTestTags.DUR_QUICK_ADD_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(16.dp)) {
                    val stroke = 2.dp.toPx()
                    drawLine(
                        color = plusColor,
                        start = Offset(size.width / 2f, 0f),
                        end = Offset(size.width / 2f, size.height),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = plusColor,
                        start = Offset(0f, size.height / 2f),
                        end = Offset(size.width, size.height / 2f),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

@Composable
internal fun DualConflictTrafficHousing(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(YakColors.TrafficHousing, RoundedCornerShape(999.dp))
            .border(1.dp, YakColors.TrafficHousingBorder, RoundedCornerShape(999.dp))
            .semantics { contentDescription = "병용금기 및 주의 신호등" }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YakDurSignalIconBadge(
            severity = DurSignal.DANGER,
            size = 54.dp,
            orbFraction = 0.82f,
        )
        YakDurSignalIconBadge(
            severity = DurSignal.WARN,
            size = 54.dp,
            orbFraction = 0.82f,
        )
        Box(
            modifier = Modifier.size(54.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(YakColors.SocketDim, CircleShape),
            )
        }
    }
}

@Composable
internal fun DurAnalyzingCopy(
    stage: BagScanStage = BagScanStage.INITIAL,
) {
    val pulseTransition = rememberInfiniteTransition(label = "dur_pulse_dot")
    val dotScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dur_pulse_scale",
    )
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dur_pulse_alpha",
    )

    AnimatedContent(
        targetState = stage,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
        label = "dur_analyzing_copy",
    ) { currentStage ->
        val isDeepScan = currentStage == BagScanStage.DEEP_REANALYSIS
        val headline = if (isDeepScan) {
            "흐린 글씨가 있어\n더 꼼꼼히 다시 읽고 있어요"
        } else {
            "신호등을 돌려 안전한지\n확인하고 있어요"
        }
        val subtitle = if (isDeepScan) {
            "정확한 확인을 위해 조금 더 걸려요"
        } else {
            "먹고 있는 상비약·영양제와 성분 충돌 대조 중..."
        }
        val badgeText = if (isDeepScan) "정밀 재확인 중" else "식약처 DUR 실시간 검사 중"
        val badgeBg = if (isDeepScan) YakColors.WarnYellowTint else DurBadgeBg
        val badgeInk = if (isDeepScan) YakColors.OnWarnYellowTint else DurBadgeText
        val badgeDot = if (isDeepScan) YakColors.OnWarnYellowTint else YakColors.SafeGreenDark

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = headline,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YakColors.TextPrimary,
                lineHeight = 32.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = subtitle,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(24.dp))
            Row(
                modifier = Modifier
                    .background(badgeBg, RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .scale(dotScale)
                        .alpha(dotAlpha)
                        .background(badgeDot, CircleShape),
                )
                Text(
                    text = badgeText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeInk,
                )
            }
        }
    }
}

@Composable
internal fun DurScanErrorCard(
    message: String,
    onRetryClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "약봉투를 다시 확인해 주세요",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            fontSize = 14.sp,
            color = YakColors.TextSecondary,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Button(
            onClick = onRetryClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag(YakTestTags.DUR_RETRY_CAPTURE_BTN),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = YakColors.SafeGreen,
                contentColor = Color.White,
            ),
        ) {
            Text("다시 촬영하기", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
internal fun DurHeadlineBlock(state: DurResultUiState) {
    val headline = when {
        state.hasConflicts -> "잠깐! 확인이 필요한 약이 ${state.conflictingDrugCount}개 있어요"
        state.unverifiedDrugCount > 0 -> "등록된 약과 확인된 충돌은 없어요"
        else -> "안심하고 함께 드셔도 돼요"
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = headline,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            color = YakColors.TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag(YakTestTags.DUR_SIGNAL_HEADLINE),
        )
        if (!state.hasConflicts) {
            val subtitle = if (state.unverifiedDrugCount > 0) {
                "식약처 미확인 약품(${state.unverifiedDrugCount}종)은 약봉투 복약안내나 약사에게 한 번 더 확인해 주세요"
            } else {
                "먹고 있는 상비약·영양제와 부딪히는 성분이 없어요"
            }
            Text(
                text = subtitle,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        } else if (state.isEfficacyOnlyWarn) {
            Text(
                text = "같은 계열 약이 ${state.durResult.alerts.size}건 겹쳐요. 처방받은 약이라면 주의사항만 확인하세요",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun DurConflictCard(
    alert: DurAlert,
    modifier: Modifier = Modifier,
) {
    val isDanger = alert.severity == DurSignal.DANGER
    val headerBg = if (isDanger) YakColors.DangerRedTint else YakColors.WarnYellowTint
    val badgeText = when {
        isDanger -> "병용금기 · 함께 복용 금지"
        alert.type == DurAlertType.EFFICACY_DUPLICATE -> "효능중복 · 주의"
        else -> "성분중복 · 주의"
    }
    val connector = if (isDanger) "↔" else "+"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBg)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YakDurStatusChip(
                severity = alert.severity,
                label = badgeText,
                containerColor = YakColors.CardWhite,
                borderColor = YakColors.BorderSubtle,
                fontSize = 12.sp,
                horizontalPadding = 10.dp,
                verticalPadding = 5.dp,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DurComparisonDrugBox(
                sourceLabel = "새 약봉투",
                isNewBag = true,
                drugName = alert.newDrugName,
                ingredientName = alert.newDrugIngredientName,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(1.dp)
                        .background(YakColors.DividerSubtle),
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (isDanger) YakColors.DangerRedTint else YakColors.CardInnerRowBg)
                        .border(
                            width = 1.dp,
                            color = if (isDanger) YakColors.DangerRed.copy(alpha = 0.35f) else YakColors.BorderSubtle,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = connector,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isDanger) YakColors.OnDangerRedTint else YakColors.TextSecondary,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(1.dp)
                        .background(YakColors.DividerSubtle),
                )
            }

            DurComparisonDrugBox(
                sourceLabel = if (alert.isIntraPrescription) "새 약봉투" else "복용 중",
                isNewBag = alert.isIntraPrescription,
                drugName = alert.conflictingDrugName,
                ingredientName = alert.conflictingDrugIngredientName,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(YakColors.DividerSubtle),
            )

            Text(
                text = alert.reason,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                lineHeight = 20.sp,
            )
        }
    }
}

@Composable
private fun DurComparisonDrugBox(
    sourceLabel: String,
    isNewBag: Boolean,
    drugName: String,
    ingredientName: String,
) {
    val cleanName = drugName.trim()
    val subIngredient = extractDistinctIngredientSubtitle(cleanName, ingredientName)
    val chipBg = if (isNewBag) YakColors.SafeGreenTint else YakColors.SoftSurfaceChip
    val chipText = if (isNewBag) YakColors.OnSafeGreenTint else YakColors.TextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(YakColors.CardInnerRowBg)
            .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = 68.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(chipBg)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = sourceLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = chipText,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = cleanName,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                lineHeight = 20.sp,
            )
            if (subIngredient != null) {
                Text(
                    text = subIngredient,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = YakColors.TextSecondary,
                    lineHeight = 18.sp,
                )
            }
        }
    }
}

private val INGREDIENT_DEDUPE_REGEX = Regex("[\\s·(),/-]")

internal fun extractDistinctIngredientSubtitle(name: String, ingredientName: String): String? {
    val cleanName = name.trim()
    val cleanIngredient = ingredientName.trim()
    if (cleanIngredient.isBlank()) return null
    val compactName = cleanName.replace(INGREDIENT_DEDUPE_REGEX, "").lowercase()
    val compactIngredient = cleanIngredient.replace(INGREDIENT_DEDUPE_REGEX, "").lowercase()
    return if (compactName.contains(compactIngredient)) null else cleanIngredient
}
