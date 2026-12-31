package zero.pilllight.feature.settings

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakAnimatedBottomSheet
import zero.pilllight.core.designsystem.YakChevronLeftIcon
import zero.pilllight.core.designsystem.YakChevronRightIcon
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.BatteryOptimizationStatus
import zero.pilllight.core.model.ExactAlarmPermissionStatus
import zero.pilllight.core.model.FullScreenIntentPermissionStatus

internal val SettingsCardShape = RoundedCornerShape(20.dp)
internal val ThemeTrackShape = RoundedCornerShape(14.dp)
internal val ThemePillShape = RoundedCornerShape(10.dp)
internal val StatusBadgeShape = RoundedCornerShape(999.dp)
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
