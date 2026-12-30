package zero.friends.pilllight.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import zero.friends.pilllight.core.designsystem.YakAnimatedBottomSheet
import zero.friends.pilllight.core.designsystem.YakChevronLeftIcon
import zero.friends.pilllight.core.designsystem.YakChevronRightIcon
import zero.friends.pilllight.core.designsystem.YakCloseIconButton
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.ALLOWED_ALARM_SNOOZE_MINUTES
import zero.friends.pilllight.core.model.AlarmMode
import zero.friends.pilllight.core.model.AlarmPreferences
import zero.friends.pilllight.core.model.AlarmRingBehavior
import zero.friends.pilllight.core.model.AlarmSound
import zero.friends.pilllight.core.model.AppThemeMode
import zero.friends.pilllight.core.model.BatteryOptimizationStatus
import zero.friends.pilllight.core.model.BuiltInAlarmSound
import zero.friends.pilllight.core.model.CameraPermissionStatus
import zero.friends.pilllight.core.model.DeviceSettingsPermissions
import zero.friends.pilllight.core.model.ExactAlarmPermissionStatus
import zero.friends.pilllight.core.model.FullScreenIntentPermissionStatus

private val SettingsCardShape = RoundedCornerShape(20.dp)
private val ThemeTrackShape = RoundedCornerShape(14.dp)
private val ThemePillShape = RoundedCornerShape(10.dp)
private val StatusBadgeShape = RoundedCornerShape(999.dp)

private val THEME_MODE_OPTIONS = listOf(
    AppThemeMode.SYSTEM to "시스템 설정",
    AppThemeMode.LIGHT to "라이트",
    AppThemeMode.DARK to "다크",
)

private val ALARM_MODE_OPTIONS = AlarmMode.entries.map { it to it.displayName }
private val ALARM_RING_BEHAVIOR_OPTIONS = AlarmRingBehavior.entries.map { it to it.displayName }

private val PRIVACY_POLICY_SUMMARY_ITEMS = listOf(
    "복약 기록·약봉투·알람 내역은 기기 내부 DB에만 저장됩니다.",
    "촬영한 약봉투 사진은 약 이름 추출을 위해 Google Gemini API(국외 서버 포함)로 일시 전송된 뒤 저장되지 않고 즉시 폐기됩니다.",
    "일일 무료 스캔 한도 확인을 위해 Cloudflare Workers(D1)에서 기기·네트워크 해시값을 처리합니다.",
    "오류 진단·이용 통계(Firebase)와 배너 광고 식별자(Google AdMob)만 비식별 처리하며, 약 이름·성분·처방 사진은 통계에 포함되지 않습니다.",
)

private val DATA_SOURCE_DISCLAIMER_ITEMS = listOf(
    "본 앱은 질병의 진단·치료·예방을 위한 의료기기가 아닙니다.",
    "의약품 기본 정보·낱알 식별·병용금기(DUR) 데이터는 식품의약품안전처 공공데이터를 기반으로 제공합니다.",
    "사진 인식 결과와 복용 알림 추천은 참고용 정보이며 오인식 가능성이 있습니다.",
    "정확한 복용량·병용 가능 여부는 처방 의사 또는 조제 약사와 반드시 상담하세요.",
)

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onIntent: (SettingsIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val formattedVersion = if (state.appVersionName.startsWith("v", ignoreCase = true)) {
        state.appVersionName
    } else {
        "v${state.appVersionName}"
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .then(
                    if (state.hasVisibleOverlay) {
                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    } else {
                        Modifier
                    },
                ),
        ) {
            SettingsTopBar(
                title = state.currentSection.topBarTitle,
                backEnabled = !state.isResetting,
                onBackClick = { onIntent(SettingsIntent.NavigateBack) },
            )

            Crossfade(
                targetState = state.currentSection,
                label = "settings_section",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { section ->
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 20.dp)
                        .padding(top = 6.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    AnimatedVisibility(
                        visible = state.feedback != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        val currentFeedback = state.feedback ?: return@AnimatedVisibility
                        SettingsFeedbackBanner(
                            feedback = currentFeedback,
                            onDismiss = { onIntent(SettingsIntent.DismissFeedback) },
                        )
                    }

                    when (section) {
                        SettingsSection.Root -> {
                            SettingsRootHub(
                                state = state,
                                formattedVersion = formattedVersion,
                                onOpenSection = { onIntent(SettingsIntent.OpenSection(it)) },
                                onOpenDebug = { onIntent(SettingsIntent.ClickOpenDebugScreen) },
                            )
                            SettingsDisclaimerFooter()
                        }

                        SettingsSection.Alarm -> {
                            AlarmSettingsCard(
                                preferences = state.alarmPreferences,
                                permissions = state.permissions,
                                onSelectMode = { onIntent(SettingsIntent.SelectAlarmMode(it)) },
                                onSelectRingBehavior = { onIntent(SettingsIntent.SelectAlarmRingBehavior(it)) },
                                onClickSound = { onIntent(SettingsIntent.ClickAlarmSoundRow) },
                                onClickSnooze = { onIntent(SettingsIntent.ClickAlarmSnoozeRow) },
                                onToggleVibrate = { onIntent(SettingsIntent.ToggleAlarmVibrate(it)) },
                                onToggleBypassSilent = { onIntent(SettingsIntent.ToggleStrongBypassSilentMode(it)) },
                                onToggleShowDrugsOnLockScreen = {
                                    onIntent(SettingsIntent.ToggleShowDrugNamesOnLockScreen(it))
                                },
                            )
                        }

                        SettingsSection.Permissions -> {
                            PermissionsCheckCard(
                                permissions = state.permissions,
                                onClickNotification = { onIntent(SettingsIntent.ClickNotificationPermission) },
                                onClickExactAlarm = { onIntent(SettingsIntent.ClickExactAlarmPermission) },
                                onClickFullScreenIntent = { onIntent(SettingsIntent.ClickFullScreenIntentPermission) },
                                onClickBattery = { onIntent(SettingsIntent.ClickBatteryOptimization) },
                                onClickCamera = { onIntent(SettingsIntent.ClickCameraPermission) },
                            )
                        }

                        SettingsSection.DisplayAndData -> {
                            ThemeDisplayCard(
                                selectedMode = state.themeMode,
                                onSelect = { onIntent(SettingsIntent.SelectThemeMode(it)) },
                            )
                            MedicationResetCard(
                                drugCount = state.storedDrugCount,
                                folderCount = state.storedFolderCount,
                                enabled = !state.isResetting,
                                onClickReset = { onIntent(SettingsIntent.ClickResetAllData) },
                            )
                        }

                        SettingsSection.AppInfo -> {
                            AppInfoCard(
                                formattedVersion = formattedVersion,
                                onClickPrivacy = { onIntent(SettingsIntent.ClickPrivacyPolicy) },
                                onClickDisclaimer = { onIntent(SettingsIntent.ClickDataSourceAndDisclaimer) },
                            )
                            SettingsDisclaimerFooter()
                        }
                    }
                }
            }
        }

        val activeSheet = state.sheetState.takeUnless { it is SettingsSheetState.Hidden }
        YakAnimatedBottomSheet(
            sheetData = activeSheet,
            onDismiss = { onIntent(SettingsIntent.DismissSheet) },
            imeAware = false,
            contentSpacingFor = { 16.dp },
            verticalPaddingFor = { 20.dp },
        ) { sheet ->
            when (sheet) {
                SettingsSheetState.Hidden -> Unit
                SettingsSheetState.BatteryOptimizationGuide -> BatteryOptimizationGuideSheetContent(
                    isAlreadyUnrestricted = state.permissions.batteryOptimization is BatteryOptimizationStatus.Unrestricted,
                    onOpenSettings = { onIntent(SettingsIntent.ConfirmOpenBatteryAppSettings) },
                    onDismiss = { onIntent(SettingsIntent.DismissSheet) },
                )
                SettingsSheetState.ExactAlarmGuide -> SimplePermissionGuideSheetContent(
                    title = if (state.permissions.exactAlarm is ExactAlarmPermissionStatus.Granted) {
                        "정확한 알람이 이미 허용돼 있어요"
                    } else {
                        "정확한 시각에 알람이 울리도록 허용해 주세요"
                    },
                    description = "권한이 꺼져 있으면 기기 절전 상황에 따라 복약 알람이 몇 분 늦어질 수 있어요.",
                    isAlreadyGranted = state.permissions.exactAlarm is ExactAlarmPermissionStatus.Granted,
                    onOpenSettings = { onIntent(SettingsIntent.ConfirmOpenExactAlarmSettings) },
                    onDismiss = { onIntent(SettingsIntent.DismissSheet) },
                )
                SettingsSheetState.FullScreenIntentGuide -> SimplePermissionGuideSheetContent(
                    title = if (state.permissions.fullScreenIntent is FullScreenIntentPermissionStatus.Granted) {
                        "전체 화면 알림이 이미 허용돼 있어요"
                    } else {
                        "잠금화면에서 바로 알람 화면을 띄워주세요"
                    },
                    description = "강화 알람이 울릴 때 화면이 꺼져 있거나 잠겨 있으면 전면 복약 화면을 바로 보여주기 위해 필요한 권한이에요.",
                    isAlreadyGranted = state.permissions.fullScreenIntent is FullScreenIntentPermissionStatus.Granted,
                    onOpenSettings = { onIntent(SettingsIntent.ConfirmOpenFullScreenIntentSettings) },
                    onDismiss = { onIntent(SettingsIntent.DismissSheet) },
                )
                SettingsSheetState.AlarmSoundPicker -> AlarmSoundPickerSheetContent(
                    selectedSound = state.alarmPreferences.sound,
                    supportsDeviceRingtonePicker = state.permissions.supportsSystemRingtonePicker,
                    onSelectSound = { onIntent(SettingsIntent.SelectAlarmSound(it)) },
                    onClickDeviceRingtone = { onIntent(SettingsIntent.ClickPickDeviceRingtone) },
                    onDismiss = { onIntent(SettingsIntent.DismissSheet) },
                )
                SettingsSheetState.AlarmSnoozePicker -> AlarmSnoozePickerSheetContent(
                    selectedMinutes = state.alarmPreferences.snoozeMinutes,
                    onSelectMinutes = { onIntent(SettingsIntent.SelectAlarmSnoozeMinutes(it)) },
                    onDismiss = { onIntent(SettingsIntent.DismissSheet) },
                )
                SettingsSheetState.PrivacyPolicySummary -> PrivacyPolicySummarySheetContent(
                    onDismiss = { onIntent(SettingsIntent.DismissSheet) },
                )
                SettingsSheetState.DataSourceAndDisclaimer -> DataSourceDisclaimerSheetContent(
                    onDismiss = { onIntent(SettingsIntent.DismissSheet) },
                )
            }
        }

        when (val dialog = state.dialogState) {
            SettingsDialogState.Hidden -> Unit
            is SettingsDialogState.ConfirmResetAllData -> ResetConfirmDialog(
                drugCount = dialog.drugCount,
                folderCount = dialog.folderCount,
                isResetting = state.isResetting,
                onConfirm = { onIntent(SettingsIntent.ConfirmResetAllData) },
                onDismiss = { onIntent(SettingsIntent.DismissDialog) },
            )
        }
    }
}

@Composable
private fun SettingsTopBar(
    title: String,
    backEnabled: Boolean,
    onBackClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = backEnabled,
                    role = Role.Button,
                    onClick = onBackClick,
                )
                .semantics { contentDescription = "뒤로가기" }
                .testTag(YakTestTags.SETTINGS_BACK_BTN),
            contentAlignment = Alignment.Center,
        ) {
            YakChevronLeftIcon(
                tint = YakColors.TextPrimary,
                modifier = Modifier.size(22.dp),
            )
        }

        Text(
            text = title,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
            color = YakColors.TextPrimary,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@Composable
private fun SettingsRootHub(
    state: SettingsUiState,
    formattedVersion: String,
    onOpenSection: (SettingsSection) -> Unit,
    onOpenDebug: () -> Unit,
) {
    val alarmSummary = "${state.alarmPreferences.mode.displayName} · ${state.alarmPreferences.ringBehavior.displayName}"
    val attentionCount = state.attentionPermissionCount
    val permissionBadge = if (attentionCount == 0) {
        StatusBadgeSpec.Safe("모두 허용")
    } else {
        StatusBadgeSpec.Caution("점검 필요 $attentionCount")
    }
    val themeSummary = THEME_MODE_OPTIONS.firstOrNull { it.first == state.themeMode }?.second ?: "시스템 설정"

    SettingsCard {
        SettingsCategoryRow(
            title = "복약 알람",
            subtitle = "알람 방식 · 소리 · 다시 알림 · 진동",
            summaryText = alarmSummary,
            badge = null,
            testTag = YakTestTags.SETTINGS_SECTION_ALARM_ROW,
            onClick = { onOpenSection(SettingsSection.Alarm) },
        )
        SettingsDivider()
        SettingsCategoryRow(
            title = "알림 · 권한 점검",
            subtitle = "알림 · 정확한 알람 · 절전 · 카메라",
            summaryText = null,
            badge = permissionBadge,
            testTag = YakTestTags.SETTINGS_SECTION_PERMISSIONS_ROW,
            onClick = { onOpenSection(SettingsSection.Permissions) },
        )
        SettingsDivider()
        SettingsCategoryRow(
            title = "화면 · 데이터",
            subtitle = "테마 설정 · 복약 기록 초기화",
            summaryText = themeSummary,
            badge = null,
            testTag = YakTestTags.SETTINGS_SECTION_DISPLAY_DATA_ROW,
            onClick = { onOpenSection(SettingsSection.DisplayAndData) },
        )
        SettingsDivider()
        SettingsCategoryRow(
            title = "안내 및 정보",
            subtitle = "개인정보처리방침 · 의학 면책 · 버전",
            summaryText = formattedVersion,
            badge = null,
            testTag = YakTestTags.SETTINGS_SECTION_APP_INFO_ROW,
            onClick = { onOpenSection(SettingsSection.AppInfo) },
        )
    }

    if (state.isDebugBuild) {
        DebugEntryCard(onClick = onOpenDebug)
    }
}

@Composable
private fun SettingsCategoryRow(
    title: String,
    subtitle: String,
    summaryText: String?,
    badge: StatusBadgeSpec?,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = YakColors.TextPrimary,
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                lineHeight = 1.38.em,
                color = YakColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (badge != null) {
            val badgeBg = when (badge) {
                is StatusBadgeSpec.Safe -> YakColors.SafeGreenTint
                is StatusBadgeSpec.Caution -> YakColors.WarnYellowTint
                is StatusBadgeSpec.Neutral -> YakColors.SoftSurfaceChip
            }
            val badgeInk = when (badge) {
                is StatusBadgeSpec.Safe -> YakColors.OnSafeGreenTint
                is StatusBadgeSpec.Caution -> YakColors.OnWarnYellowTint
                is StatusBadgeSpec.Neutral -> YakColors.TextSecondary
            }
            Box(
                modifier = Modifier
                    .clip(StatusBadgeShape)
                    .background(badgeBg)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(
                    text = badge.label,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeInk,
                    maxLines = 1,
                )
            }
        } else if (!summaryText.isNullOrBlank()) {
            Text(
                text = summaryText,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        YakChevronRightIcon(
            tint = YakColors.TextMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun SettingsDisclaimerFooter() {
    Text(
        text = "복약 기록은 기기 내부에만 저장되며 촬영 사진은 약 이름 추출에만 일시 사용 후 보관되지 않습니다. " +
            "본 앱은 의료기기가 아니며 식약처 공공데이터 기반 참고 정보로 의사·약사의 복약 지도를 대신하지 않습니다.",
        fontSize = 12.sp,
        lineHeight = 1.52.em,
        color = YakColors.TextMuted,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
private fun SettingsFeedbackBanner(
    feedback: SettingsFeedback,
    onDismiss: () -> Unit,
) {
    val isError = feedback is SettingsFeedback.Error
    val bgColor = if (isError) YakColors.DangerRedTint else YakColors.SafeGreenTint
    val borderColor = if (isError) YakColors.DangerRed.copy(alpha = 0.30f) else YakColors.SafeGreen.copy(alpha = 0.25f)
    val inkColor = if (isError) YakColors.OnDangerRedTint else YakColors.OnSafeGreenTint

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onDismiss)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics { liveRegion = if (isError) LiveRegionMode.Assertive else LiveRegionMode.Polite }
            .testTag(YakTestTags.SETTINGS_FEEDBACK_BANNER),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = feedback.message,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = inkColor,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "확인",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = inkColor,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun PermissionsCheckCard(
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

        SettingsStatusRow(
            title = "복약 알림",
            subtitle = null,
            badge = if (permissions.notificationGranted) {
                StatusBadgeSpec.Safe("허용됨")
            } else {
                StatusBadgeSpec.Caution("꺼짐")
            },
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
private fun AlarmSettingsCard(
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
private fun ThemeDisplayCard(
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
private fun MedicationResetCard(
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
private fun AppInfoCard(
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
private fun ResetConfirmDialog(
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

@Composable
private fun SettingsCard(
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SettingsCardShape)
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, SettingsCardShape)
            .padding(20.dp),
        content = content,
    )
}

@Composable
private fun SettingsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(YakColors.DividerSubtle),
    )
}

private sealed interface StatusBadgeSpec {
    val label: String
    data class Safe(override val label: String) : StatusBadgeSpec
    data class Caution(override val label: String) : StatusBadgeSpec
    data class Neutral(override val label: String) : StatusBadgeSpec
}

@Composable
private fun SettingsStatusRow(
    title: String,
    subtitle: String?,
    badge: StatusBadgeSpec,
    testTag: String,
    onClick: () -> Unit,
) {
    val badgeBg = when (badge) {
        is StatusBadgeSpec.Safe -> YakColors.SafeGreenTint
        is StatusBadgeSpec.Caution -> YakColors.WarnYellowTint
        is StatusBadgeSpec.Neutral -> YakColors.SoftSurfaceChip
    }
    val badgeTextColor = when (badge) {
        is StatusBadgeSpec.Safe -> YakColors.OnSafeGreenTint
        // Light mode: #1F2937 dark charcoal on #FEF9C3. Dark mode: #FACC15 on #332B10.
        is StatusBadgeSpec.Caution -> YakColors.OnWarnYellowTint
        is StatusBadgeSpec.Neutral -> YakColors.TextSecondary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp)
            .semantics(mergeDescendants = true) {}
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextPrimary,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 1.38.em,
                    color = YakColors.TextMuted,
                )
            }
        }
        Box(
            modifier = Modifier
                .clip(StatusBadgeShape)
                .background(badgeBg)
                .then(
                    if (badge is StatusBadgeSpec.Neutral) {
                        Modifier.border(1.dp, YakColors.BorderSubtle, StatusBadgeShape)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badge.label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = badgeTextColor,
            )
        }
        YakChevronRightIcon(
            tint = YakColors.TextMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun SettingsNavigationRow(
    title: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp)
            .semantics(mergeDescendants = true) {}
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = YakColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        YakChevronRightIcon(
            tint = YakColors.TextMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun ThemeModeSelector(
    selectedMode: AppThemeMode,
    onSelect: (AppThemeMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ThemeTrackShape)
            .background(YakColors.PastCardSurface)
            .border(1.dp, YakColors.DividerSubtle, ThemeTrackShape)
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        THEME_MODE_OPTIONS.forEach { (mode, label) ->
            val isSelected = mode == selectedMode
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(ThemePillShape)
                    .background(if (isSelected) YakColors.SafeGreen else Color.Transparent)
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(mode) },
                    )
                    .padding(horizontal = 6.dp, vertical = 8.dp)
                    .testTag("${YakTestTags.SETTINGS_THEME_OPTION_PREFIX}${mode.name.lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 13.5.sp,
                    lineHeight = 1.25.em,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) Color.White else YakColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.BatteryOptimizationGuideSheetContent(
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
private fun SettingsValueRow(
    title: String,
    value: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp)
            .semantics(mergeDescendants = true) {}
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = YakColors.TextPrimary,
            modifier = Modifier.weight(1f, fill = true),
        )
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.OnSafeGreenTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
            textAlign = TextAlign.End,
        )
        YakChevronRightIcon(
            tint = YakColors.TextMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 6.dp)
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
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextPrimary,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 1.38.em,
                    color = YakColors.TextMuted,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = YakColors.SafeGreen,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = YakColors.TextMuted.copy(alpha = 0.35f),
            ),
        )
    }
}

@Composable
private fun <T> SegmentedOptionSelector(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    testTagPrefix: String,
    keyOf: (T) -> String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ThemeTrackShape)
            .background(YakColors.PastCardSurface)
            .border(1.dp, YakColors.DividerSubtle, ThemeTrackShape)
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (item, label) ->
            val isSelected = item == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(ThemePillShape)
                    .background(if (isSelected) YakColors.SafeGreen else Color.Transparent)
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(item) },
                    )
                    .padding(horizontal = 6.dp, vertical = 8.dp)
                    .testTag("$testTagPrefix${keyOf(item)}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 13.5.sp,
                    lineHeight = 1.25.em,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) Color.White else YakColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.SimplePermissionGuideSheetContent(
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
private fun ColumnScope.AlarmSoundPickerSheetContent(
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
private fun ColumnScope.AlarmSnoozePickerSheetContent(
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
private fun ColumnScope.PrivacyPolicySummarySheetContent(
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
private fun ColumnScope.DataSourceDisclaimerSheetContent(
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

@Composable
private fun DebugEntryCard(
    onClick: () -> Unit,
) {
    SettingsCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = 6.dp)
                .testTag(YakTestTags.SETTINGS_DEBUG_MENU_ROW),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "개발자 디버그 메뉴",
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.TextPrimary,
                    )
                    Box(
                        modifier = Modifier
                            .clip(StatusBadgeShape)
                            .background(YakColors.WarnYellow)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "DEBUG",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = YakColors.OnYellowDark,
                        )
                    }
                }
                Text(
                    text = "알람 즉시 발화 · 더미 데이터 · DUR 프리뷰 · 환경 점검",
                    fontSize = 12.sp,
                    lineHeight = 1.4.em,
                    color = YakColors.TextMuted,
                )
            }
            YakChevronRightIcon(
                tint = YakColors.TextMuted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
