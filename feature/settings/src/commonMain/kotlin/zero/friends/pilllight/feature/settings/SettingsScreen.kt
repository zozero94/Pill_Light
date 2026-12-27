package zero.friends.pilllight.feature.settings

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import zero.friends.pilllight.core.designsystem.YakAnimatedBottomSheet
import zero.friends.pilllight.core.designsystem.YakChevronLeftIcon
import zero.friends.pilllight.core.designsystem.YakChevronRightIcon
import zero.friends.pilllight.core.designsystem.YakCloseIconButton
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.AppThemeMode
import zero.friends.pilllight.core.model.BatteryOptimizationStatus

private val SettingsCardShape = RoundedCornerShape(20.dp)
private val ThemeTrackShape = RoundedCornerShape(14.dp)
private val ThemePillShape = RoundedCornerShape(10.dp)
private val StatusBadgeShape = RoundedCornerShape(999.dp)

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onIntent: (SettingsIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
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
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .statusBarsPadding()
                .navigationBarsPadding()
                .then(
                    if (state.hasVisibleOverlay) {
                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    } else {
                        Modifier
                    },
                ),
        ) {
            // Top bar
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
                            enabled = !state.isResetting,
                            role = Role.Button,
                            onClick = { onIntent(SettingsIntent.NavigateBack) },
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
                    text = "설정",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    color = YakColors.TextPrimary,
                    modifier = Modifier.semantics { heading() },
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp)
                    .padding(top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                AnimatedVisibility(
                    visible = state.feedbackMessage != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    val message = state.feedbackMessage.orEmpty()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(YakColors.SafeGreenTint)
                            .border(1.dp, YakColors.SafeGreen.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                            .clickable(role = Role.Button) { onIntent(SettingsIntent.DismissFeedback) }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .testTag(YakTestTags.SETTINGS_FEEDBACK_BANNER),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = message,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = YakColors.OnSafeGreenTint,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "확인",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }

                // Card 1: Notifications & Permissions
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
                            text = "제시간에 알림을 받고 약봉투를 찍기 위해 필요한 설정이에요",
                            fontSize = 13.sp,
                            lineHeight = 1.42.em,
                            color = YakColors.TextMuted,
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    SettingsStatusRow(
                        title = "복약 알림",
                        subtitle = null,
                        badge = if (state.permissions.notificationGranted) {
                            StatusBadgeSpec.Safe("허용됨")
                        } else {
                            StatusBadgeSpec.Caution("꺼짐")
                        },
                        testTag = YakTestTags.SETTINGS_NOTIFICATION_ROW,
                        onClick = { onIntent(SettingsIntent.ClickNotificationPermission) },
                    )

                    if (state.permissions.batteryOptimization !is BatteryOptimizationStatus.NotApplicable) {
                        SettingsDivider()
                        val isUnrestricted = state.permissions.batteryOptimization is BatteryOptimizationStatus.Unrestricted
                        SettingsStatusRow(
                            title = "배터리 절전 제한",
                            subtitle = "절전 중에도 정각 알림이 울리도록 설정",
                            badge = if (isUnrestricted) {
                                StatusBadgeSpec.Safe("제한 없음")
                            } else {
                                StatusBadgeSpec.Caution("해제 권장")
                            },
                            testTag = YakTestTags.SETTINGS_BATTERY_ROW,
                            onClick = { onIntent(SettingsIntent.ClickBatteryOptimization) },
                        )
                    }

                    SettingsDivider()

                    SettingsStatusRow(
                        title = "카메라 촬영",
                        subtitle = null,
                        badge = if (state.permissions.cameraGranted) {
                            StatusBadgeSpec.Safe("허용됨")
                        } else {
                            StatusBadgeSpec.Caution("꺼짐")
                        },
                        testTag = YakTestTags.SETTINGS_CAMERA_ROW,
                        onClick = { onIntent(SettingsIntent.ClickCameraPermission) },
                    )
                }

                // Card 2: Theme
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
                        selectedMode = state.themeMode,
                        onSelect = { onIntent(SettingsIntent.SelectThemeMode(it)) },
                    )
                }

                // Card 3: Data Reset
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
                                enabled = !state.isResetting,
                                role = Role.Button,
                                onClick = { onIntent(SettingsIntent.ClickResetAllData) },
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
                            val resetSubtitle = if (state.hasStoredRecords) {
                                "등록된 약 ${state.storedDrugCount}개 · 폴더 ${state.storedFolderCount}개를\n기기에서 모두 지워요"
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
                                color = if (state.hasStoredRecords) YakColors.DangerRed else YakColors.TextMuted,
                            )
                            YakChevronRightIcon(
                                tint = if (state.hasStoredRecords) YakColors.DangerRed else YakColors.TextMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                // Card 4: Info & Legal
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
                        onClick = { onIntent(SettingsIntent.ClickPrivacyPolicy) },
                    )
                    SettingsDivider()
                    SettingsNavigationRow(
                        title = "데이터 출처 및 의학 면책 안내",
                        testTag = YakTestTags.SETTINGS_DISCLAIMER_ROW,
                        onClick = { onIntent(SettingsIntent.ClickDataSourceAndDisclaimer) },
                    )
                    SettingsDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .padding(vertical = 8.dp)
                            .testTag(YakTestTags.SETTINGS_VERSION_TEXT),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "앱 버전",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = YakColors.TextPrimary,
                        )
                        Text(
                            text = formattedVersion,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = YakColors.TextMuted,
                        )
                    }
                }

                Text(
                    text = "촬영한 약봉투 사진은 서버에 보관되지 않으며 복약 기록은 기기 내부에만 저장됩니다. " +
                        "식약처 공공데이터 기반 참고 정보이며 의사·약사의 복약 지도를 대신하지 않습니다.",
                    fontSize = 12.sp,
                    lineHeight = 1.52.em,
                    color = YakColors.TextMuted,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }

        // Animated Bottom Sheets (shared YakAnimatedBottomSheet)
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
                SettingsSheetState.PrivacyPolicySummary -> PrivacyPolicySummarySheetContent(
                    onDismiss = { onIntent(SettingsIntent.DismissSheet) },
                )
                SettingsSheetState.DataSourceAndDisclaimer -> DataSourceDisclaimerSheetContent(
                    onDismiss = { onIntent(SettingsIntent.DismissSheet) },
                )
            }
        }

        // Reset Confirmation Dialog
        when (val dialog = state.dialogState) {
            SettingsDialogState.Hidden -> Unit
            is SettingsDialogState.ConfirmResetAllData -> {
                AlertDialog(
                    onDismissRequest = { onIntent(SettingsIntent.DismissDialog) },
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
                            text = "등록된 약 ${dialog.drugCount}개와 폴더 ${dialog.folderCount}개, 예약된 알림이 모두 삭제돼요. " +
                                "삭제한 기록은 복구할 수 없으며 화면 테마 설정은 유지돼요.",
                            fontSize = 14.sp,
                            lineHeight = 1.5.em,
                            color = YakColors.TextSecondary,
                        )
                    },
                    confirmButton = {
                        TextButton(
                            enabled = !state.isResetting,
                            onClick = { onIntent(SettingsIntent.ConfirmResetAllData) },
                            modifier = Modifier.testTag(YakTestTags.SETTINGS_RESET_CONFIRM_BTN),
                        ) {
                            Text(
                                text = if (state.isResetting) "삭제 중..." else "전체 삭제",
                                fontWeight = FontWeight.Bold,
                                color = YakColors.DangerRed,
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(
                            enabled = !state.isResetting,
                            onClick = { onIntent(SettingsIntent.DismissDialog) },
                            modifier = Modifier.testTag(YakTestTags.SETTINGS_RESET_CANCEL_BTN),
                        ) {
                            Text(
                                text = "취소",
                                color = YakColors.TextSecondary,
                            )
                        }
                    },
                    shape = RoundedCornerShape(20.dp),
                    backgroundColor = YakColors.CardWhite,
                )
            }
        }
    }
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
    }
    val badgeTextColor = when (badge) {
        is StatusBadgeSpec.Safe -> YakColors.OnSafeGreenTint
        // Light mode: #1F2937 dark charcoal on #FEF9C3. Dark mode: #FACC15 on #332B10.
        is StatusBadgeSpec.Caution -> YakColors.OnWarnYellowTint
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
    val options = listOf(
        AppThemeMode.SYSTEM to "시스템 설정",
        AppThemeMode.LIGHT to "라이트",
        AppThemeMode.DARK to "다크",
    )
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
        options.forEach { (mode, label) ->
            val isSelected = mode == selectedMode
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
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
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) Color.White else YakColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = if (isAlreadyUnrestricted) {
                "배터리 제한이 이미 해제돼 있어요"
            } else {
                "배터리 절전 제한을 풀어주세요"
            },
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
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

    Text(
        text = if (isAlreadyUnrestricted) {
            "절전 모드에서도 복약 알림이 안정적으로 동작하도록 설정되어 있어요."
        } else {
            "절전 모드가 켜져 있으면 복약 알림이\n늦게 울릴 수 있어요."
        },
        fontSize = 14.sp,
        lineHeight = 1.48.em,
        color = YakColors.TextSecondary,
    )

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

    Button(
        onClick = onOpenSettings,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag(YakTestTags.SETTINGS_BATTERY_SHEET_OPEN_BTN),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
        colors = ButtonDefaults.buttonColors(
            backgroundColor = YakColors.SafeGreen,
            contentColor = Color.White,
        ),
    ) {
        Text(
            text = "앱 설정 열기",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}

@Composable
private fun GuideStepRow(
    stepNumber: String,
    text: androidx.compose.ui.text.AnnotatedString,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(YakColors.SafeGreen),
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
private fun ColumnScope.PrivacyPolicySummarySheetContent(
    onDismiss: () -> Unit,
) {
    SheetHeaderWithClose(
        title = "개인정보처리방침 요약",
        onDismiss = onDismiss,
    )
    InfoBulletCard(
        items = listOf(
            "복약 기록·약봉투·알람 내역은 기기 내부 DB에만 저장됩니다.",
            "촬영한 약봉투 사진은 약 이름 추출 직후 즉시 폐기되며 서버에 보관되지 않습니다.",
            "오류 진단 및 이용 통계에는 약 이름·성분·처방 사진이 포함되지 않습니다.",
        ),
    )
    Text(
        text = "정식 웹 개인정보처리방침 주소가 연결되면 이 메뉴에서 전체 약관 페이지로 바로 이동합니다.",
        fontSize = 12.sp,
        lineHeight = 1.45.em,
        color = YakColors.TextMuted,
    )
    SheetConfirmButton(label = "닫기", onClick = onDismiss)
}

@Composable
private fun ColumnScope.DataSourceDisclaimerSheetContent(
    onDismiss: () -> Unit,
) {
    SheetHeaderWithClose(
        title = "데이터 출처 및 의학 면책 안내",
        onDismiss = onDismiss,
    )
    InfoBulletCard(
        items = listOf(
            "의약품 기본 정보·낱알 식별·병용금기(DUR) 데이터는 식품의약품안전처 공공데이터를 기반으로 제공합니다.",
            "사진 인식 결과와 복용 알림 추천은 참고용 정보이며 오인식 가능성이 있습니다.",
            "정확한 복용량·병용 가능 여부는 처방 의사 또는 조제 약사와 반드시 상담하세요.",
        ),
    )
    SheetConfirmButton(label = "확인", onClick = onDismiss)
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = "•",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.SafeGreen,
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
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        shape = RoundedCornerShape(16.dp),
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
