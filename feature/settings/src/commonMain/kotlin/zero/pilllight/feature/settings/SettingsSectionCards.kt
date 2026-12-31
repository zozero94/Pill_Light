package zero.pilllight.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.AlertDialog
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakChevronRightIcon
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.AlarmPreferences
import zero.pilllight.core.model.AlarmRingBehavior
import zero.pilllight.core.model.AppThemeMode
import zero.pilllight.core.model.BatteryOptimizationStatus
import zero.pilllight.core.model.CameraPermissionStatus
import zero.pilllight.core.model.DeviceSettingsPermissions
import zero.pilllight.core.model.ExactAlarmPermissionStatus
import zero.pilllight.core.model.FullScreenIntentPermissionStatus
import zero.pilllight.core.model.NotificationPermissionStatus

internal val THEME_MODE_OPTIONS = listOf(
    AppThemeMode.SYSTEM to "시스템 설정",
    AppThemeMode.LIGHT to "라이트",
    AppThemeMode.DARK to "다크",
)

private val ALARM_MODE_OPTIONS = AlarmMode.entries.map { it to it.displayName }
private val ALARM_RING_BEHAVIOR_OPTIONS = AlarmRingBehavior.entries.map { it to it.displayName }
@Composable
internal fun PermissionsCheckCard(
    permissions: DeviceSettingsPermissions,
    onClickNotification: () -> Unit,
    onClickExactAlarm: () -> Unit,
    onClickFullScreenIntent: () -> Unit,
    onClickBattery: () -> Unit,
    onClickCamera: () -> Unit,
) {
    val cameraBadge = when (permissions.cameraPermission) {
        CameraPermissionStatus.Granted -> StatusBadgeSpec.Safe("허용됨")
        CameraPermissionStatus.NotDetermined -> StatusBadgeSpec.Neutral("촬영 시 요청")
        CameraPermissionStatus.Denied -> StatusBadgeSpec.Caution("꺼짐")
        CameraPermissionStatus.NotApplicable -> null
    }
    SettingsCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "알림 · 권한 점검",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = if (cameraBadge != null) {
                    "제시간에 알림을 받고 약봉투를 찍기 위해 필요한 설정이에요"
                } else {
                    "제시간에 복약 알림을 받기 위해 필요한 설정이에요"
                },
                fontSize = 13.sp,
                lineHeight = 1.42.em,
                color = YakColors.TextMuted,
            )
        }

        Spacer(Modifier.height(6.dp))

        val (notificationSubtitle, notificationBadge) = when (permissions.notificationPermission) {
            NotificationPermissionStatus.Granted -> null to StatusBadgeSpec.Safe("허용됨")
            NotificationPermissionStatus.NotDetermined ->
                "누르면 알림 권한을 요청해요" to StatusBadgeSpec.Neutral("허용 필요")
            NotificationPermissionStatus.Denied ->
                "시스템 설정에서 알림을 켜야 울려요" to StatusBadgeSpec.Caution("꺼짐")
        }
        SettingsStatusRow(
            title = "복약 알림",
            subtitle = notificationSubtitle,
            badge = notificationBadge,
            testTag = YakTestTags.SETTINGS_NOTIFICATION_ROW,
            onClick = onClickNotification,
        )

        if (permissions.exactAlarm !is ExactAlarmPermissionStatus.NotApplicable) {
            SettingsDivider()
            val granted = permissions.exactAlarm is ExactAlarmPermissionStatus.Granted
            SettingsStatusRow(
                title = "정확한 알람",
                subtitle = "정각에 놓치지 않고 울리도록 허용",
                badge = if (granted) {
                    StatusBadgeSpec.Safe("허용됨")
                } else {
                    StatusBadgeSpec.Caution("허용 권장")
                },
                testTag = YakTestTags.SETTINGS_ALARM_EXACT_ALARM_ROW,
                onClick = onClickExactAlarm,
            )
        }

        if (permissions.fullScreenIntent !is FullScreenIntentPermissionStatus.NotApplicable) {
            SettingsDivider()
            val granted = permissions.fullScreenIntent is FullScreenIntentPermissionStatus.Granted
            SettingsStatusRow(
                title = "전체 화면 알림",
                subtitle = "강화 알람 시 잠금화면 위에 바로 표시",
                badge = if (granted) {
                    StatusBadgeSpec.Safe("허용됨")
                } else {
                    StatusBadgeSpec.Caution("허용 필요")
                },
                testTag = YakTestTags.SETTINGS_ALARM_FULL_SCREEN_INTENT_ROW,
                onClick = onClickFullScreenIntent,
            )
        }

        if (permissions.batteryOptimization !is BatteryOptimizationStatus.NotApplicable) {
            SettingsDivider()
            val isUnrestricted = permissions.batteryOptimization is BatteryOptimizationStatus.Unrestricted
            SettingsStatusRow(
                title = "배터리 절전 제한",
                subtitle = "절전 중에도 정각 알림이 울리도록 설정",
                badge = if (isUnrestricted) {
                    StatusBadgeSpec.Safe("제한 없음")
                } else {
                    StatusBadgeSpec.Caution("해제 권장")
                },
                testTag = YakTestTags.SETTINGS_BATTERY_ROW,
                onClick = onClickBattery,
            )
        }

        if (cameraBadge != null) {
            SettingsDivider()
            SettingsStatusRow(
                title = "카메라 촬영",
                subtitle = null,
                badge = cameraBadge,
                testTag = YakTestTags.SETTINGS_CAMERA_ROW,
                onClick = onClickCamera,
            )
        }
    }
}

@Composable
internal fun AlarmSettingsCard(
    preferences: AlarmPreferences,
    permissions: DeviceSettingsPermissions,
    onSelectMode: (AlarmMode) -> Unit,
    onSelectRingBehavior: (AlarmRingBehavior) -> Unit,
    onClickSound: () -> Unit,
    onClickSnooze: () -> Unit,
    onToggleVibrate: (Boolean) -> Unit,
    onToggleBypassSilent: (Boolean) -> Unit,
    onToggleShowDrugsOnLockScreen: (Boolean) -> Unit,
) {
    SettingsCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "복약 알람 설정",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = if (permissions.supportsFullScreenAlarm) {
                    "일반 알람도 계속 울리게 할 수 있고, 강화 알람은 잠금화면 위에 전면 화면을 띄워요"
                } else {
                    "강화 알람은 중요 알림(Time Sensitive)과 반복 알림으로 알려요"
                },
                fontSize = 13.sp,
                lineHeight = 1.42.em,
                color = YakColors.TextMuted,
            )
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = "알람 방식",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        SegmentedOptionSelector(
            options = ALARM_MODE_OPTIONS,
            selected = preferences.mode,
            onSelect = onSelectMode,
            testTagPrefix = YakTestTags.SETTINGS_ALARM_MODE_PREFIX,
            keyOf = { it.name.lowercase() },
        )

        Spacer(Modifier.height(14.dp))

        Text(
            text = "울림 방식",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        SegmentedOptionSelector(
            options = ALARM_RING_BEHAVIOR_OPTIONS,
            selected = preferences.ringBehavior,
            onSelect = onSelectRingBehavior,
            testTagPrefix = YakTestTags.SETTINGS_ALARM_RING_BEHAVIOR_PREFIX,
            keyOf = { it.name.lowercase() },
        )

        Spacer(Modifier.height(8.dp))
        SettingsDivider()

        SettingsValueRow(
            title = "알람음",
            value = preferences.sound.label,
            testTag = YakTestTags.SETTINGS_ALARM_SOUND_ROW,
            onClick = onClickSound,
        )
        SettingsDivider()
        SettingsValueRow(
            title = "다시 알림 간격",
            value = "${preferences.snoozeMinutes}분 뒤",
            testTag = YakTestTags.SETTINGS_ALARM_SNOOZE_ROW,
            onClick = onClickSnooze,
        )
        if (permissions.supportsVibrateToggle) {
            SettingsDivider()
            SettingsSwitchRow(
                title = "진동 함께 울리기",
                subtitle = null,
                checked = preferences.vibrateEnabled,
                testTag = YakTestTags.SETTINGS_ALARM_VIBRATE_SWITCH,
                onCheckedChange = onToggleVibrate,
            )
        }
        if (permissions.supportsSilentModeBypass && preferences.mode == AlarmMode.STRONG) {
            SettingsDivider()
            SettingsSwitchRow(
                title = "무음 모드에서도 울리기",
                subtitle = "강화 알람이 울릴 때 진동·무음을 무시해요",
                checked = preferences.strongBypassSilentMode,
                testTag = YakTestTags.SETTINGS_ALARM_BYPASS_SILENT_SWITCH,
                onCheckedChange = onToggleBypassSilent,
            )
        }
        if (permissions.supportsLockScreenDrugPrivacyToggle) {
            SettingsDivider()
            SettingsSwitchRow(
                title = "잠금화면에서 약 이름 표시",
                subtitle = "끄면 '복용할 약 N종'으로만 표시해 개인정보를 보호해요",
                checked = preferences.showDrugNamesOnLockScreen,
                testTag = YakTestTags.SETTINGS_ALARM_LOCKSCREEN_DRUGS_SWITCH,
                onCheckedChange = onToggleShowDrugsOnLockScreen,
            )
        }
    }
}

@Composable
internal fun ThemeDisplayCard(
    selectedMode: AppThemeMode,
    onSelect: (AppThemeMode) -> Unit,
) {
    SettingsCard {
        Text(
            text = "화면 표시",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.TextPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(14.dp))
        ThemeModeSelector(
            selectedMode = selectedMode,
            onSelect = onSelect,
        )
    }
}

@Composable
internal fun MedicationResetCard(
    drugCount: Int,
    folderCount: Int,
    enabled: Boolean,
    onClickReset: () -> Unit,
) {
    val hasStoredRecords = drugCount > 0 || folderCount > 0
    // High-contrast destructive ink on CardWhite in both Light (#B91C1C) and Dark (#FCA5A5)
    val actionInk = if (hasStoredRecords) YakColors.OnDangerRedTint else YakColors.TextMuted

    SettingsCard {
        Text(
            text = "복약 기록 관리",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.TextPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClickReset,
                )
                .padding(vertical = 8.dp)
                .testTag(YakTestTags.SETTINGS_RESET_DATA_ROW),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "모든 복약 기록 초기화",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = YakColors.TextPrimary,
                )
                val resetSubtitle = if (hasStoredRecords) {
                    "저장된 약 기록 ${drugCount}건 · 폴더 ${folderCount}개를 기기에서 모두 지워요"
                } else {
                    "현재 기기에 저장된 복약 기록이 없어요"
                }
                Text(
                    text = resetSubtitle,
                    fontSize = 12.sp,
                    lineHeight = 1.4.em,
                    color = YakColors.TextMuted,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "초기화",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = actionInk,
                )
                YakChevronRightIcon(
                    tint = actionInk,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
internal fun AppInfoCard(
    formattedVersion: String,
    onClickPrivacy: () -> Unit,
    onClickDisclaimer: () -> Unit,
) {
    SettingsCard {
        Text(
            text = "안내 및 정보",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.TextPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(6.dp))

        SettingsNavigationRow(
            title = "개인정보처리방침",
            testTag = YakTestTags.SETTINGS_PRIVACY_ROW,
            onClick = onClickPrivacy,
        )
        SettingsDivider()
        SettingsNavigationRow(
            title = "데이터 출처 및 의학 면책 안내",
            testTag = YakTestTags.SETTINGS_DISCLAIMER_ROW,
            onClick = onClickDisclaimer,
        )
        SettingsDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .padding(vertical = 8.dp)
                .testTag(YakTestTags.SETTINGS_VERSION_TEXT),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "앱 버전",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formattedVersion,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextMuted,
            )
        }
    }
}

@Composable
internal fun ResetConfirmDialog(
    drugCount: Int,
    folderCount: Int,
    isResetting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(YakTestTags.SETTINGS_RESET_CONFIRM_DIALOG),
        title = {
            Text(
                text = "모든 복약 기록을 지울까요?",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
            )
        },
        text = {
            Text(
                text = "저장된 약 기록 ${drugCount}건과 폴더 ${folderCount}개, 예약된 알림이 모두 삭제돼요. " +
                    "삭제한 기록은 복구할 수 없으며 화면 테마 설정은 유지돼요.",
                fontSize = 14.sp,
                lineHeight = 1.5.em,
                color = YakColors.TextSecondary,
            )
        },
        confirmButton = {
            TextButton(
                enabled = !isResetting,
                onClick = onConfirm,
                modifier = Modifier.testTag(YakTestTags.SETTINGS_RESET_CONFIRM_BTN),
            ) {
                Text(
                    text = if (isResetting) "삭제 중..." else "전체 삭제",
                    fontWeight = FontWeight.Bold,
                    color = YakColors.OnDangerRedTint,
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isResetting,
                onClick = onDismiss,
                modifier = Modifier.testTag(YakTestTags.SETTINGS_RESET_CANCEL_BTN),
            ) {
                Text(
                    text = "취소",
                    color = YakColors.TextSecondary,
                )
            }
        },
        shape = SettingsCardShape,
        backgroundColor = YakColors.CardWhite,
    )
}
