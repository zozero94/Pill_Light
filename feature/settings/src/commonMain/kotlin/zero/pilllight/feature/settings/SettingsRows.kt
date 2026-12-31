package zero.pilllight.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakChevronRightIcon
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.AppThemeMode

@Composable
internal fun SettingsCard(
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
internal fun SettingsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(YakColors.DividerSubtle),
    )
}

internal sealed interface StatusBadgeSpec {
    val label: String
    data class Safe(override val label: String) : StatusBadgeSpec
    data class Caution(override val label: String) : StatusBadgeSpec
    data class Neutral(override val label: String) : StatusBadgeSpec
}

@Composable
internal fun SettingsStatusRow(
    title: String,
    subtitle: String?,
    badge: StatusBadgeSpec,
    testTag: String,
    onClick: () -> Unit,
) {
    val badgeBg = when (badge) {
        is StatusBadgeSpec.Safe -> YakColors.SafeGreenTint
        is StatusBadgeSpec.Caution -> YakColors.WarnYellowTint
        is StatusBadgeSpec.Neutral -> YakColors.SoftSurfaceChip
    }
    val badgeTextColor = when (badge) {
        is StatusBadgeSpec.Safe -> YakColors.OnSafeGreenTint
        // Light mode: #1F2937 dark charcoal on #FEF9C3. Dark mode: #FACC15 on #332B10.
        is StatusBadgeSpec.Caution -> YakColors.OnWarnYellowTint
        is StatusBadgeSpec.Neutral -> YakColors.TextSecondary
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
                .then(
                    if (badge is StatusBadgeSpec.Neutral) {
                        Modifier.border(1.dp, YakColors.BorderSubtle, StatusBadgeShape)
                    } else {
                        Modifier
                    },
                )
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
internal fun SettingsNavigationRow(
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
internal fun ThemeModeSelector(
    selectedMode: AppThemeMode,
    onSelect: (AppThemeMode) -> Unit,
) {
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
        THEME_MODE_OPTIONS.forEach { (mode, label) ->
            val isSelected = mode == selectedMode
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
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
                    lineHeight = 1.25.em,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) Color.White else YakColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
internal fun SettingsValueRow(
    title: String,
    value: String,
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
            modifier = Modifier.weight(1f, fill = true),
        )
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.OnSafeGreenTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
            textAlign = TextAlign.End,
        )
        YakChevronRightIcon(
            tint = YakColors.TextMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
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
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = YakColors.SafeGreen,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = YakColors.TextMuted.copy(alpha = 0.35f),
            ),
        )
    }
}

@Composable
internal fun <T> SegmentedOptionSelector(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    testTagPrefix: String,
    keyOf: (T) -> String,
) {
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
        options.forEach { (item, label) ->
            val isSelected = item == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(ThemePillShape)
                    .background(if (isSelected) YakColors.SafeGreen else Color.Transparent)
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(item) },
                    )
                    .padding(horizontal = 6.dp, vertical = 8.dp)
                    .testTag("$testTagPrefix${keyOf(item)}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 13.5.sp,
                    lineHeight = 1.25.em,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) Color.White else YakColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}
