package zero.pilllight.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakCloseIconButton
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.ALLOWED_ALARM_SNOOZE_MINUTES
import zero.pilllight.core.model.AlarmSound
import zero.pilllight.core.model.BuiltInAlarmSound

private val PRIVACY_POLICY_SUMMARY_ITEMS = listOf(
    "복약 기록·약봉투·알람 내역은 기기 내부 DB에만 저장됩니다.",
    "촬영한 약봉투 사진은 약 이름 추출을 위해 Google Gemini API(국외 서버 포함)로 일시 전송된 뒤 저장되지 않고 즉시 폐기됩니다.",
    "부정 호출 방지와 일일 무료 스캔 한도 확인을 위해 모든 API 요청 시 Cloudflare Workers(D1)에서 비식별 설치 식별자(X-Device-Id)와 네트워크 해시값을 처리합니다.",
    "인식률 개선을 위해 개인정보를 제외한 미매칭·자동·수동 교정 약 이름 문자열이 Cloudflare D1에 최대 90일간 보관될 수 있습니다.",
    "오류 진단·이용 통계(Firebase)만 비식별 처리하며, 약 이름·성분·처방 사진은 통계에 포함되지 않습니다.",
)

private val DATA_SOURCE_DISCLAIMER_ITEMS = listOf(
    "본 앱은 질병의 진단·치료·예방을 위한 의료기기가 아닙니다.",
    "의약품 기본 정보·낱알 식별·병용금기(DUR) 데이터는 식품의약품안전처 공공데이터를 기반으로 제공합니다.",
    "사진 인식 결과와 복용 알림 추천은 참고용 정보이며 오인식 가능성이 있습니다.",
    "정확한 복용량·병용 가능 여부는 처방 의사 또는 조제 약사와 반드시 상담하세요.",
)

@Composable
internal fun ColumnScope.BatteryOptimizationGuideSheetContent(
    isAlreadyUnrestricted: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetHeaderWithClose(
        title = if (isAlreadyUnrestricted) {
            "배터리 제한이 이미 해제돼 있어요"
        } else {
            "배터리 절전 제한을 풀어주세요"
        },
        onDismiss = onDismiss,
    )

    Text(
        text = if (isAlreadyUnrestricted) {
            "절전 모드에서도 복약 알림이 안정적으로 동작하도록 설정되어 있어요."
        } else {
            "절전 모드가 켜져 있으면 복약 알림이 늦게 울릴 수 있어요."
        },
        fontSize = 14.sp,
        lineHeight = 1.48.em,
        color = YakColors.TextSecondary,
    )

    if (!isAlreadyUnrestricted) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(YakColors.CanvasBg)
                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            GuideStepRow(
                stepNumber = "1",
                text = buildAnnotatedString { append("아래 버튼을 눌러 앱 정보를 여세요") },
            )
            GuideStepRow(
                stepNumber = "2",
                text = buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("[배터리]") }
                    append(" → ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("[제한 없음]") }
                    append("을 선택하세요")
                },
            )
        }

        Text(
            text = "설정에서 변경한 뒤 앱으로 돌아오면 상태가 자동으로 갱신돼요.",
            fontSize = 12.sp,
            lineHeight = 1.45.em,
            color = YakColors.TextMuted,
        )

        SheetConfirmButton(
            label = "앱 설정 열기",
            onClick = onOpenSettings,
            minHeight = 56.dp,
            testTag = YakTestTags.SETTINGS_BATTERY_SHEET_OPEN_BTN,
        )
    } else {
        SheetConfirmButton(
            label = "닫기",
            onClick = onDismiss,
            minHeight = 52.dp,
        )
    }
}

@Composable
private fun GuideStepRow(
    stepNumber: String,
    text: AnnotatedString,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)
                .clip(CircleShape)
                .background(YakColors.SafeGreen)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stepNumber,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
        Text(
            text = text,
            fontSize = 14.5.sp,
            lineHeight = 1.42.em,
            color = YakColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun ColumnScope.SimplePermissionGuideSheetContent(
    title: String,
    description: String,
    isAlreadyGranted: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetHeaderWithClose(title = title, onDismiss = onDismiss)
    Text(
        text = description,
        fontSize = 14.sp,
        lineHeight = 1.48.em,
        color = YakColors.TextSecondary,
    )
    if (isAlreadyGranted) {
        SheetConfirmButton(label = "닫기", onClick = onDismiss)
    } else {
        SheetConfirmButton(label = "설정으로 이동", onClick = onOpenSettings, minHeight = 56.dp)
    }
}

@Composable
internal fun ColumnScope.AlarmSoundPickerSheetContent(
    selectedSound: AlarmSound,
    supportsDeviceRingtonePicker: Boolean,
    onSelectSound: (AlarmSound) -> Unit,
    onClickDeviceRingtone: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetHeaderWithClose(title = "알람음 선택", onDismiss = onDismiss)
    Text(
        text = "항목을 누르면 바로 미리 들을 수 있어요.",
        fontSize = 13.sp,
        color = YakColors.TextMuted,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SoundOptionRow(
            title = "기기 기본음",
            subtitle = "휴대폰에 설정된 기본 알림·알람음",
            selected = selectedSound is AlarmSound.SystemDefault,
            testTag = "${YakTestTags.SETTINGS_ALARM_SOUND_OPTION_PREFIX}default",
            onClick = { onSelectSound(AlarmSound.SystemDefault) },
        )
        BuiltInAlarmSound.entries.forEach { preset ->
            SoundOptionRow(
                title = preset.displayName,
                subtitle = preset.subtitle,
                selected = selectedSound == AlarmSound.BuiltIn(preset),
                testTag = "${YakTestTags.SETTINGS_ALARM_SOUND_OPTION_PREFIX}${preset.resourceKey}",
                onClick = { onSelectSound(AlarmSound.BuiltIn(preset)) },
            )
        }
        SoundOptionRow(
            title = "진동만",
            subtitle = "소리 없이 진동으로만 알려요",
            selected = selectedSound is AlarmSound.VibrateOnly,
            testTag = "${YakTestTags.SETTINGS_ALARM_SOUND_OPTION_PREFIX}vibrate",
            onClick = { onSelectSound(AlarmSound.VibrateOnly) },
        )
        if (supportsDeviceRingtonePicker) {
            val deviceSound = when (selectedSound) {
                is AlarmSound.DeviceUri -> selectedSound
                else -> null
            }
            SoundOptionRow(
                title = deviceSound?.label ?: "기기 사운드 직접 선택",
                subtitle = if (deviceSound != null) {
                    "다른 벨소리·알림음으로 변경"
                } else {
                    "휴대폰에 저장된 알림음·벨소리 선택"
                },
                selected = deviceSound != null,
                testTag = YakTestTags.SETTINGS_ALARM_DEVICE_RINGTONE_BTN,
                onClick = onClickDeviceRingtone,
            )
        }
    }
    SheetConfirmButton(label = "완료", onClick = onDismiss)
}

@Composable
private fun SoundOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) YakColors.SafeGreenTint else YakColors.CanvasBg)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                shape = RoundedCornerShape(14.dp),
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) YakColors.OnSafeGreenTint else YakColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = if (selected) YakColors.TextSecondary else YakColors.TextMuted,
            )
        }
        if (selected) {
            Text(
                text = "선택됨",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.OnSafeGreenTint,
                modifier = Modifier.clearAndSetSemantics { hideFromAccessibility() },
            )
        }
    }
}

@Composable
internal fun ColumnScope.AlarmSnoozePickerSheetContent(
    selectedMinutes: Int,
    onSelectMinutes: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    SheetHeaderWithClose(title = "다시 알림 간격", onDismiss = onDismiss)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ALLOWED_ALARM_SNOOZE_MINUTES.forEach { minutes ->
            val selected = minutes == selectedMinutes
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) YakColors.SafeGreenTint else YakColors.CanvasBg)
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                        shape = RoundedCornerShape(14.dp),
                    )
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = { onSelectMinutes(minutes) },
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("${YakTestTags.SETTINGS_ALARM_SNOOZE_OPTION_PREFIX}$minutes"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${minutes}분 뒤",
                    fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) YakColors.OnSafeGreenTint else YakColors.TextPrimary,
                )
                if (selected) {
                    Text(
                        text = "선택됨",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.OnSafeGreenTint,
                        modifier = Modifier.clearAndSetSemantics { hideFromAccessibility() },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ColumnScope.PrivacyPolicySummarySheetContent(
    onDismiss: () -> Unit,
) {
    SheetHeaderWithClose(
        title = "개인정보처리방침 요약",
        onDismiss = onDismiss,
    )
    InfoBulletCard(items = PRIVACY_POLICY_SUMMARY_ITEMS)
    SheetConfirmButton(
        label = "닫기",
        onClick = onDismiss,
    )
}

@Composable
internal fun ColumnScope.DataSourceDisclaimerSheetContent(
    onDismiss: () -> Unit,
) {
    SheetHeaderWithClose(
        title = "데이터 출처 및 의학 면책 안내",
        onDismiss = onDismiss,
    )
    InfoBulletCard(items = DATA_SOURCE_DISCLAIMER_ITEMS)
    SheetConfirmButton(
        label = "확인",
        onClick = onDismiss,
    )
}

@Composable
private fun SheetHeaderWithClose(
    title: String,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            color = YakColors.TextPrimary,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        YakCloseIconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag(YakTestTags.SETTINGS_SHEET_CLOSE_BTN),
        )
    }
}

@Composable
private fun InfoBulletCard(items: List<String>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(YakColors.CanvasBg)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items.forEach { line ->
            Row(
                modifier = Modifier.semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = "•",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.SafeGreen,
                    modifier = Modifier.clearAndSetSemantics { hideFromAccessibility() },
                )
                Text(
                    text = line,
                    fontSize = 13.5.sp,
                    lineHeight = 1.48.em,
                    color = YakColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SheetConfirmButton(
    label: String,
    onClick: () -> Unit,
    minHeight: Dp = 52.dp,
    testTag: String = YakTestTags.SETTINGS_SHEET_CONFIRM_BTN,
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
        colors = ButtonDefaults.buttonColors(
            backgroundColor = YakColors.SafeGreen,
            contentColor = Color.White,
        ),
    ) {
        Text(
            text = label,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}
