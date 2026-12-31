package zero.pilllight.feature.mybags

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.ScheduleDuration
import zero.pilllight.core.testing.FakeAlarmScheduler
import zero.pilllight.core.testing.FakeClockProvider
import zero.pilllight.core.testing.FakeDrugCatalogRepository
import zero.pilllight.core.testing.FakeMedicationRepository
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MyBagsViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun emptyStateSummaryAndCompletedFilteringExcludeFinishedBagsFromAllTab() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val durUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository())
        val vm = MyBagsViewModel(medRepo, durUseCase, FakeClockProvider(), durDispatcher = dispatcher)
        advanceUntilIdle()

        assertTrue(vm.state.value.showEmptyState)
        assertEquals("복용 중인 약 0개 · 알람 켜짐 0개", vm.state.value.summaryText)

        medRepo.addMedications(
            listOf(
                ActiveMedication(
                    id = MedicationId("rx-active"),
                    prescriptionId = PrescriptionId("rx-active"),
                    drug = DrugSummary(ItemSeq("1"), "코대원정", IngredientCode("C1"), "아세트아미노펜", "감기", "완화"),
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 5, totalDoses = 9, nextAlarmAt = EpochMinute(8 * 60L)),
                ),
                ActiveMedication(
                    id = MedicationId("rx-done"),
                    prescriptionId = PrescriptionId("rx-done"),
                    drug = DrugSummary(ItemSeq("2"), "완료약", IngredientCode("C2"), "성분2", "위장", "보호"),
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 0, totalDoses = 9, nextAlarmAt = EpochMinute(8 * 60L)),
                    completedAt = EpochMinute(100L),
                ),
            ),
        )
        advanceUntilIdle()

        assertEquals(1, vm.state.value.activeCardCount)
        assertEquals(1, vm.state.value.completedCards.size)
        assertEquals(listOf(CardGroupId("rx-active")), vm.state.value.visibleCards.map { it.cardGroupId })

        vm.onIntent(MyBagsIntent.SelectFilter(BagFilterTab.Completed))
        assertEquals(listOf(CardGroupId("rx-done")), vm.state.value.visibleCards.map { it.cardGroupId })
    }

    @Test
    fun createFolderMovesCardsWithSingleFolderRuleAndDeletePreservesCardsInAll() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("rx-1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    drug = DrugSummary(ItemSeq("1"), "오메가3", IngredientCode("C1"), "오메가3", "영양제", "혈행"),
                    schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 24, totalDoses = 30, nextAlarmAt = EpochMinute(8 * 60L)),
                    bagTitle = "매일 아침 영양제",
                ),
                ActiveMedication(
                    id = MedicationId("rx-2"),
                    prescriptionId = PrescriptionId("rx-2"),
                    drug = DrugSummary(ItemSeq("2"), "타이레놀정 500mg", IngredientCode("C2"), "아세트아미노펜", "해열진통", "완화"),
                    schedule = DosageSchedule.AsNeeded,
                    bagTitle = "두통·해열 상비약",
                ),
            ),
        )
        val vm = MyBagsViewModel(medRepo, EvaluateDurSignalUseCase(FakeDrugCatalogRepository()), FakeClockProvider(), durDispatcher = dispatcher)
        advanceUntilIdle()

        assertEquals("복용 중인 약 2개 · 알람 켜짐 1개", vm.state.value.summaryText)

        vm.onIntent(MyBagsIntent.OpenCreateFolderSheet)
        // Tapping a card now navigates to the independent Bag Detail screen
        vm.onIntent(MyBagsIntent.OpenBagDetail(CardGroupId("rx-1")))
        assertEquals(MyBagsEffect.OpenBagDetail(CardGroupId("rx-1")), vm.effect.first())

        // Completed tab card emits CompletedBag target
        val completedRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("done-1"),
                    prescriptionId = PrescriptionId("rx-done"),
                    drug = DrugSummary(ItemSeq("9"), "완료약"),
                    schedule = DosageSchedule.AsNeeded,
                    completedAt = EpochMinute(500L),
                ),
            ),
        )
        val completedVm = MyBagsViewModel(
            completedRepo,
            EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        completedVm.onIntent(MyBagsIntent.SelectFilter(BagFilterTab.Completed))
        completedVm.onIntent(MyBagsIntent.OpenBagDetail(CardGroupId("rx-done")))
        assertEquals(
            MyBagsEffect.OpenBagDetail(BagDetailTarget.CompletedBag(PrescriptionId("rx-done"))),
            completedVm.effect.first(),
        )

        vm.onIntent(MyBagsIntent.OpenCreateFolderSheet)
        vm.onIntent(MyBagsIntent.SelectRecommendedFolderName("영양제"))
        vm.onIntent(MyBagsIntent.ToggleFolderCardSelection(CardGroupId("rx-1")))
        val createSheet = vm.state.value.sheetState as MyBagsSheetState.CreateFolder
        assertEquals("1개 담고 폴더 만들기", createSheet.submitButtonLabel)

        vm.onIntent(MyBagsIntent.SubmitCreateFolder)
        advanceUntilIdle()

        val createdFolder = vm.state.value.folders.single()
        assertEquals("영양제", createdFolder.name)
        assertEquals(BagFilterTab.Folder(createdFolder.id, "영양제"), vm.state.value.selectedFilter)
        assertEquals(listOf(CardGroupId("rx-1")), vm.state.value.visibleCards.map { it.cardGroupId })

        // Deleting folder resets filter to 전체 and keeps rx-1 intact
        vm.onIntent(MyBagsIntent.DeleteFolder(createdFolder.id))
        advanceUntilIdle()
        assertEquals(BagFilterTab.AllActive, vm.state.value.selectedFilter)
        assertEquals(2, vm.state.value.visibleCards.size)
        assertEquals(null, vm.state.value.activeCards.first { it.cardGroupId == CardGroupId("rx-1") }.folderId)
    }

    @Test
    fun dragGeometryResolvesOneThirdOverlapMergeAndGapReorderCleanly() {
        val bounds = listOf(
            CardVerticalBounds(CardGroupId("c0"), topPx = 0f, bottomPx = 150f),
            CardVerticalBounds(CardGroupId("c1"), topPx = 166f, bottomPx = 316f),
            CardVerticalBounds(CardGroupId("c2"), topPx = 332f, bottomPx = 482f),
        )

        // Dragging c2 onto c0 covering > 1/3 with center inside c0 inner band -> Merge(c0)
        val mergeTarget = resolveMyBagDragTarget(
            draggedCardGroupId = CardGroupId("c2"),
            dragTopPx = 10f,
            dragBottomPx = 160f,
            orderedBounds = bounds,
        )
        assertTrue(mergeTarget is DragDropTarget.Merge && mergeTarget.targetCardGroupId == CardGroupId("c0"))

        // Dragging c2 into the gap between c0 and c1 (center at 158) -> Reorder(index = 1)
        val reorderTarget = resolveMyBagDragTarget(
            draggedCardGroupId = CardGroupId("c2"),
            dragTopPx = 83f,
            dragBottomPx = 233f,
            orderedBounds = bounds,
        )
        assertEquals(DragDropTarget.Reorder(targetIndex = 1), reorderTarget)
    }

    @Test
    fun dragMergeBlocksContraindicatedPairAndAllowsSafePairWithUnmergeRestore() = runTest(dispatcher) {
        val ibu = DrugSummary(ItemSeq("1"), "이부프로펜정 400mg", IngredientCode("INGR_IBUP"), "이부프로펜", "소염진통", "완화")
        val asp = DrugSummary(ItemSeq("2"), "아스피린프로텍트정 100mg", IngredientCode("INGR_ASPI"), "아스피린", "항혈전", "예방")
        val omega = DrugSummary(ItemSeq("3"), "오메가3", IngredientCode("INGR_OMEGA3"), "오메가3", "영양제", "혈행")

        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(MedicationId("rx-ibu"), ibu, DosageSchedule.Scheduled(3, 6, 9, EpochMinute(8 * 60L)), prescriptionId = PrescriptionId("rx-ibu"), bagTitle = "진통제"),
                ActiveMedication(MedicationId("rx-asp"), asp, DosageSchedule.Scheduled(1, 18, 30, EpochMinute(8 * 60L)), prescriptionId = PrescriptionId("rx-asp"), bagTitle = "순환기 처방약"),
                ActiveMedication(MedicationId("rx-omega"), omega, DosageSchedule.Scheduled(1, 24, 30, EpochMinute(8 * 60L)), prescriptionId = PrescriptionId("rx-omega"), bagTitle = "아침 영양제"),
            ),
        )
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val vm = MyBagsViewModel(medRepo, EvaluateDurSignalUseCase(catalog), FakeClockProvider(), durDispatcher = dispatcher)
        advanceUntilIdle()

        // Hover rx-ibu over rx-asp -> blocked by DUR!
        vm.onIntent(MyBagsIntent.StartDrag(CardGroupId("rx-ibu")))
        vm.onIntent(MyBagsIntent.UpdateDragTarget(DragDropTarget.Merge(CardGroupId("rx-asp"), 0.6f)))
        val blockedHover = (vm.state.value.dragState as CardDragState.Dragging).hover as DragHoverState.MergeTarget
        assertTrue(blockedHover.isBlocked)
        assertEquals(MergeBlockReason.CONTRAINDICATED, blockedHover.blockReason)
        vm.onIntent(MyBagsIntent.EndDragAndCommit)
        advanceUntilIdle()
        assertEquals(3, vm.state.value.activeCardCount)
        assertTrue(vm.effect.first() is MyBagsEffect.ShowToast)

        // Hover rx-omega over rx-ibu -> safe merge!
        vm.onIntent(MyBagsIntent.StartDrag(CardGroupId("rx-omega")))
        vm.onIntent(MyBagsIntent.UpdateDragTarget(DragDropTarget.Merge(CardGroupId("rx-ibu"), 0.6f)))
        val safeHover = (vm.state.value.dragState as CardDragState.Dragging).hover as DragHoverState.MergeTarget
        assertFalse(safeHover.isBlocked)
        vm.onIntent(MyBagsIntent.EndDragAndCommit)
        advanceUntilIdle()

        assertEquals(2, vm.state.value.activeCardCount)
        val bundled = vm.state.value.activeCards.first { it.cardGroupId == CardGroupId("grp-rx-ibu") }
        assertTrue(bundled.isMerged)
        assertEquals(2, bundled.mergedBagCount)
        assertTrue(vm.state.value.dragHintDismissed)

        // Unmerge via repository restores 3 individual cards
        medRepo.unmergeCardGroup(CardGroupId("grp-rx-ibu"))
        advanceUntilIdle()
        assertEquals(3, vm.state.value.activeCardCount)
    }

    @Test
    fun alarmOffCardStaysActiveAndShowsZeroAlarmCount() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("prn-tylenol"),
                prescriptionId = PrescriptionId("prn-tylenol"),
                drug = DrugSummary(ItemSeq("1"), "타이레놀정 500mg", IngredientCode("C1"), "아세트아미노펜", "해열진통", "완화"),
                schedule = DosageSchedule.AsNeeded,
                bagTitle = "두통·해열 상비약",
            ),
        )
        val clock = FakeClockProvider(epochMinutes = EpochMinute(14 * 60L + 10L), hour = 14, minute = 10)
        val vm = MyBagsViewModel(medRepo, EvaluateDurSignalUseCase(FakeDrugCatalogRepository()), clock, durDispatcher = dispatcher)
        advanceUntilIdle()

        assertEquals("복용 중인 약 1개 · 알람 켜짐 0개", vm.state.value.summaryText)
        assertEquals(1, vm.state.value.activeCardCount)
        assertFalse(vm.state.value.activeCards.single().alarmEnabled)
        assertTrue(vm.state.value.completedCards.isEmpty())
    }

    @Test
    fun mixedAlarmMergeIsBlockedWithFeedbackBanner() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    drug = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화"),
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 3, totalDoses = 3, nextAlarmAt = EpochMinute(10_000L)),
                ),
            ),
            alarmEpochMinutes = listOf(EpochMinute(10_000L), EpochMinute(10_360L), EpochMinute(10_720L)),
        )
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("prn-1"),
                prescriptionId = PrescriptionId("prn-1"),
                drug = DrugSummary(ItemSeq("2"), "타이레놀", IngredientCode("C2"), "아세트아미노펜", "해열진통", "완화"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )

        val vm = MyBagsViewModel(
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(9_500L)),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        vm.onIntent(MyBagsIntent.StartDrag(CardGroupId("prn-1")))
        vm.onIntent(MyBagsIntent.UpdateDragTarget(DragDropTarget.Merge(CardGroupId("rx-1"), overlapRatio = 0.5f)))
        val hover = (vm.state.value.dragState as CardDragState.Dragging).hover as DragHoverState.MergeTarget
        assertTrue(hover.isBlocked)
        assertEquals(MergeBlockReason.MIXED_ALARM, hover.blockReason)
        vm.onIntent(MyBagsIntent.EndDragAndCommit)
        advanceUntilIdle()

        assertEquals(2, vm.state.value.activeCardCount)
        assertTrue(vm.state.value.feedbackBanner?.contains("합칠 수 없어요") == true)
    }

    @Test
    fun openQuickAddPassesSelectedFolderIdAndNullOnAllTab() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val folder = medRepo.createFolder(name = "영양제", assignCardGroupIds = emptyList(), now = EpochMinute(100L))
        val vm = MyBagsViewModel(
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        vm.onIntent(MyBagsIntent.OpenQuickAdd)
        assertEquals(MyBagsEffect.NavigateToQuickAdd(targetFolderId = null), vm.effect.first())

        vm.onIntent(MyBagsIntent.SelectFilter(BagFilterTab.Folder(folder.id, folder.name)))
        vm.onIntent(MyBagsIntent.OpenQuickAdd)
        assertEquals(MyBagsEffect.NavigateToQuickAdd(targetFolderId = folder.id), vm.effect.first())
    }

    @Test
    fun computeDragAutoScrollDeltaHandlesEdgesCenterAndBoundaries() {
        // Middle of viewport -> no auto scroll
        assertEquals(
            0f,
            computeDragAutoScrollDeltaPx(
                cardTopInViewportPx = 200f,
                cardBottomInViewportPx = 400f,
                viewportHeightPx = 800f,
                edgeZonePx = 80f,
                maxStepPx = 12f,
                canScrollBackward = true,
                canScrollForward = true,
            ),
        )

        // Bottom edge -> positive downward scroll delta
        val downDelta = computeDragAutoScrollDeltaPx(
            cardTopInViewportPx = 650f,
            cardBottomInViewportPx = 780f,
            viewportHeightPx = 800f,
            edgeZonePx = 80f,
            maxStepPx = 12f,
            canScrollBackward = true,
            canScrollForward = true,
        )
        assertTrue(downDelta > 0f && downDelta <= 12f)

        // Top edge -> negative upward scroll delta
        val upDelta = computeDragAutoScrollDeltaPx(
            cardTopInViewportPx = 20f,
            cardBottomInViewportPx = 180f,
            viewportHeightPx = 800f,
            edgeZonePx = 80f,
            maxStepPx = 12f,
            canScrollBackward = true,
            canScrollForward = true,
        )
        assertTrue(upDelta < 0f && upDelta >= -12f)

        // At scroll end -> returns 0f
        assertEquals(
            0f,
            computeDragAutoScrollDeltaPx(
                cardTopInViewportPx = 650f,
                cardBottomInViewportPx = 820f,
                viewportHeightPx = 800f,
                edgeZonePx = 80f,
                maxStepPx = 12f,
                canScrollBackward = true,
                canScrollForward = false,
            ),
        )

        // With topInsetPx (e.g. Dynamic Island / status bar), top auto-scroll triggers below inset + edgeZone
        val insetUpDelta = computeDragAutoScrollDeltaPx(
            cardTopInViewportPx = 190f,
            cardBottomInViewportPx = 350f,
            viewportHeightPx = 800f,
            edgeZonePx = 80f,
            maxStepPx = 12f,
            canScrollBackward = true,
            canScrollForward = true,
            topInsetPx = 150f,
        )
        assertTrue(insetUpDelta < 0f && insetUpDelta >= -12f)

        assertEquals(
            0f,
            computeDragAutoScrollDeltaPx(
                cardTopInViewportPx = 240f,
                cardBottomInViewportPx = 400f,
                viewportHeightPx = 800f,
                edgeZonePx = 80f,
                maxStepPx = 12f,
                canScrollBackward = true,
                canScrollForward = true,
                topInsetPx = 150f,
            ),
        )

        // Tall card entering both zones simultaneously -> returns 0f to prevent ping-pong oscillation
        assertEquals(
            0f,
            computeDragAutoScrollDeltaPx(
                cardTopInViewportPx = 180f,
                cardBottomInViewportPx = 760f,
                viewportHeightPx = 800f,
                edgeZonePx = 80f,
                maxStepPx = 12f,
                canScrollBackward = true,
                canScrollForward = true,
                topInsetPx = 150f,
            ),
        )

        // Non-finite inputs return 0f safely
        assertEquals(0f, computeDragAutoScrollDeltaPx(Float.NaN, 300f, 800f, 80f, 12f, true, true))
        assertEquals(0f, computeDragAutoScrollDeltaPx(200f, 300f, 800f, 80f, 12f, true, true, Float.POSITIVE_INFINITY))
        assertEquals(0f, computeDragAutoScrollDeltaPx(200f, 300f, 800f, Float.POSITIVE_INFINITY, 12f, true, true))
    }

    @Test
    fun folderManageSheetRenamesWithMaxLengthAndAsNeededSortsAfterScheduledOnTie() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("prn-tie"),
                    prescriptionId = PrescriptionId("prn-tie"),
                    drug = DrugSummary(ItemSeq("1"), "상비약", IngredientCode("C1"), "성분1", "해열", "완화"),
                    schedule = DosageSchedule.AsNeeded,
                    sortOrder = 0,
                ),
                ActiveMedication(
                    id = MedicationId("rx-late"),
                    prescriptionId = PrescriptionId("rx-late"),
                    drug = DrugSummary(ItemSeq("2"), "저녁약", IngredientCode("C2"), "성분2", "위장", "보호"),
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(18 * 60L)),
                    sortOrder = 0,
                ),
                ActiveMedication(
                    id = MedicationId("rx-early"),
                    prescriptionId = PrescriptionId("rx-early"),
                    drug = DrugSummary(ItemSeq("3"), "아침약", IngredientCode("C3"), "성분3", "혈압", "관리"),
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(8 * 60L)),
                    sortOrder = 0,
                ),
            ),
        )
        val folder = medRepo.createFolder("기존폴더", emptyList(), EpochMinute(10L))
        val vm = MyBagsViewModel(medRepo, EvaluateDurSignalUseCase(FakeDrugCatalogRepository()), FakeClockProvider(), durDispatcher = dispatcher)
        advanceUntilIdle()

        assertEquals(
            listOf(CardGroupId("rx-early"), CardGroupId("rx-late"), CardGroupId("prn-tie")),
            vm.state.value.activeCards.map { it.cardGroupId },
        )

        vm.onIntent(MyBagsIntent.SelectFilter(BagFilterTab.Folder(folder.id, folder.name)))
        vm.onIntent(MyBagsIntent.OpenFolderManageSheet(folder))
        assertTrue(vm.state.value.sheetState is MyBagsSheetState.FolderManage)
        vm.onIntent(MyBagsIntent.UpdateManageFolderRename("아주긴폴더이름테스트123"))
        val clipped = (vm.state.value.sheetState as MyBagsSheetState.FolderManage).renameInput
        assertEquals(MyBagsSheetState.CreateFolder.MAX_NAME_LENGTH, clipped.length)

        vm.onIntent(MyBagsIntent.UpdateManageFolderRename("폴더\n이름\r"))
        assertEquals(
            "폴더 이름 ",
            (vm.state.value.sheetState as MyBagsSheetState.FolderManage).renameInput,
        )
        vm.onIntent(MyBagsIntent.UpdateManageFolderRename(""))
        vm.onIntent(MyBagsIntent.SubmitRenameFolder)
        advanceUntilIdle()
        assertTrue(vm.state.value.sheetState is MyBagsSheetState.FolderManage)
        assertEquals("기존폴더", vm.state.value.folders.single().name)

        vm.onIntent(MyBagsIntent.UpdateManageFolderRename("영양제"))
        vm.onIntent(MyBagsIntent.SubmitRenameFolder)
        advanceUntilIdle()

        assertEquals(MyBagsSheetState.Hidden, vm.state.value.sheetState)
        assertEquals(BagFilterTab.Folder(folder.id, "영양제"), vm.state.value.selectedFilter)
        assertEquals("영양제", vm.state.value.folders.single().name)
    }

    @Test
    fun visibleItemsForMyBagCardCapsAtThreeUntilExpandedAndFormatsDoseProgress() = runTest(dispatcher) {
        assertEquals(0, hiddenItemCountForMyBagCard(0))
        assertEquals(emptyList<String>(), visibleItemsForMyBagCard(emptyList<String>(), expanded = false))

        val threeItems = listOf("약1", "약2", "약3")
        assertEquals(0, hiddenItemCountForMyBagCard(threeItems.size))
        assertEquals(threeItems, visibleItemsForMyBagCard(threeItems, expanded = false))

        val fourItems = listOf("약1", "약2", "약3", "약4")
        assertEquals(1, hiddenItemCountForMyBagCard(fourItems.size))
        assertEquals(threeItems, visibleItemsForMyBagCard(fourItems, expanded = false))
        assertEquals(fourItems, visibleItemsForMyBagCard(fourItems, expanded = true))

        val fiveItems = listOf("약1", "약2", "약3", "약4", "약5")
        assertEquals(2, hiddenItemCountForMyBagCard(fiveItems.size))
        assertEquals(threeItems, visibleItemsForMyBagCard(fiveItems, expanded = false))
        assertEquals(fiveItems, visibleItemsForMyBagCard(fiveItems, expanded = true))

        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m-act"),
                    prescriptionId = PrescriptionId("rx-act"),
                    drug = DrugSummary(ItemSeq("1"), "감기약"),
                    schedule = DosageSchedule.Scheduled(3, 6, 9, EpochMinute(8 * 60L)),
                ),
                ActiveMedication(
                    id = MedicationId("m-done"),
                    prescriptionId = PrescriptionId("rx-done"),
                    drug = DrugSummary(ItemSeq("2"), "완료약"),
                    schedule = DosageSchedule.Scheduled(3, 0, 9, EpochMinute(8 * 60L)),
                    completedAt = EpochMinute(100L),
                ),
                ActiveMedication(
                    id = MedicationId("m-prn"),
                    prescriptionId = PrescriptionId("rx-prn"),
                    drug = DrugSummary(ItemSeq("3"), "상비약"),
                    schedule = DosageSchedule.AsNeeded,
                ),
            ),
        )
        val vm = MyBagsViewModel(medRepo, EvaluateDurSignalUseCase(FakeDrugCatalogRepository()), FakeClockProvider(), durDispatcher = dispatcher)
        advanceUntilIdle()

        assertEquals("6/9회 남음", vm.state.value.activeCards.first { it.cardGroupId == CardGroupId("rx-act") }.doseProgressText)
        assertEquals(null, vm.state.value.activeCards.first { it.cardGroupId == CardGroupId("rx-prn") }.doseProgressText)
        assertEquals("총 9회 복용 완료", vm.state.value.completedCards.single().doseProgressText)
    }

    @Test
    fun intraBagDurAlertsAppearAsCardCautionBadgesAndSupplementUsesDoseCountUnit() = runTest(dispatcher) {
        val ibuprofen = DrugSummary(ItemSeq("1"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜", "소염진통", "진통")
        val aspirin = DrugSummary(ItemSeq("2"), "아스피린정", IngredientCode("INGR_ASPI"), "아스피린", "항혈전", "혈전예방")
        val tylenol = DrugSummary(ItemSeq("3"), "타이레놀정", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")
        val codewon = DrugSummary(ItemSeq("4"), "코대원정", IngredientCode("INGR_ACET"), "아세트아미노펜", "감기", "기침")
        val vitamin = DrugSummary(ItemSeq("5"), "비타민C", IngredientCode("INGR_VITC"), "아스코르빈산", "영양제", "항산화")
        val catalog = FakeDrugCatalogRepository(
            drugs = listOf(ibuprofen, aspirin, tylenol, codewon, vitamin),
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(MedicationId("d1"), ibuprofen, DosageSchedule.Scheduled(1, 3, 3, EpochMinute(8 * 60L)), prescriptionId = PrescriptionId("rx-d"), cardGroupId = CardGroupId("g-danger")),
                ActiveMedication(MedicationId("d2"), aspirin, DosageSchedule.Scheduled(1, 3, 3, EpochMinute(8 * 60L)), prescriptionId = PrescriptionId("rx-d"), cardGroupId = CardGroupId("g-danger")),
                ActiveMedication(MedicationId("w1"), tylenol, DosageSchedule.Scheduled(1, 3, 3, EpochMinute(8 * 60L)), prescriptionId = PrescriptionId("rx-w"), cardGroupId = CardGroupId("g-warn")),
                ActiveMedication(MedicationId("w2"), codewon, DosageSchedule.Scheduled(1, 3, 3, EpochMinute(8 * 60L)), prescriptionId = PrescriptionId("rx-w"), cardGroupId = CardGroupId("g-warn")),
                ActiveMedication(MedicationId("v1"), vitamin, DosageSchedule.Scheduled(1, 10, 30, EpochMinute(8 * 60L)), prescriptionId = PrescriptionId("rx-v"), cardGroupId = CardGroupId("g-vit")),
            ),
        )
        val vm = MyBagsViewModel(medRepo, EvaluateDurSignalUseCase(catalog), FakeClockProvider(), durDispatcher = dispatcher)
        advanceUntilIdle()

        val cards = vm.state.value.activeCards.associateBy { it.cardGroupId }
        assertEquals(zero.pilllight.core.model.DurSignal.DANGER, cards[CardGroupId("g-danger")]?.cautionSeverity)
        assertEquals(zero.pilllight.core.model.DurSignal.WARN, cards[CardGroupId("g-warn")]?.cautionSeverity)
        assertEquals(null, cards[CardGroupId("g-vit")]?.cautionSeverity)
        assertEquals("10/30회 남음", cards[CardGroupId("g-vit")]?.doseProgressText)
    }

    @Test
    fun mergedCardExposesSubGroupsForExpandToggleAndCapsAtThree() = runTest(dispatcher) {
        val meds = (1..4).map { idx ->
            ActiveMedication(
                id = MedicationId("m-$idx"),
                prescriptionId = PrescriptionId("rx-$idx"),
                drug = DrugSummary(ItemSeq("$idx"), "약$idx", IngredientCode("C$idx"), "성분$idx", "분류$idx", "효능$idx"),
                schedule = DosageSchedule.Scheduled(1, 5, 5, EpochMinute(8 * 60L)),
                cardGroupId = CardGroupId("g-merged-4"),
            )
        }
        val vm = MyBagsViewModel(
            FakeMedicationRepository(initial = meds),
            EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val card = vm.state.value.activeCards.single()
        assertTrue(card.isMerged)
        assertEquals(4, card.subGroups.size)
        assertEquals(1, hiddenItemCountForMyBagCard(card.subGroups.size))
        assertEquals(3, visibleItemsForMyBagCard(card.subGroups, expanded = false).size)
        assertEquals(4, visibleItemsForMyBagCard(card.subGroups, expanded = true).size)
    }

    @Test
    fun mergedCardLabelsOnceDailyPrescriptionWithoutMorningAssumption() = runTest(dispatcher) {
        val meds = listOf(
            ActiveMedication(
                id = MedicationId("m-3x"),
                prescriptionId = PrescriptionId("rx-3x"),
                drug = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화"),
                schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 6, totalDoses = 9, nextAlarmAt = EpochMinute(8 * 60L)),
                cardGroupId = CardGroupId("g-merged-daily"),
            ),
            ActiveMedication(
                id = MedicationId("m-1x"),
                prescriptionId = PrescriptionId("rx-1x"),
                drug = DrugSummary(ItemSeq("2"), "저녁영양제", IngredientCode("C2"), "성분2", "영양제", "보충"),
                schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 10, totalDoses = 30, nextAlarmAt = EpochMinute(18 * 60L + 30L)),
                cardGroupId = CardGroupId("g-merged-daily"),
            ),
            ActiveMedication(
                id = MedicationId("m-1x-a"),
                prescriptionId = PrescriptionId("rx-1x-a"),
                drug = DrugSummary(ItemSeq("3"), "비타민D", IngredientCode("C3"), "성분3", "영양제", "보충"),
                schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 10, totalDoses = 30, nextAlarmAt = EpochMinute(8 * 60L)),
                cardGroupId = CardGroupId("g-merged-both-1x"),
            ),
            ActiveMedication(
                id = MedicationId("m-1x-b"),
                prescriptionId = PrescriptionId("rx-1x-b"),
                drug = DrugSummary(ItemSeq("4"), "오메가3", IngredientCode("C4"), "성분4", "영양제", "보충"),
                schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 10, totalDoses = 30, nextAlarmAt = EpochMinute(18 * 60L + 30L)),
                cardGroupId = CardGroupId("g-merged-both-1x"),
            ),
        )
        val vm = MyBagsViewModel(
            FakeMedicationRepository(initial = meds),
            EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val cards = vm.state.value.activeCards.associateBy { it.cardGroupId }
        val mixedCard = cards.getValue(CardGroupId("g-merged-daily"))
        val onceDailySubGroup = mixedCard.subGroups.first { it.prescriptionId == PrescriptionId("rx-1x") }
        val threeDailySubGroup = mixedCard.subGroups.first { it.prescriptionId == PrescriptionId("rx-3x") }
        assertEquals("저녁영양제", onceDailySubGroup.label)
        assertEquals("하루 1번", onceDailySubGroup.frequencyNote)
        assertEquals("감기약", threeDailySubGroup.label)
        assertEquals(null, threeDailySubGroup.frequencyNote)

        val bothOnceCard = cards.getValue(CardGroupId("g-merged-both-1x"))
        assertTrue(bothOnceCard.subGroups.all { it.frequencyNote == null })
    }

    @Test
    fun rapidDoubleSubmitCreateFolderCreatesOnlyOneFolder() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val vm = MyBagsViewModel(
            medRepo,
            EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        vm.onIntent(MyBagsIntent.OpenCreateFolderSheet)
        vm.onIntent(MyBagsIntent.UpdateFolderName("아침\n약"))
        assertEquals("아침 약", (vm.state.value.sheetState as MyBagsSheetState.CreateFolder).name)

        vm.onIntent(MyBagsIntent.SubmitCreateFolder)
        vm.onIntent(MyBagsIntent.SubmitCreateFolder)
        advanceUntilIdle()

        assertEquals(1, medRepo.getFolders().size)
        assertEquals(MyBagsSheetState.Hidden, vm.state.value.sheetState)
    }

    @Test
    fun unlimitedCardsShowContinuingAndCompletedCopyWithoutZeroDenominator() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val slot = EpochMinute(20_800L * 1440L + 8 * 60L)
        val unlimitedSpec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            duration = ScheduleDuration.Unlimited,
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("u-active"),
                    prescriptionId = PrescriptionId("rx-u-active"),
                    drug = DrugSummary(ItemSeq("1"), "활성무제한약"),
                    schedule = DosageSchedule.Scheduled(1, 90, 0, slot),
                    customScheduleSpec = unlimitedSpec,
                ),
            ),
            alarmEpochMinutes = listOf(slot),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("u-done"),
                    prescriptionId = PrescriptionId("rx-u-done"),
                    drug = DrugSummary(ItemSeq("2"), "완료무제한약"),
                    schedule = DosageSchedule.Scheduled(1, 0, 0, slot),
                    customScheduleSpec = unlimitedSpec,
                    completedAt = slot,
                ),
            ),
            alarmEpochMinutes = listOf(slot),
        )
        val vm = MyBagsViewModel(
            medRepo,
            EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            FakeClockProvider(epochMinutes = slot, hour = 8, minute = 0),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        assertEquals("계속 복용 중", vm.state.value.activeCards.single().doseProgressText)
        assertEquals("복용 완료", vm.state.value.completedCards.single().doseProgressText)
    }

    @Test
    fun mergedCardSubGroupShowsContinuingInsteadOfZeroDenominatorForUnlimited() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val slot = EpochMinute(20_800L * 1440L + 8 * 60L)
        val unlimitedSpec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            duration = ScheduleDuration.Unlimited,
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("fix-m"),
                    prescriptionId = PrescriptionId("rx-fix-m"),
                    cardGroupId = CardGroupId("g-merged-u"),
                    drug = DrugSummary(ItemSeq("1"), "단기약"),
                    schedule = DosageSchedule.Scheduled(1, 3, 3, slot),
                ),
                ActiveMedication(
                    id = MedicationId("unl-m"),
                    prescriptionId = PrescriptionId("rx-unl-m"),
                    cardGroupId = CardGroupId("g-merged-u"),
                    drug = DrugSummary(ItemSeq("2"), "무제한약"),
                    schedule = DosageSchedule.Scheduled(1, 90, 0, slot),
                    customScheduleSpec = unlimitedSpec,
                ),
            ),
            alarmEpochMinutes = listOf(slot, EpochMinute(slot.value + 1440L), EpochMinute(slot.value + 2880L)),
        )
        val vm = MyBagsViewModel(
            medRepo,
            EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            FakeClockProvider(epochMinutes = slot, hour = 8, minute = 0),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val card = vm.state.value.activeCards.single()
        assertEquals("계속 복용 중", card.doseProgressText)
        val unlimitedSub = card.subGroups.first { it.prescriptionId == PrescriptionId("rx-unl-m") }
        assertEquals("계속 복용 중", unlimitedSub.remainingLabel)
        assertFalse(card.subGroups.any { it.remainingLabel.contains("/0회") })
    }

    @Test
    fun setsCautionSeverityDangerForContraindicationAndWarnForEfficacyDuplicate() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("d1"),
                prescriptionId = PrescriptionId("rx-d1"),
                cardGroupId = CardGroupId("g-d1"),
                drug = DrugSummary(ItemSeq("1"), "모렘정", IngredientCode("D000297"), "돔페리돈"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("d2"),
                prescriptionId = PrescriptionId("rx-d2"),
                cardGroupId = CardGroupId("g-d2"),
                drug = DrugSummary(ItemSeq("2"), "클래리시드정", IngredientCode("D000373"), "클래리트로마이신"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("w1"),
                prescriptionId = PrescriptionId("rx-w1"),
                cardGroupId = CardGroupId("g-w1"),
                drug = DrugSummary(ItemSeq("10"), "이부펜정", IngredientCode("D000363"), "이부프로펜", "비스테로이드성 소염제"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("w2"),
                prescriptionId = PrescriptionId("rx-w2"),
                cardGroupId = CardGroupId("g-w2"),
                drug = DrugSummary(ItemSeq("11"), "록스코정", IngredientCode("D000525"), "록소프로펜", "비스테로이드성 소염제"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("D000297") to IngredientCode("D000373")),
        )
        val vm = MyBagsViewModel(
            medRepo,
            EvaluateDurSignalUseCase(catalog),
            FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        val cards = vm.state.value.activeCards.associateBy { it.cardGroupId }
        assertEquals(zero.pilllight.core.model.DurSignal.DANGER, cards[CardGroupId("g-d1")]?.cautionSeverity)
        assertEquals(zero.pilllight.core.model.DurSignal.DANGER, cards[CardGroupId("g-d2")]?.cautionSeverity)
        assertEquals(zero.pilllight.core.model.DurSignal.WARN, cards[CardGroupId("g-w1")]?.cautionSeverity)
        assertEquals(zero.pilllight.core.model.DurSignal.WARN, cards[CardGroupId("g-w2")]?.cautionSeverity)
    }

    @Test
    fun mixedDangerAndWarnOverlapsPrioritizeDangerWhileWarnOnlyStaysWarn() = runTest(dispatcher) {
        val domperidone = DrugSummary(ItemSeq("1"), "모렘정", IngredientCode("D000297"), "돔페리돈")
        val clarithromycin = DrugSummary(ItemSeq("2"), "클래리시드정", IngredientCode("D000373"), "클래리트로마이신")
        val tylenol = DrugSummary(ItemSeq("3"), "타이레놀정", IngredientCode("INGR_ACET"), "아세트아미노펜")
        val panpyrin = DrugSummary(ItemSeq("4"), "판피린티정", IngredientCode("INGR_ACET"), "아세트아미노펜")
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(MedicationId("m4"), panpyrin, DosageSchedule.AsNeeded, prescriptionId = PrescriptionId("rx-3"), cardGroupId = CardGroupId("g-warn-only")),
                ActiveMedication(MedicationId("m1"), domperidone, DosageSchedule.AsNeeded, prescriptionId = PrescriptionId("rx-1"), cardGroupId = CardGroupId("g-mix")),
                ActiveMedication(MedicationId("m2"), tylenol, DosageSchedule.AsNeeded, prescriptionId = PrescriptionId("rx-1"), cardGroupId = CardGroupId("g-mix")),
                ActiveMedication(MedicationId("m3"), clarithromycin, DosageSchedule.AsNeeded, prescriptionId = PrescriptionId("rx-2"), cardGroupId = CardGroupId("g-danger-only")),
            ),
        )
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("D000297") to IngredientCode("D000373")),
        )
        val vm = MyBagsViewModel(
            medRepo,
            EvaluateDurSignalUseCase(catalog),
            FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val cards = vm.state.value.activeCards.associateBy { it.cardGroupId }
        assertEquals(zero.pilllight.core.model.DurSignal.DANGER, cards[CardGroupId("g-mix")]?.cautionSeverity)
        assertEquals(zero.pilllight.core.model.DurSignal.DANGER, cards[CardGroupId("g-danger-only")]?.cautionSeverity)
        assertEquals(zero.pilllight.core.model.DurSignal.WARN, cards[CardGroupId("g-warn-only")]?.cautionSeverity)
    }

    @Test
    fun persistsExpandedCardTargetsAcrossFilterDragAndPrunesDeletedOrMergedCards() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val slot = EpochMinute(20_800L * 1440L + 8 * 60L)
        medRepo.registerPrescriptionSchedule(
            medications = (1..4).map { i ->
                ActiveMedication(
                    id = MedicationId("a-$i"),
                    prescriptionId = PrescriptionId("rx-a"),
                    cardGroupId = CardGroupId("g-a"),
                    drug = DrugSummary(ItemSeq("a-$i"), "약A$i"),
                    schedule = DosageSchedule.Scheduled(1, 3, 3, slot),
                )
            },
            alarmEpochMinutes = listOf(slot),
        )
        medRepo.registerPrescriptionSchedule(
            medications = (1..4).map { i ->
                ActiveMedication(
                    id = MedicationId("b-$i"),
                    prescriptionId = PrescriptionId("rx-b"),
                    cardGroupId = CardGroupId("g-b"),
                    drug = DrugSummary(ItemSeq("b-$i"), "약B$i"),
                    schedule = DosageSchedule.Scheduled(1, 3, 3, slot),
                )
            },
            alarmEpochMinutes = listOf(slot),
        )
        val folder = medRepo.createFolder("아침약", listOf(CardGroupId("g-a")), EpochMinute(100L))

        val vm = MyBagsViewModel(
            medRepo,
            EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            FakeClockProvider(epochMinutes = slot),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val targetA = vm.state.value.activeCards.first { it.cardGroupId == CardGroupId("g-a") }.bagDetailTarget
        val targetB = vm.state.value.activeCards.first { it.cardGroupId == CardGroupId("g-b") }.bagDetailTarget

        vm.onIntent(MyBagsIntent.ToggleCardExpanded(targetA))
        vm.onIntent(MyBagsIntent.ToggleCardExpanded(targetB))
        assertEquals(setOf(targetA, targetB), vm.state.value.expandedCardTargets)

        vm.onIntent(MyBagsIntent.SelectFilter(BagFilterTab.Folder(folder.id, folder.name)))
        vm.onIntent(MyBagsIntent.SelectFilter(BagFilterTab.Completed))
        vm.onIntent(MyBagsIntent.SelectFilter(BagFilterTab.AllActive))
        assertEquals(setOf(targetA, targetB), vm.state.value.expandedCardTargets)

        // 드래그 시작/취소 및 재정렬 커밋 후에도 펼침 상태 유지
        vm.onIntent(MyBagsIntent.StartDrag(CardGroupId("g-a")))
        vm.onIntent(MyBagsIntent.CancelDrag)
        assertEquals(setOf(targetA, targetB), vm.state.value.expandedCardTargets)

        vm.onIntent(MyBagsIntent.StartDrag(CardGroupId("g-b")))
        vm.onIntent(MyBagsIntent.UpdateDragTarget(DragDropTarget.Reorder(targetIndex = 0)))
        vm.onIntent(MyBagsIntent.EndDragAndCommit)
        advanceUntilIdle()
        assertEquals(setOf(targetA, targetB), vm.state.value.expandedCardTargets)

        // 카드 삭제 시 사라진 타깃은 expandedCardTargets에서 정리
        medRepo.deleteCardGroupPermanently(CardGroupId("g-a"))
        advanceUntilIdle()
        assertEquals(setOf(targetB), vm.state.value.expandedCardTargets)

        // 재토글로 접힘 확인
        vm.onIntent(MyBagsIntent.ToggleCardExpanded(targetB))
        assertFalse(targetB in vm.state.value.expandedCardTargets)
    }
}
