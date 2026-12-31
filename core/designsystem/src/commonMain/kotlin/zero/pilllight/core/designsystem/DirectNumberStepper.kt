package zero.pilllight.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun DirectNumberStepper(
    value: Int,
    min: Int,
    max: Int,
    unit: String,
    accessibilityLabel: String,
    testTagPrefix: String,
    onValueChange: (Int) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var textValue by remember { mutableStateOf(value.toString()) }
    var isFocused by remember { mutableStateOf(false) }

    LaunchedEffect(value, isFocused) {
        if (!isFocused) {
            textValue = value.toString()
        }
    }

    val maxDigits = max.toString().length
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 2f)
    val inputBoxWidth = (60f * (1f + (fontScale - 1f) * 0.45f)).dp.coerceIn(60.dp, 84.dp)

    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepperCircleButton(
            label = "−",
            contentDesc = "$accessibilityLabel 줄이기",
            testTag = "${testTagPrefix}_dec",
            enabled = value > min,
            onClick = {
                focusManager.clearFocus()
                val next = (value - 1).coerceIn(min, max)
                textValue = next.toString()
                onValueChange(next)
            },
        )

        BasicTextField(
            value = textValue,
            onValueChange = { raw ->
                val rawDigits = raw.filter { it.isDigit() }
                val digitsOnly = if (maxDigits == 1 && rawDigits.length > 1) {
                    val prevChar = textValue.singleOrNull()
                    when {
                        rawDigits.length == 2 && prevChar != null && rawDigits[0] == prevChar ->
                            rawDigits[1].toString()
                        rawDigits.length == 2 && prevChar != null && rawDigits[1] == prevChar ->
                            rawDigits[0].toString()
                        else -> rawDigits.takeLast(1)
                    }
                } else {
                    rawDigits.take(maxDigits)
                }
                textValue = digitsOnly
                digitsOnly.toIntOrNull()?.let { parsed ->
                    onValueChange(parsed.coerceIn(min, max))
                }
            },
            singleLine = true,
            textStyle = TextStyle(
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YakColors.TextPrimary,
                textAlign = TextAlign.Center,
            ),
            cursorBrush = SolidColor(YakColors.SafeGreen),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = { focusManager.clearFocus() },
            ),
            modifier = Modifier
                .width(inputBoxWidth)
                .heightIn(min = 48.dp)
                .semantics { contentDescription = "$accessibilityLabel 입력" }
                .testTag("${testTagPrefix}_input")
                .onFocusChanged { focusState ->
                    val wasFocused = isFocused
                    isFocused = focusState.isFocused
                    if (wasFocused && !focusState.isFocused) {
                        val settled = textValue.toIntOrNull()?.coerceIn(min, max) ?: value.coerceIn(min, max)
                        textValue = settled.toString()
                        onValueChange(settled)
                    }
                },
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier
                        .width(inputBoxWidth)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(YakColors.CardWhite)
                        .border(
                            width = if (isFocused) 1.5.dp else 1.2.dp,
                            color = if (isFocused) YakColors.SafeGreen else YakColors.SafeGreen.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    innerTextField()
                }
            },
        )

        Text(
            text = unit,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.TextSecondary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 2.dp),
        )

        StepperCircleButton(
            label = "+",
            contentDesc = "$accessibilityLabel 늘리기",
            testTag = "${testTagPrefix}_inc",
            enabled = value < max,
            onClick = {
                focusManager.clearFocus()
                val next = (value + 1).coerceIn(min, max)
                textValue = next.toString()
                onValueChange(next)
            },
        )
    }
}

@Composable
private fun StepperCircleButton(
    label: String,
    contentDesc: String,
    testTag: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = contentDesc }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (enabled) YakColors.SoftSurfaceChip else YakColors.SoftSurfaceChip.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = if (enabled) YakColors.TextPrimary else YakColors.TextMuted,
            )
        }
    }
}
