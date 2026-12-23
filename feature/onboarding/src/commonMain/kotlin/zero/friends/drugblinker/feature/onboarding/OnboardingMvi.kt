package zero.friends.drugblinker.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.friends.drugblinker.core.designsystem.YakColors
import zero.friends.drugblinker.core.designsystem.YakTestTags
import zero.friends.drugblinker.core.mvi.MviViewModel
import zero.friends.drugblinker.core.mvi.UiEffect
import zero.friends.drugblinker.core.mvi.UiIntent
import zero.friends.drugblinker.core.mvi.UiState

data class OnboardingUiState(
    val cameraGranted: Boolean = false,
    val alarmGranted: Boolean = false,
) : UiState

sealed interface OnboardingIntent : UiIntent {
    data object AllowAllAndStart : OnboardingIntent
    data object SkipForNow : OnboardingIntent
}

sealed interface OnboardingEffect : UiEffect {
    data object NavigateToHome : OnboardingEffect
}

class OnboardingViewModel : MviViewModel<OnboardingUiState, OnboardingIntent, OnboardingEffect>(
    initialState = OnboardingUiState(),
) {
    override fun onIntent(intent: OnboardingIntent) {
        when (intent) {
            OnboardingIntent.AllowAllAndStart -> {
                updateState { copy(cameraGranted = true, alarmGranted = true) }
                sendEffect(OnboardingEffect.NavigateToHome)
            }

            OnboardingIntent.SkipForNow -> {
                sendEffect(OnboardingEffect.NavigateToHome)
            }
        }
    }
}

@Composable
fun OnboardingScreen(
    onIntent: (OnboardingIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Spacer(Modifier.height(24.dp))
            Text(
                text = "약봉투 찍고 제시간에 알림 받으려면\n딱 2가지만 허용해 주세요",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                lineHeight = 32.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "꼭 필요한 권한만 받으며 광고·마케팅 용도로 쓰지 않아요",
                fontSize = 14.sp,
                color = YakColors.TextSecondary,
            )
            Spacer(Modifier.height(24.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column {
                    Text("카메라 접근 (필수)", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = YakColors.TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text("종이 약봉투를 찍어 약 이름과 복용 횟수를 자동으로 읽어요", fontSize = 14.sp, color = YakColors.TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    Text("🔒 원본 사진은 서버에 저장되지 않아요", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = YakColors.SafeGreen)
                }
                Column {
                    Text("알림 · 정각 알람 (필수)", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = YakColors.TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text("식후 복약 시간과 최소 간격 자동 보정 알람을 울려드려요", fontSize = 14.sp, color = YakColors.TextSecondary)
                }
            }
        }

        Button(
            onClick = { onIntent(OnboardingIntent.AllowAllAndStart) },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .testTag(YakTestTags.PERMISSION_ALLOW_BTN),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(backgroundColor = YakColors.SafeGreen, contentColor = Color.White),
        ) {
            Text("한 번에 허용하고 시작하기", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}
