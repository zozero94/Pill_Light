package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SingleLineInputShape = RoundedCornerShape(14.dp)

@Composable
fun YakSingleLineInputRow(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    inputTestTag: String,
    clearTestTag: String,
    clearContentDescription: String,
    modifier: Modifier = Modifier,
    onClear: () -> Unit = { onValueChange("") },
    enabled: Boolean = true,
    borderHighlighted: Boolean = value.isNotEmpty(),
    textStyle: TextStyle = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        color = YakColors.TextPrimary,
    ),
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    val currentFieldValue = if (fieldValue.text != value) {
        TextFieldValue(
            text = value,
            selection = TextRange(value.length),
            composition = null,
        )
    } else {
        fieldValue
    }
    SideEffect {
        if (fieldValue != currentFieldValue) {
            fieldValue = currentFieldValue
        }
    }

    val endPadding = when {
        trailingContent != null -> 6.dp
        currentFieldValue.text.isNotEmpty() -> 4.dp
        else -> 14.dp
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(SingleLineInputShape)
            .background(YakColors.CardInnerRowBg)
            .border(
                width = 1.5.dp,
                color = if (borderHighlighted) YakColors.SafeGreen else YakColors.BorderSubtle,
                shape = SingleLineInputShape,
            )
            .padding(start = 14.dp, end = endPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicTextField(
            value = currentFieldValue,
            onValueChange = { next ->
                fieldValue = next
                if (next.text != value) {
                    onValueChange(next.text)
                }
            },
            enabled = enabled,
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(YakColors.SafeGreen),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag(inputTestTag),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (currentFieldValue.text.isEmpty()) {
                        Text(
                            text = placeholder,
                            fontSize = textStyle.fontSize,
                            color = YakColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
        if (currentFieldValue.text.isNotEmpty()) {
            YakInputClearButton(
                onClick = {
                    fieldValue = TextFieldValue(
                        text = "",
                        selection = TextRange.Zero,
                        composition = null,
                    )
                    onClear()
                },
                enabled = enabled,
                contentDescription = clearContentDescription,
                modifier = Modifier.testTag(clearTestTag),
            )
        }
        trailingContent?.invoke(this)
    }
}
