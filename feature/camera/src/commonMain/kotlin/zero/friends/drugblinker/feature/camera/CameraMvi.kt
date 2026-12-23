package zero.friends.drugblinker.feature.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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

data class CameraUiState(
    val flashEnabled: Boolean = false,
) : UiState

sealed interface CameraIntent : UiIntent {
    data object CaptureBag : CameraIntent
    data object ToggleFlash : CameraIntent
    data object Close : CameraIntent
}

sealed interface CameraEffect : UiEffect {
    data object NavigateToDurResult : CameraEffect
    data object NavigateBack : CameraEffect
}

class CameraViewModel : MviViewModel<CameraUiState, CameraIntent, CameraEffect>(CameraUiState()) {
    override fun onIntent(intent: CameraIntent) {
        when (intent) {
            CameraIntent.CaptureBag -> sendEffect(CameraEffect.NavigateToDurResult)
            CameraIntent.ToggleFlash -> updateState { copy(flashEnabled = !flashEnabled) }
            CameraIntent.Close -> sendEffect(CameraEffect.NavigateBack)
        }
    }
}

/** Strictly NO banner ad and NO bottom navigation bar on camera screen. */
@Composable
fun CameraScreen(
    onIntent: (CameraIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.TrafficHousing)
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "✕",
                color = Color.White,
                fontSize = 20.sp,
                modifier = Modifier
                    .clickable { onIntent(CameraIntent.Close) }
                    .testTag(YakTestTags.CAMERA_CLOSE_BTN),
            )
            Text("🔒 원본 사진은 서버에 저장되지 않아요", color = Color.White, fontSize = 12.sp)
            Text("⚡", color = Color.White, fontSize = 18.sp)
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("약 이름이 적힌 약봉투 앞면을 네모 안에 맞춰주세요", color = Color.White, fontSize = 14.sp)
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .height(340.dp)
                    .border(3.dp, YakColors.SafeGreenBright, RoundedCornerShape(24.dp)),
            )
        }

        Box(
            modifier = Modifier
                .size(76.dp)
                .background(Color.White, CircleShape)
                .padding(6.dp)
                .background(YakColors.SafeGreen, CircleShape)
                .clickable { onIntent(CameraIntent.CaptureBag) }
                .testTag(YakTestTags.CAMERA_SHUTTER_BTN),
            contentAlignment = Alignment.Center,
        ) {
            Text("촬영", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}
