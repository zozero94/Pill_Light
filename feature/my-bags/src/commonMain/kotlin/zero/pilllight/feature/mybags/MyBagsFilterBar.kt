package zero.pilllight.feature.mybags

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakPlusIcon
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.BagFolder

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FilterChipsRow(
    selectedFilter: BagFilterTab,
    folders: List<BagFolder>,
    onClickAddFolder: () -> Unit,
    onSelectFilter: (BagFilterTab) -> Unit,
    onLongPressFolder: (BagFolder) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Dashed green [+] button with >= 48dp touch target
        val addFolderBorderColor = YakColors.OnSafeGreenTint
        val addFolderInteractionSource = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .clickable(
                    interactionSource = addFolderInteractionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onClickAddFolder,
                )
                .padding(vertical = 6.dp)
                .semantics { contentDescription = "새 폴더 추가" }
                .testTag(YakTestTags.MY_BAGS_ADD_FOLDER_BTN),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(YakColors.CardWhite)
                    .indication(
                        interactionSource = addFolderInteractionSource,
                        indication = LocalIndication.current,
                    )
                    .drawWithCache {
                        val strokePx = 1.5.dp.toPx()
                        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f)
                        val borderStroke = Stroke(width = strokePx, pathEffect = dash)
                        val topLeft = Offset(strokePx / 2f, strokePx / 2f)
                        val rectSize = Size(size.width - strokePx, size.height - strokePx)
                        val corner = CornerRadius(size.height / 2f, size.height / 2f)
                        onDrawBehind {
                            drawRoundRect(
                                color = addFolderBorderColor,
                                topLeft = topLeft,
                                size = rectSize,
                                cornerRadius = corner,
                                style = borderStroke,
                            )
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                YakPlusIcon(tint = YakColors.OnSafeGreenTint, modifier = Modifier.size(16.dp))
            }
        }

        // Fixed "전체" chip
        FilterPillChip(
            label = "전체",
            selected = selectedFilter is BagFilterTab.AllActive,
            onClick = { onSelectFilter(BagFilterTab.AllActive) },
            modifier = Modifier.testTag(YakTestTags.MY_BAGS_FILTER_ALL),
        )

        // User-created folders between "전체" and "복용 완료"
        folders.forEach { folder ->
            val isSelected = selectedFilter is BagFilterTab.Folder && selectedFilter.folderId == folder.id
            val folderInteractionSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .combinedClickable(
                        interactionSource = folderInteractionSource,
                        indication = null,
                        role = Role.Tab,
                        onLongClickLabel = "폴더 관리 열기",
                        onClick = { onSelectFilter(BagFilterTab.Folder(folder.id, folder.name)) },
                        onLongClick = { onLongPressFolder(folder) },
                    )
                    .semantics { selected = isSelected }
                    .padding(vertical = 6.dp)
                    .testTag("${YakTestTags.MY_BAGS_FILTER_FOLDER_PREFIX}${folder.id}"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isSelected) YakColors.SafeGreen else YakColors.CardWhite)
                        .then(
                            if (isSelected) {
                                Modifier
                            } else {
                                Modifier.border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(999.dp))
                            },
                        )
                        .indication(
                            interactionSource = folderInteractionSource,
                            indication = LocalIndication.current,
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = folder.name,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isSelected) Color.White else YakColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }

        // Fixed "복용 완료" chip at rightmost
        FilterPillChip(
            label = "복용 완료",
            selected = selectedFilter is BagFilterTab.Completed,
            onClick = { onSelectFilter(BagFilterTab.Completed) },
            modifier = Modifier.testTag(YakTestTags.MY_BAGS_FILTER_COMPLETED),
        )
    }
}

@Composable
private fun FilterPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 36.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (selected) YakColors.SafeGreen else YakColors.CardWhite)
                .then(
                    if (selected) {
                        Modifier
                    } else {
                        Modifier.border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(999.dp))
                    },
                )
                .indication(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                )
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) Color.White else YakColors.TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun ReorderInsertionDivider() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(20f)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(YakColors.SafeGreenBright, CircleShape),
        )
        Box(
            Modifier
                .weight(1f)
                .height(3.dp)
                .background(YakColors.SafeGreenBright),
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(YakColors.SafeGreen)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Text(
                text = "여기에 놓기",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
        Box(
            Modifier
                .weight(1f)
                .height(3.dp)
                .background(YakColors.SafeGreenBright),
        )
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(YakColors.SafeGreenBright, CircleShape),
        )
    }
}
