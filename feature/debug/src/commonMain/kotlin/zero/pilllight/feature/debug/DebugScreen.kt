package zero.pilllight.feature.debug

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakChevronLeftIcon
import zero.pilllight.core.designsystem.YakChevronRightIcon
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.BatteryOptimizationStatus
import zero.pilllight.core.model.BuiltInAlarmSound
import zero.pilllight.core.model.CameraPermissionStatus
import zero.pilllight.core.model.DebugAlarmFireOverride
import zero.pilllight.core.model.DebugDurPreviewScenario
import zero.pilllight.core.model.DebugEnvironmentInfo
import zero.pilllight.core.model.DebugSeedPreset
import zero.pilllight.core.model.DeviceSettingsPermissions
import zero.pilllight.core.model.ExactAlarmPermissionStatus
import zero.pilllight.core.model.FullScreenIntentPermissionStatus
import zero.pilllight.core.model.SystemSettingsDestination

private val DebugCardShape = RoundedCornerShape(20.dp)
private val DebugButtonShape = RoundedCornerShape(14.dp)
private val DebugChipShape = RoundedCornerShape(10.dp)
private val DebugBadgeShape = RoundedCornerShape(999.dp)

@Composable
fun DebugScreen(
    state: DebugUiState,
    onIntent: (DebugIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            DebugTopBar(
                onBackClick = { onIntent(DebugIntent.NavigateBack) },
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp)
                    .padding(top = 6.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                AnimatedVisibility(
                    visible = state.feedback != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    val feedback = state.feedback ?: return@AnimatedVisibility
                    DebugFeedbackBanner(
                        feedback = feedback,
                        onDismiss = { onIntent(DebugIntent.DismissFeedback) },
                    )
                }

                AlarmTestSectionCard(
                    state = state,
                    onIntent = onIntent,
                )

                DummyDataSeedCard(
                    storedDrugCount = state.storedDrugCount,
                    storedFolderCount = state.storedFolderCount,
                    enabled = !state.isBusy,
                    onSeed = { onIntent(DebugIntent.SeedPreset(it)) },
                    onClearAll = { onIntent(DebugIntent.ClearAllMedicationData) },
                )

                ScreenPreviewCard(
                    onPreviewDur = { onIntent(DebugIntent.PreviewDurScenario(it)) },
                    onReplaySplash = { onIntent(DebugIntent.ReplaySplash) },
                    onReplayOnboarding = { onIntent(DebugIntent.ReplayOnboarding) },
                )

                EnvironmentSnapshotCard(
                    permissions = state.permissions,
                    info = state.environmentInfo,
                    crashArmed = state.crashArmed,
                    onClickPermission = { onIntent(DebugIntent.ClickPermissionRow(it)) },
                    onClickCamera = { onIntent(DebugIntent.ClickCameraPermission) },
                    onSendNonFatal = { onIntent(DebugIntent.SendTestNonFatalLog) },
                    onClickCrash = { onIntent(DebugIntent.ClickTriggerTestCrash) },
                )
            }
        }
    }
}

@Composable
private fun DebugTopBar(
    onBackClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onBackClick)
                .semantics { contentDescription = "뒤로가기" }
                .testTag(YakTestTags.DEBUG_BACK_BTN),
            contentAlignment = Alignment.Center,
        ) {
            YakChevronLeftIcon(
                tint = YakColors.TextPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = "개발자 디버그",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
            color = YakColors.TextPrimary,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        Box(
            modifier = Modifier
                .padding(end = 8.dp)
                .clip(DebugBadgeShape)
                .background(YakColors.WarnYellow)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                text = "DEBUG",
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YakColors.OnYellowDark,
            )
        }
    }
}

@Composable
private fun DebugFeedbackBanner(
    feedback: DebugFeedback,
    onDismiss: () -> Unit,
) {
    val bgColor = when (feedback) {
        is DebugFeedback.Success -> YakColors.SafeGreenTint
        is DebugFeedback.Info -> YakColors.WarnYellowTint
        is DebugFeedback.Error -> YakColors.DangerRedTint
    }
    val inkColor = when (feedback) {
        is DebugFeedback.Success -> YakColors.OnSafeGreenTint
        is DebugFeedback.Info -> YakColors.OnWarnYellowTint
        is DebugFeedback.Error -> YakColors.OnDangerRedTint
    }
    val borderColor = when (feedback) {
        is DebugFeedback.Success -> YakColors.SafeGreen.copy(alpha = 0.25f)
        is DebugFeedback.Info -> YakColors.WarnYellow.copy(alpha = 0.45f)
        is DebugFeedback.Error -> YakColors.DangerRed.copy(alpha = 0.30f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onDismiss)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics {
                liveRegion = if (feedback is DebugFeedback.Error) {
                    LiveRegionMode.Assertive
                } else {
                    LiveRegionMode.Polite
                }
            }
            .testTag(YakTestTags.DEBUG_FEEDBACK_BANNER),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = feedback.message,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = inkColor,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "확인",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = inkColor,
            modifier = Modifier.padding(start = 10.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmTestSectionCard(
    state: DebugUiState,
    onIntent: (DebugIntent) -> Unit,
) {
    DebugCard {
        DebugSectionTitle(
            title = "① 알람 즉시 테스트",
            subtitle = "정각을 기다리지 않고 소리·잠금화면·OS 예약 상태를 바로 확인해요",
        )

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DebugPrimaryButton(
                label = "지금 바로 울리기",
                enabled = !state.isBusy,
                backgroundColor = YakColors.SafeGreen,
                contentColor = Color.White,
                testTag = YakTestTags.DEBUG_ALARM_FIRE_NOW_BTN,
                onClick = { onIntent(DebugIntent.FireAlarmNow) },
                modifier = Modifier.weight(1f),
            )
            DebugPrimaryButton(
                label = "5초 뒤 울리기",
                enabled = !state.isBusy,
                backgroundColor = YakColors.WarnYellow,
                contentColor = YakColors.OnYellowDark,
                testTag = YakTestTags.DEBUG_ALARM_DELAYED_5S_BTN,
                onClick = { onIntent(DebugIntent.ScheduleDelayedAlarm5s) },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = "발화 모드 오버라이드",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DebugAlarmFireOverride.entries.forEach { option ->
                DebugChip(
                    label = option.label,
                    selected = state.selectedAlarmOverride == option,
                    testTag = "${YakTestTags.DEBUG_ALARM_OVERRIDE_PREFIX}${option.name.lowercase()}",
                    onClick = { onIntent(DebugIntent.SelectAlarmOverride(option)) },
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DebugOutlineButton(
                label = "전면 알람 화면만 열기",
                enabled = !state.isBusy,
                testTag = YakTestTags.DEBUG_ALARM_OPEN_ALERT_BTN,
                onClick = { onIntent(DebugIntent.OpenAlarmAlertPreview(forceLocked = false)) },
                modifier = Modifier.weight(1f),
            )
            DebugOutlineButton(
                label = "잠금 숨김 프리뷰",
                enabled = !state.isBusy,
                testTag = YakTestTags.DEBUG_ALARM_OPEN_LOCKED_ALERT_BTN,
                onClick = { onIntent(DebugIntent.OpenAlarmAlertPreview(forceLocked = true)) },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(12.dp))
        DebugDivider()
        Spacer(Modifier.height(10.dp))

        Text(
            text = "내장 사운드 미리듣기",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BuiltInAlarmSound.entries.forEach { preset ->
                DebugChip(
                    label = preset.displayName,
                    selected = state.previewingSound == preset,
                    testTag = "${YakTestTags.DEBUG_ALARM_SOUND_PREVIEW_PREFIX}${preset.resourceKey}",
                    onClick = { onIntent(DebugIntent.PreviewBuiltInSound(preset)) },
                )
            }
            DebugChip(
                label = "정지",
                selected = false,
                testTag = YakTestTags.DEBUG_ALARM_SOUND_STOP_BTN,
                onClick = { onIntent(DebugIntent.StopSoundPreview) },
            )
        }

        Spacer(Modifier.height(12.dp))
        DebugDivider()
        Spacer(Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(YakColors.CanvasBg)
                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val ringingLabel = if (state.scheduledSnapshot.isCurrentlyRinging) "울림 중" else "대기"
            Text(
                text = "OS 예약 현황 · $ringingLabel",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
            )
            val scheduledText = if (state.formattedScheduledSlots.isEmpty()) {
                "없음"
            } else {
                val preview = state.formattedScheduledSlots.take(3).joinToString(", ")
                val extra = if (state.formattedScheduledSlots.size > 3) {
                    " 외 ${state.formattedScheduledSlots.size - 3}건"
                } else {
                    " (총 ${state.formattedScheduledSlots.size}건)"
                }
                "$preview$extra"
            }
            Text(
                text = "• 예약 슬롯: $scheduledText",
                fontSize = 12.sp,
                color = YakColors.TextSecondary,
            )
            val snoozeText = if (state.formattedSnoozedSlots.isEmpty()) {
                "없음"
            } else {
                state.formattedSnoozedSlots.joinToString(", ")
            }
            Text(
                text = "• 스누즈 중: $snoozeText",
                fontSize = 12.sp,
                color = YakColors.TextSecondary,
            )
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DebugOutlineButton(
                label = "새로고침",
                enabled = !state.isBusy,
                testTag = YakTestTags.DEBUG_ALARM_REFRESH_BTN,
                onClick = { onIntent(DebugIntent.RefreshScheduledAlarms) },
                modifier = Modifier.weight(1f),
            )
            DebugOutlineButton(
                label = "강제 재동기화",
                enabled = !state.isBusy,
                testTag = YakTestTags.DEBUG_ALARM_RESYNC_BTN,
                onClick = { onIntent(DebugIntent.ResyncUpcomingAlarms) },
                modifier = Modifier.weight(1f),
            )
            DebugOutlineButton(
                label = "전체 중지",
                enabled = !state.isBusy,
                contentColor = YakColors.OnDangerRedTint,
                testTag = YakTestTags.DEBUG_ALARM_STOP_ALL_BTN,
                onClick = { onIntent(DebugIntent.StopAllAlarmsAndNotifications) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DummyDataSeedCard(
    storedDrugCount: Int,
    storedFolderCount: Int,
    enabled: Boolean,
    onSeed: (DebugSeedPreset) -> Unit,
    onClearAll: () -> Unit,
) {
    DebugCard {
        DebugSectionTitle(
            title = "② 복약 더미 데이터 원탭 주입",
            subtitle = "현재 저장됨: 약 ${storedDrugCount}건 · 폴더 ${storedFolderCount}개",
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DebugOutlineButton(
                label = "기본 복약 세트",
                enabled = enabled,
                testTag = YakTestTags.DEBUG_SEED_BASIC_BTN,
                onClick = { onSeed(DebugSeedPreset.BASIC_DAILY) },
                modifier = Modifier.weight(1f),
            )
            DebugOutlineButton(
                label = "DUR 충돌 세트",
                enabled = enabled,
                testTag = YakTestTags.DEBUG_SEED_DUR_CONFLICT_BTN,
                onClick = { onSeed(DebugSeedPreset.DUR_CONFLICT) },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DebugOutlineButton(
                label = "30일 캘린더 이력",
                enabled = enabled,
                testTag = YakTestTags.DEBUG_SEED_HISTORY_BTN,
                onClick = { onSeed(DebugSeedPreset.THIRTY_DAY_HISTORY) },
                modifier = Modifier.weight(1f),
            )
            DebugOutlineButton(
                label = "전체 초기화",
                enabled = enabled,
                contentColor = YakColors.OnDangerRedTint,
                testTag = YakTestTags.DEBUG_SEED_CLEAR_ALL_BTN,
                onClick = onClearAll,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenPreviewCard(
    onPreviewDur: (DebugDurPreviewScenario) -> Unit,
    onReplaySplash: () -> Unit,
    onReplayOnboarding: () -> Unit,
) {
    DebugCard {
        DebugSectionTitle(
            title = "③ 촬영 없이 화면 · 신호등 프리뷰",
            subtitle = "Gemini API를 호출하지 않고 가상 결과 화면과 진입 흐름을 열어요",
        )
        Spacer(Modifier.height(10.dp))

        Text(
            text = "DUR 결과 시나리오",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DebugDurPreviewScenario.entries.forEach { scenario ->
                val (bg, ink) = when (scenario) {
                    DebugDurPreviewScenario.SAFE -> YakColors.SafeGreenTint to YakColors.OnSafeGreenTint
                    DebugDurPreviewScenario.WARN -> YakColors.WarnYellowTint to YakColors.OnWarnYellowTint
                    DebugDurPreviewScenario.DANGER -> YakColors.DangerRedTint to YakColors.OnDangerRedTint
                    DebugDurPreviewScenario.UNMATCHED,
                    DebugDurPreviewScenario.SCAN_ERROR,
                    -> YakColors.CanvasBg to YakColors.TextPrimary
                }
                Box(
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .clip(DebugChipShape)
                        .background(bg)
                        .border(1.dp, YakColors.BorderSubtle, DebugChipShape)
                        .clickable(role = Role.Button) { onPreviewDur(scenario) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("${YakTestTags.DEBUG_PREVIEW_DUR_PREFIX}${scenario.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = scenario.label,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = ink,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DebugOutlineButton(
                label = "스플래시 다시 보기",
                testTag = YakTestTags.DEBUG_PREVIEW_SPLASH_BTN,
                onClick = onReplaySplash,
                modifier = Modifier.weight(1f),
            )
            DebugOutlineButton(
                label = "권한 온보딩 다시 보기",
                testTag = YakTestTags.DEBUG_PREVIEW_ONBOARDING_BTN,
                onClick = onReplayOnboarding,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun EnvironmentSnapshotCard(
    permissions: DeviceSettingsPermissions,
    info: DebugEnvironmentInfo,
    crashArmed: Boolean,
    onClickPermission: (SystemSettingsDestination) -> Unit,
    onClickCamera: () -> Unit,
    onSendNonFatal: () -> Unit,
    onClickCrash: () -> Unit,
) {
    DebugCard {
        DebugSectionTitle(
            title = "④ 출시 전 환경 · 광고 · 권한 스냅샷",
            subtitle = "각 권한 행을 누르면 OS 설정 화면으로 이동해요",
        )
        Spacer(Modifier.height(8.dp))

        PermissionSnapshotRow(
            label = "복약 알림",
            granted = permissions.notificationGranted,
            tag = "${YakTestTags.DEBUG_ENV_PERM_PREFIX}notification",
            onClick = { onClickPermission(SystemSettingsDestination.NOTIFICATION_SETTINGS) },
        )
        if (permissions.exactAlarm !is ExactAlarmPermissionStatus.NotApplicable) {
            DebugDivider()
            PermissionSnapshotRow(
                label = "정확한 알람",
                granted = permissions.exactAlarm is ExactAlarmPermissionStatus.Granted,
                tag = "${YakTestTags.DEBUG_ENV_PERM_PREFIX}exact_alarm",
                onClick = { onClickPermission(SystemSettingsDestination.EXACT_ALARM_SETTINGS) },
            )
        }
        if (permissions.fullScreenIntent !is FullScreenIntentPermissionStatus.NotApplicable) {
            DebugDivider()
            PermissionSnapshotRow(
                label = "전체 화면 알림 (FSI)",
                granted = permissions.fullScreenIntent is FullScreenIntentPermissionStatus.Granted,
                tag = "${YakTestTags.DEBUG_ENV_PERM_PREFIX}fsi",
                onClick = { onClickPermission(SystemSettingsDestination.FULL_SCREEN_INTENT_SETTINGS) },
            )
        }
        if (permissions.batteryOptimization !is BatteryOptimizationStatus.NotApplicable) {
            DebugDivider()
            PermissionSnapshotRow(
                label = "배터리 절전 해제",
                granted = permissions.batteryOptimization is BatteryOptimizationStatus.Unrestricted,
                tag = "${YakTestTags.DEBUG_ENV_PERM_PREFIX}battery",
                onClick = { onClickPermission(SystemSettingsDestination.APP_DETAILS_SETTINGS) },
            )
        }
        if (permissions.cameraPermission !is CameraPermissionStatus.NotApplicable) {
            DebugDivider()
            PermissionSnapshotRow(
                label = "카메라 촬영",
                granted = permissions.cameraPermission == CameraPermissionStatus.Granted,
                tag = "${YakTestTags.DEBUG_ENV_PERM_PREFIX}camera",
                onClick = onClickCamera,
            )
        }

        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(YakColors.CanvasBg)
                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            val adLabel = if (info.adUnitId.isBlank()) {
                "• 광고: 비활성 (1.0.0 무광고)"
            } else {
                val adBadge = if (info.isTestAdUnit) "TEST" else "PROD"
                "• 광고 단위 ID: ${info.adUnitId} [$adBadge]"
            }
            Text(
                text = adLabel,
                fontSize = 12.sp,
                color = YakColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "• 빌드: v${info.appVersionName} (${info.buildType}) · ${info.osVersionLabel.ifBlank { info.platformName }}",
                fontSize = 12.sp,
                color = YakColors.TextSecondary,
            )
            Text(
                text = "• DB v${info.databaseVersion} · allowBackup=${info.allowBackupEnabled} · Crashlytics=${if (info.isCrashlyticsEnabled) "ON" else "OFF"}",
                fontSize = 12.sp,
                color = YakColors.TextSecondary,
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DebugOutlineButton(
                label = "비치명 로그 전송",
                testTag = YakTestTags.DEBUG_SEND_NON_FATAL_BTN,
                onClick = onSendNonFatal,
                modifier = Modifier.weight(1f),
            )
            DebugPrimaryButton(
                label = if (crashArmed) "한 번 더 눌러 크래시" else "테스트 크래시 (2회)",
                backgroundColor = if (crashArmed) YakColors.DangerRed else YakColors.DangerRedTint,
                contentColor = if (crashArmed) Color.White else YakColors.OnDangerRedTint,
                testTag = YakTestTags.DEBUG_TRIGGER_CRASH_BTN,
                onClick = onClickCrash,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PermissionSnapshotRow(
    label: String,
    granted: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = YakColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .clip(DebugBadgeShape)
                .background(if (granted) YakColors.SafeGreenTint else YakColors.WarnYellowTint)
                .padding(horizontal = 9.dp, vertical = 3.dp),
        ) {
            Text(
                text = if (granted) "O 허용" else "X 필요",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (granted) YakColors.OnSafeGreenTint else YakColors.OnWarnYellowTint,
            )
        }
        YakChevronRightIcon(
            tint = YakColors.TextMuted,
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun DebugCard(
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DebugCardShape)
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, DebugCardShape)
            .padding(18.dp),
        content = content,
    )
}

@Composable
private fun DebugSectionTitle(
    title: String,
    subtitle: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.TextPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = subtitle,
            fontSize = 12.5.sp,
            lineHeight = 1.4.em,
            color = YakColors.TextMuted,
        )
    }
}

@Composable
private fun DebugDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(YakColors.DividerSubtle),
    )
}

@Composable
private fun DebugPrimaryButton(
    label: String,
    backgroundColor: Color,
    contentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 44.dp)
            .testTag(testTag),
        shape = DebugButtonShape,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
        elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
        colors = ButtonDefaults.buttonColors(
            backgroundColor = backgroundColor,
            contentColor = contentColor,
        ),
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DebugOutlineButton(
    label: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = YakColors.TextPrimary,
) {
    Box(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(DebugButtonShape)
            .background(YakColors.CanvasBg)
            .border(1.dp, YakColors.BorderSubtle, DebugButtonShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) contentColor else YakColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DebugChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(DebugChipShape)
            .background(if (selected) YakColors.SafeGreenTint else YakColors.CanvasBg)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                shape = DebugChipShape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) YakColors.OnSafeGreenTint else YakColors.TextSecondary,
        )
    }
}
