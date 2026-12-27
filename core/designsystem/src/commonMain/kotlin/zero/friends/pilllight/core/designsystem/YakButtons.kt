package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val AddDrugOutlineButtonShape = RoundedCornerShape(14.dp)

@Composable
fun YakAddDrugOutlineButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "+ 약 추가하기",
    enabled: Boolean = true,
    testTag: String? = null,
) {
    val borderColor = if (LocalYakColors.current.isDark) {
        YakColors.OnSafeGreenTint.copy(alpha = 0.45f)
    } else {
        YakColors.SafeGreen.copy(alpha = 0.45f)
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(AddDrugOutlineButtonShape)
            .background(YakColors.CardWhite)
            .border(1.dp, borderColor, AddDrugOutlineButtonShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.OnSafeGreenTint,
        )
    }
}
