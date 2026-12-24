package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

@Immutable
data class YakEmptyCardAction(
    val label: String,
    val onClick: () -> Unit,
    val testTag: String? = null,
    val showCameraIcon: Boolean = false,
)

@Composable
fun YakEmptyStateCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    primaryAction: YakEmptyCardAction? = null,
    secondaryAction: YakEmptyCardAction? = null,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        YakCapsuleBadgeIcon(
            modifier = Modifier.size(64.dp),
            cornerRadius = 18.dp,
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 1.35.em,
                color = YakColors.TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = subtitle,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 1.5.em,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }

        if (primaryAction != null || secondaryAction != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (primaryAction != null) {
                    Button(
                        onClick = primaryAction.onClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .then(
                                if (primaryAction.testTag != null) {
                                    Modifier.testTag(primaryAction.testTag)
                                } else {
                                    Modifier
                                },
                            ),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = YakColors.SafeGreenDark,
                            contentColor = Color.White,
                        ),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (primaryAction.showCameraIcon) {
                                YakCameraIcon(
                                    tint = Color.White,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Text(
                                text = primaryAction.label,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 1.32.em,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                if (secondaryAction != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(YakColors.SafeGreenTint)
                            .clickable(role = Role.Button, onClick = secondaryAction.onClick)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .then(
                                if (secondaryAction.testTag != null) {
                                    Modifier.testTag(secondaryAction.testTag)
                                } else {
                                    Modifier
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = secondaryAction.label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 1.32.em,
                            textAlign = TextAlign.Center,
                            color = YakColors.OnSafeGreenTint,
                        )
                    }
                }
            }
        }
    }
}
