package zero.friends.pilllight.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import zero.friends.pilllight.core.designsystem.YakCameraIcon
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.designsystem.YakTrafficLightEmblem
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState

data class PermissionGrantStatus(
    val cameraGranted: Boolean = false,
    val notificationGranted: Boolean = false,
) {
    val allRequiredGranted: Boolean get() = cameraGranted && notificationGranted
}

sealed interface PermissionPromptState {
    data object NotRequestedYet : PermissionPromptState
    data object DeniedDialogVisible : PermissionPromptState
    data object DeniedDialogDismissed : PermissionPromptState
    data object AllGranted : PermissionPromptState
}

sealed interface OnboardingStep {
    data object Splash : OnboardingStep
    data class Permissions(
        val promptState: PermissionPromptState = PermissionPromptState.NotRequestedYet,
    ) : OnboardingStep
    data object Skipped : OnboardingStep
}

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.Splash,
    val permissions: PermissionGrantStatus = PermissionGrantStatus(),
) : UiState {
    val splashCompleted: Boolean get() = step !is OnboardingStep.Splash
    val cameraGranted: Boolean get() = permissions.cameraGranted
    val notificationGranted: Boolean get() = permissions.notificationGranted
    val allRequiredGranted: Boolean get() = permissions.allRequiredGranted
    val skippedPermissions: Boolean get() = step is OnboardingStep.Skipped
    val hasRequestedPermissions: Boolean
        get() = when (val s = step) {
            is OnboardingStep.Permissions -> s.promptState != PermissionPromptState.NotRequestedYet
            else -> false
        }
    val showSettingsDialog: Boolean
        get() = (step as? OnboardingStep.Permissions)?.promptState == PermissionPromptState.DeniedDialogVisible
    val canEnterMainApp: Boolean get() = allRequiredGranted || skippedPermissions
}

sealed interface OnboardingIntent : UiIntent {
    data object CompleteSplash : OnboardingIntent

    data class SyncInitialPermissions(
        val cameraGranted: Boolean,
        val notificationGranted: Boolean,
    ) : OnboardingIntent

    data object ClickAllowAll : OnboardingIntent

    data object ClickSkip : OnboardingIntent

    data object DismissSettingsDialog : OnboardingIntent

    data object ConfirmOpenSettings : OnboardingIntent

    data class OnPermissionsResult(
        val cameraGranted: Boolean,
        val notificationGranted: Boolean,
    ) : OnboardingIntent
}

enum class AppSettingsTarget {
    APP_SETTINGS,
    NOTIFICATION_SETTINGS,
}

sealed interface OnboardingEffect : UiEffect {
    data object RequestSystemPermissions : OnboardingEffect
    data class OpenAppSettings(val target: AppSettingsTarget) : OnboardingEffect
    data object ContinueToHome : OnboardingEffect
}

class OnboardingViewModel : MviViewModel<OnboardingUiState, OnboardingIntent, OnboardingEffect>(
    initialState = OnboardingUiState(),
) {
    override fun onIntent(intent: OnboardingIntent) {
        when (intent) {
            OnboardingIntent.CompleteSplash -> {
                if (currentState.step is OnboardingStep.Splash) {
                    val prompt = if (currentState.allRequiredGranted) {
                        PermissionPromptState.AllGranted
                    } else {
                        PermissionPromptState.NotRequestedYet
                    }
                    updateState { copy(step = OnboardingStep.Permissions(prompt)) }
                }
            }

            is OnboardingIntent.SyncInitialPermissions -> {
                val updated = PermissionGrantStatus(
                    cameraGranted = intent.cameraGranted,
                    notificationGranted = intent.notificationGranted,
                )
                updateState {
                    val nextStep = when (val s = step) {
                        is OnboardingStep.Permissions -> {
                            if (updated.allRequiredGranted) {
                                OnboardingStep.Permissions(PermissionPromptState.AllGranted)
                            } else {
                                s
                            }
                        }
                        else -> s
                    }
                    copy(step = nextStep, permissions = updated)
                }
            }

            OnboardingIntent.ClickAllowAll -> {
                if (currentState.allRequiredGranted) {
                    sendEffect(OnboardingEffect.ContinueToHome)
                } else {
                    sendEffect(OnboardingEffect.RequestSystemPermissions)
                }
            }

            OnboardingIntent.ClickSkip -> {
                updateState { copy(step = OnboardingStep.Skipped) }
                sendEffect(OnboardingEffect.ContinueToHome)
            }

            OnboardingIntent.DismissSettingsDialog -> {
                updateState {
                    val nextStep = if (step is OnboardingStep.Permissions) {
                        OnboardingStep.Permissions(PermissionPromptState.DeniedDialogDismissed)
                    } else {
                        step
                    }
                    copy(step = nextStep)
                }
            }

            OnboardingIntent.ConfirmOpenSettings -> {
                val target = if (currentState.cameraGranted && !currentState.notificationGranted) {
                    AppSettingsTarget.NOTIFICATION_SETTINGS
                } else {
                    AppSettingsTarget.APP_SETTINGS
                }
                updateState {
                    val nextStep = if (step is OnboardingStep.Permissions) {
                        OnboardingStep.Permissions(PermissionPromptState.DeniedDialogDismissed)
                    } else {
                        step
                    }
                    copy(step = nextStep)
                }
                sendEffect(OnboardingEffect.OpenAppSettings(target))
            }

            is OnboardingIntent.OnPermissionsResult -> {
                val updated = PermissionGrantStatus(
                    cameraGranted = intent.cameraGranted,
                    notificationGranted = intent.notificationGranted,
                )
                val prompt = if (updated.allRequiredGranted) {
                    PermissionPromptState.AllGranted
                } else {
                    PermissionPromptState.DeniedDialogVisible
                }
                updateState {
                    val nextStep = if (step is OnboardingStep.Skipped && !updated.allRequiredGranted) {
                        step
                    } else {
                        OnboardingStep.Permissions(prompt)
                    }
                    copy(step = nextStep, permissions = updated)
                }
                if (updated.allRequiredGranted) {
                    sendEffect(OnboardingEffect.ContinueToHome)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    state: OnboardingUiState,
    onIntent: (OnboardingIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Scrollable upper content: stays spacious at normal font size, scrolls smoothly at 1.5x~2.0x font scale
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp)
                .padding(top = 24.dp, bottom = 16.dp),
        ) {
            // Decorative horizontal pill traffic-light emblem
            YakTrafficLightEmblem(decorativeOnly = true)

            Spacer(Modifier.height(20.dp))

            Text(
                text = "약봉투 찍고 제시간에 알림 받으려면\n딱 2가지만 허용해 주세요",
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 1.38.em,
                letterSpacing = (-0.5).sp,
                color = YakColors.TextPrimary,
                modifier = Modifier.semantics { heading() },
            )

            Spacer(Modifier.height(10.dp))

            Text(
                text = "꼭 필요한 권한만 받으며 광고·마케팅 용도로 쓰지 않아요",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 1.48.em,
                color = YakColors.TextSecondary,
            )

            Spacer(Modifier.height(28.dp))

            // Permission White Card (2 rows + 1px full-width divider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(YakColors.CardWhite)
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp)),
            ) {
                // Row 1: Camera Access (optional per store policy; required only for bag scan)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {}
                        .padding(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(44.dp)
                            .background(YakColors.SafeGreenTintSoft, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        YakCameraIcon(tint = YakColors.OnSafeGreenTint, modifier = Modifier.size(22.dp))
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "카메라 접근 (선택)",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 1.35.em,
                                color = YakColors.TextPrimary,
                            )
                            if (state.cameraGranted) {
                                Text(
                                    text = "✓ 허용됨",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 1.35.em,
                                    color = YakColors.OnSafeGreenTint,
                                    modifier = Modifier.clearAndSetSemantics {
                                        text = AnnotatedString("허용됨")
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "종이 약봉투를 찍어 약 이름과 복용 횟수를 자동으로 읽어요",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 1.48.em,
                            color = YakColors.TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .background(YakColors.SafeGreenTint, RoundedCornerShape(14.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "🔒 원본 사진은 서버에 저장되지 않아요",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 1.38.em,
                                color = YakColors.OnSafeGreenTint,
                                letterSpacing = (-0.2).sp,
                                modifier = Modifier.clearAndSetSemantics {
                                    text = AnnotatedString("원본 사진은 서버에 저장되지 않아요")
                                },
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(YakColors.DividerSubtle),
                )

                // Row 2: Medication Notifications (optional per store policy)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {}
                        .padding(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(44.dp)
                            .background(YakColors.WarnYellowTint, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        RingingBellOutlineIcon(tint = YakColors.OnWarnYellowTint, modifier = Modifier.size(22.dp))
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "복약 알림 (선택)",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 1.35.em,
                                color = YakColors.TextPrimary,
                            )
                            if (state.notificationGranted) {
                                Text(
                                    text = "✓ 허용됨",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 1.35.em,
                                    color = YakColors.OnSafeGreenTint,
                                    modifier = Modifier.clearAndSetSemantics {
                                        text = AnnotatedString("허용됨")
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "식후 복약 시간과 최소 간격 자동 보정 알림을 놓치지 않게 알려드려요",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 1.48.em,
                            color = YakColors.TextSecondary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Accessible >= 48dp skip action so optional permissions are never forced
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) { onIntent(OnboardingIntent.ClickSkip) }
                    .padding(horizontal = 8.dp, vertical = 10.dp)
                    .testTag(YakTestTags.PERMISSION_SKIP_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "권한 없이 상비약 초성 검색 먼저 둘러보기",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 1.45.em,
                    color = YakColors.TextMuted,
                    textAlign = TextAlign.Center,
                    textDecoration = TextDecoration.Underline,
                )
            }
        }

        // Sticky bottom CTA: always visible, expands height smoothly on 200% font scale
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(YakColors.CanvasBg)
                .padding(horizontal = 20.dp)
                .padding(top = 10.dp, bottom = 24.dp),
        ) {
            Button(
                onClick = { onIntent(OnboardingIntent.ClickAllowAll) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag(YakTestTags.PERMISSION_ALLOW_BTN),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = YakColors.SafeGreen,
                    contentColor = Color.White,
                ),
            ) {
                Text(
                    text = if (state.allRequiredGranted) "권한 허용 완료 · 시작하기" else "한 번에 허용하고 시작하기",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 1.32.em,
                    textAlign = TextAlign.Center,
                    letterSpacing = (-0.2).sp,
                )
            }
        }

        if (state.showSettingsDialog) {
            val (dialogTitle, dialogBody, confirmLabel) = when {
                state.cameraGranted && !state.notificationGranted -> Triple(
                    "복약 알림을 켜 주세요",
                    "제시간에 복약 알림을 받으려면 알림 권한이 필요해요. 알림 설정 화면으로 바로 이동할까요?",
                    "알림 설정으로 이동",
                )
                !state.cameraGranted && state.notificationGranted -> Triple(
                    "카메라 권한을 켜 주세요",
                    "약봉투를 촬영해 자동으로 읽으려면 카메라 권한이 필요해요. 설정 화면에서 카메라 권한을 허용해 주세요.",
                    "설정으로 이동",
                )
                else -> Triple(
                    "카메라·알림 권한을 켜 주세요",
                    "약봉투 촬영과 복약 알림을 사용하려면 설정에서 카메라와 알림 권한을 허용해야 해요. 설정 화면으로 이동할까요?",
                    "설정으로 이동",
                )
            }

            AlertDialog(
                onDismissRequest = { onIntent(OnboardingIntent.DismissSettingsDialog) },
                title = {
                    Text(
                        text = dialogTitle,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.TextPrimary,
                    )
                },
                text = {
                    Text(
                        text = dialogBody,
                        fontSize = 14.sp,
                        lineHeight = 1.5.em,
                        color = YakColors.TextSecondary,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { onIntent(OnboardingIntent.ConfirmOpenSettings) },
                    ) {
                        Text(
                            text = confirmLabel,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { onIntent(OnboardingIntent.DismissSettingsDialog) },
                    ) {
                        Text(
                            text = "나중에 하기",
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

@Composable
private fun RingingBellOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokeWidth = 1.9.dp.toPx()
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val bell = Path().apply {
                moveTo(w * 0.22f, h * 0.74f)
                lineTo(w * 0.28f, h * 0.64f)
                lineTo(w * 0.28f, h * 0.44f)
                cubicTo(w * 0.28f, h * 0.26f, w * 0.38f, h * 0.18f, w * 0.50f, h * 0.18f)
                cubicTo(w * 0.62f, h * 0.18f, w * 0.72f, h * 0.26f, w * 0.72f, h * 0.44f)
                lineTo(w * 0.72f, h * 0.64f)
                lineTo(w * 0.78f, h * 0.74f)
                close()
            }
            val stemStart = Offset(w * 0.50f, h * 0.11f)
            val stemEnd = Offset(w * 0.50f, h * 0.18f)
            val clapperTopLeft = Offset(w * 0.41f, h * 0.72f)
            val clapperSize = Size(w * 0.18f, h * 0.16f)
            val leftWaveTopLeft = Offset(w * 0.08f, h * 0.20f)
            val rightWaveTopLeft = Offset(w * 0.66f, h * 0.20f)
            val waveSize = Size(w * 0.26f, h * 0.34f)
            onDrawBehind {
                drawPath(path = bell, color = tint, style = stroke)
                drawLine(color = tint, start = stemStart, end = stemEnd, strokeWidth = strokeWidth, cap = StrokeCap.Round)
                drawArc(color = tint, startAngle = 15f, sweepAngle = 150f, useCenter = false, topLeft = clapperTopLeft, size = clapperSize, style = stroke)
                drawArc(color = tint, startAngle = 195f, sweepAngle = 55f, useCenter = false, topLeft = leftWaveTopLeft, size = waveSize, style = stroke)
                drawArc(color = tint, startAngle = 290f, sweepAngle = 55f, useCenter = false, topLeft = rightWaveTopLeft, size = waveSize, style = stroke)
            }
        },
    )
}
