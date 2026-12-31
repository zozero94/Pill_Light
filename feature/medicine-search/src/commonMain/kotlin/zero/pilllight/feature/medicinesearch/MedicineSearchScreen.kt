package zero.pilllight.feature.medicinesearch

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakAnimatedBottomSheet
import zero.pilllight.core.designsystem.YakCloseIconButton
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakInputClearButton
import zero.pilllight.core.designsystem.YakLoadingDialog
import zero.pilllight.core.designsystem.YakSignalLoadingLottie
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.designsystem.yakBottomSystemBarInsets
import zero.pilllight.core.designsystem.yakTopSystemBarInsets

internal val NoticeCardShape = RoundedCornerShape(12.dp)
internal val ResultCardShape = RoundedCornerShape(14.dp)
internal val ResultChipShape = RoundedCornerShape(999.dp)
@Composable
fun MedicineSearchScreen(
    state: MedicineSearchUiState,
    onIntent: (MedicineSearchIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var queryFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = state.query,
                selection = TextRange(state.query.length),
            ),
        )
    }
    val currentFieldValue = if (queryFieldValue.text != state.query) {
        TextFieldValue(
            text = state.query,
            selection = TextRange(state.query.length),
            composition = null,
        )
    } else {
        queryFieldValue
    }
    SideEffect {
        if (queryFieldValue != currentFieldValue) {
            queryFieldValue = currentFieldValue
        }
    }

    LaunchedEffect(state.shouldShowLoadingDialog) {
        if (state.shouldShowLoadingDialog) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    val mainControlsEnabled = !state.isInteractionLocked && !state.isManualAddSheetOpen

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(YakColors.CardWhite)
                .windowInsetsPadding(yakTopSystemBarInsets())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, top = 20.dp)
                .then(
                    if (state.shouldShowLoadingDialog || state.isManualAddSheetOpen) {
                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    } else {
                        Modifier
                    },
                ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when (state.purpose) {
                        is SearchPurpose.ReplaceScannedDrug -> "약 이름 찾아 바꾸기"
                        is SearchPurpose.AddToBag,
                        is SearchPurpose.AddToScannedBag,
                        -> "이 약봉투에 약 추가"
                        is SearchPurpose.AddMedication -> "약·영양제 추가"
                    },
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                YakCloseIconButton(
                    onClick = { onIntent(MedicineSearchIntent.Close) },
                    enabled = mainControlsEnabled,
                    tint = YakColors.TextPrimary,
                    modifier = Modifier.testTag(YakTestTags.SEARCH_CLOSE_BTN),
                )
            }

            OutlinedTextField(
                value = currentFieldValue,
                onValueChange = { next ->
                    if (mainControlsEnabled) {
                        queryFieldValue = next
                        if (next.text != state.query) {
                            onIntent(MedicineSearchIntent.QueryChanged(next.text))
                        }
                    }
                },
                enabled = mainControlsEnabled,
                placeholder = {
                    Text(
                        text = "제품명·성분명·초성 검색 (예: 타이레놀, ㅌㅇㄹㄴ)",
                        color = YakColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingIcon = if (currentFieldValue.text.isNotEmpty()) {
                    {
                        YakInputClearButton(
                            onClick = {
                                queryFieldValue = TextFieldValue(
                                    text = "",
                                    selection = TextRange.Zero,
                                    composition = null,
                                )
                                onIntent(MedicineSearchIntent.QueryChanged(""))
                            },
                            enabled = mainControlsEnabled,
                            contentDescription = "검색어 지우기",
                            modifier = Modifier.testTag(YakTestTags.SEARCH_CLEAR_BTN),
                        )
                    }
                } else {
                    null
                },
                singleLine = true,
                colors = TextFieldDefaults.outlinedTextFieldColors(
                    textColor = YakColors.TextPrimary,
                    cursorColor = YakColors.SafeGreen,
                    focusedBorderColor = YakColors.SafeGreen,
                    unfocusedBorderColor = YakColors.BorderSubtle,
                    placeholderColor = YakColors.TextMuted,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(YakTestTags.SEARCH_INPUT),
            )

            if (!state.isManualAddSheetOpen) {
                SearchNoticeBanner(notice = state.notice)
            }

            val isSearching = state.contentState is MedicineSearchContentState.Searching
            val displayResults = state.contentState.currentItems
            val emptyMessage: Pair<String, String>? = when (state.contentState) {
                MedicineSearchContentState.EmptyQuery -> when (state.purpose) {
                    is SearchPurpose.ReplaceScannedDrug ->
                        "바꿀 약 이름을 입력해 보세요" to "약봉투에 적힌 제품명 2글자 이상을 입력해 주세요"
                    is SearchPurpose.AddToBag,
                    is SearchPurpose.AddToScannedBag,
                    is SearchPurpose.AddMedication,
                    -> "약 이름이나 성분을 입력해 보세요" to "식약처 의약품·영양제를 2글자 이상으로 찾을 수 있어요"
                }
                MedicineSearchContentState.QueryTooShort ->
                    "한 글자만 더 입력해 주세요" to "2글자 이상 입력하면 식약처 사전에서 바로 찾아요"
                MedicineSearchContentState.NoResults ->
                    "일치하는 의약품·영양제를 찾지 못했어요" to if (state.canManualAdd) {
                        if (state.isReplaceMode) {
                            "아래 버튼으로 입력한 이름으로 바로 바꿀 수 있어요"
                        } else {
                            "아래 버튼으로 입력한 이름으로 바로 추가할 수 있어요"
                        }
                    } else {
                        "제품명 2글자 이상으로 다시 검색해 보세요"
                    }
                is MedicineSearchContentState.Searching,
                is MedicineSearchContentState.Results,
                -> null
            }

            if (emptyMessage != null) {
                val isNoResults = state.contentState is MedicineSearchContentState.NoResults
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(
                            modifier = if (isNoResults) {
                                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                            } else {
                                Modifier
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = emptyMessage.first,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextPrimary,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = emptyMessage.second,
                                fontSize = 13.sp,
                                color = YakColors.TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                        if (state.contentState is MedicineSearchContentState.EmptyQuery) {
                            EmptyManualAddEntryButton(
                                isReplaceMode = state.isReplaceMode,
                                enabled = mainControlsEnabled,
                                onClick = { onIntent(MedicineSearchIntent.OpenManualAddSheet) },
                            )
                        } else if (isNoResults && state.canManualAdd) {
                            ManualAddDrugCard(
                                drugName = state.manualAddName,
                                isReplaceMode = state.isReplaceMode,
                                enabled = mainControlsEnabled,
                                onActionClick = { onIntent(MedicineSearchIntent.AddCustomNamedDrug) },
                            )
                        }
                    }
                    BottomSafeInsetSpacer()
                }
            } else if (isSearching && displayResults.isEmpty()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                        .testTag(YakTestTags.SEARCH_LOADING_INDICATOR),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    YakSignalLoadingLottie(
                        modifier = Modifier.size(width = 104.dp, height = 48.dp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "식약처 의약품·영양제 검색 중...",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YakColors.TextSecondary,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = if (isSearching) 0.5f else 1f },
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(
                            items = displayResults,
                            key = { it.itemSeq.value },
                        ) { drug ->
                            MedicineSearchResultRow(
                                drug = drug,
                                isReplaceMode = state.isReplaceMode,
                                enabled = mainControlsEnabled,
                                onActionClick = { onIntent(MedicineSearchIntent.AddDrug(drug)) },
                            )
                        }
                        if (state.contentState is MedicineSearchContentState.Results && state.canManualAdd) {
                            item(key = "manual_add_footer") {
                                ManualAddDrugCard(
                                    drugName = state.manualAddName,
                                    isReplaceMode = state.isReplaceMode,
                                    enabled = mainControlsEnabled,
                                    onActionClick = { onIntent(MedicineSearchIntent.AddCustomNamedDrug) },
                                )
                            }
                        }
                        item(key = "bottom_inset_spacer") {
                            BottomSafeInsetSpacer(extraBottomPaddingDp = 10)
                        }
                    }
                    if (isSearching) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .shadow(elevation = 6.dp, shape = RoundedCornerShape(16.dp))
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (YakColors.IsDark) YakColors.CardInnerRowBg else YakColors.CardWhite)
                                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(16.dp))
                                .pointerInput(Unit) { detectTapGestures {} }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                                .testTag(YakTestTags.SEARCH_LOADING_INDICATOR),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            YakSignalLoadingLottie(
                                modifier = Modifier.size(width = 80.dp, height = 37.dp),
                            )
                            Text(
                                text = "검색 중...",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = YakColors.TextSecondary,
                            )
                        }
                    }
                }
            }
        }

        val activeManualSheet = state.manualAddSheet as? ManualAddSheetState.Visible
        YakAnimatedBottomSheet(
            sheetData = activeManualSheet,
            onDismiss = {
                if (!state.isInteractionLocked) {
                    onIntent(MedicineSearchIntent.DismissManualAddSheet)
                }
            },
            dragToDismissEnabled = !state.isInteractionLocked,
        ) { sheet ->
            ManualAddBottomSheetContent(
                sheet = sheet,
                isReplaceMode = state.isReplaceMode,
                enabled = !state.isInteractionLocked,
                onInputChange = { onIntent(MedicineSearchIntent.UpdateManualAddInput(it)) },
                onClear = { onIntent(MedicineSearchIntent.ClearManualAddInput) },
                onSubmit = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    onIntent(MedicineSearchIntent.SubmitManualAddSheet)
                },
                onDismiss = { onIntent(MedicineSearchIntent.DismissManualAddSheet) },
            )
        }

        YakLoadingDialog(
            state = state.toLoadingDialogState(),
            testTag = YakTestTags.SEARCH_LOADING_DIALOG,
        )
    }
}

@Composable
internal fun SearchNoticeBanner(notice: MedicineSearchNotice) {
    val noticeSpec = when (notice) {
        MedicineSearchNotice.None -> null
        is MedicineSearchNotice.AlreadyInBag -> Triple(
            "'${notice.drugName}'은(는) 이미 이 약봉투에 들어 있어요",
            YakColors.WarnYellowTint,
            YakColors.OnWarnYellowTint,
        )
        MedicineSearchNotice.BagNotFound -> Triple(
            "약봉투를 찾을 수 없어요",
            YakColors.DangerRedTint,
            YakColors.OnDangerRedTint,
        )
        MedicineSearchNotice.SaveFailed -> Triple(
            "저장 중 문제가 생겼어요. 잠시 후 다시 시도해 주세요",
            YakColors.DangerRedTint,
            YakColors.OnDangerRedTint,
        )
    }
    noticeSpec?.let { (message, bgColor, textColor) ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(NoticeCardShape)
                .background(bgColor)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                .testTag(YakTestTags.SEARCH_DUPLICATE_NOTICE)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                text = message,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = textColor,
            )
        }
    }
}

@Composable
private fun EmptyManualAddEntryButton(
    isReplaceMode: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val label = if (isReplaceMode) {
        "찾는 약이 없나요? 이름으로 바로 바꾸기 ›"
    } else {
        "+ 찾는 약이 없나요? 이름으로 바로 추가 ›"
    }
    val shape = RoundedCornerShape(12.dp)

    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .testTag(YakTestTags.SEARCH_EMPTY_MANUAL_ADD_BTN)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = "직접 입력 열기",
                onClick = onClick,
            )
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(shape)
                .background(YakColors.SafeGreenTint)
                .border(1.dp, YakColors.SafeGreen.copy(alpha = 0.4f), shape)
                .indication(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.OnSafeGreenTint,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BottomSafeInsetSpacer(extraBottomPaddingDp: Int = 20) {
    Spacer(
        modifier = Modifier
            .windowInsetsPadding(yakBottomSystemBarInsets(excludeIme = true))
            .height(extraBottomPaddingDp.dp),
    )
}

@Composable
internal fun SearchActionPillButton(
    label: String,
    onClickLabel: String,
    enabled: Boolean,
    isPrimaryEmphasis: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val bgColor = if (isPrimaryEmphasis) YakColors.SafeGreen else YakColors.SafeGreenTint
    val textColor = if (isPrimaryEmphasis) Color.White else YakColors.OnSafeGreenTint

    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .testTag(testTag)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = onClickLabel,
                onClick = onClick,
            )
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(ResultChipShape)
                .background(bgColor)
                .indication(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = textColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
