package zero.friends.pilllight.feature.mybags

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.testing.FakeAlarmScheduler
import zero.friends.pilllight.core.testing.FakeClockProvider
import zero.friends.pilllight.core.testing.FakeDrugCatalogRepository
import zero.friends.pilllight.core.testing.FakeMedicationRepository
import zero.friends.pilllight.domain.usecase.EvaluateDurSignalUseCase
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
                    id = "rx-active",
                    prescriptionId = "rx-active",
                    drug = DrugSummary("1", "코대원정", "C1", "아세트아미노펜", "감기", "완화"),
                    remainingDoses = 5,
                    totalDoses = 9,
                    dailyCount = 3,
                    nextAlarmEpochMinute = 8 * 60L,
                ),
                ActiveMedication(
                    id = "rx-done",
                    prescriptionId = "rx-done",
                    drug = DrugSummary("2", "완료약", "C2", "성분2", "위장", "보호"),
                    remainingDoses = 0,
                    totalDoses = 9,
                    dailyCount = 3,
                    nextAlarmEpochMinute = 8 * 60L,
                    completedAtEpochMinute = 100L,
                ),
            ),
        )
        advanceUntilIdle()

        assertEquals(1, vm.state.value.activeCardCount)
        assertEquals(1, vm.state.value.completedCards.size)
        assertEquals(listOf("rx-active"), vm.state.value.visibleCards.map { it.cardGroupId })

        vm.onIntent(MyBagsIntent.SelectFilter(BagFilterTab.Completed))
        assertEquals(listOf("rx-done"), vm.state.value.visibleCards.map { it.cardGroupId })
    }

    @Test
    fun createFolderMovesCardsWithSingleFolderRuleAndDeletePreservesCardsInAll() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = "rx-1",
                    prescriptionId = "rx-1",
                    drug = DrugSummary("1", "오메가3", "C1", "오메가3", "영양제", "혈행"),
                    remainingDoses = 24,
                    totalDoses = 30,
                    dailyCount = 1,
                    nextAlarmEpochMinute = 8 * 60L,
                    bagTitle = "매일 아침 영양제",
                ),
                ActiveMedication(
                    id = "rx-2",
                    prescriptionId = "rx-2",
                    drug = DrugSummary("2", "타이레놀정 500mg", "C2", "아세트아미노펜", "해열진통", "완화"),
                    remainingDoses = 0,
                    totalDoses = 0,
                    dailyCount = 0,
                    nextAlarmEpochMinute = Long.MAX_VALUE,
                    alarmEnabled = false,
                    bagTitle = "두통·해열 상비약",
                ),
            ),
        )
        val vm = MyBagsViewModel(medRepo, EvaluateDurSignalUseCase(FakeDrugCatalogRepository()), FakeClockProvider(), durDispatcher = dispatcher)
        advanceUntilIdle()

        assertEquals("복용 중인 약 2개 · 알람 켜짐 1개", vm.state.value.summaryText)

        vm.onIntent(MyBagsIntent.OpenCreateFolderSheet)
        vm.onIntent(MyBagsIntent.SelectRecommendedFolderName("영양제"))
        vm.onIntent(MyBagsIntent.ToggleFolderCardSelection("rx-1"))
        assertEquals("1개 담고 폴더 만들기", vm.state.value.createFolderSheet.submitButtonLabel)

        vm.onIntent(MyBagsIntent.SubmitCreateFolder)
        advanceUntilIdle()

        val createdFolder = vm.state.value.folders.single()
        assertEquals("영양제", createdFolder.name)
        assertEquals(BagFilterTab.Folder(createdFolder.id, "영양제"), vm.state.value.selectedFilter)
        assertEquals(listOf("rx-1"), vm.state.value.visibleCards.map { it.cardGroupId })

        // Deleting folder resets filter to 전체 and keeps rx-1 intact
        vm.onIntent(MyBagsIntent.DeleteFolder(createdFolder.id))
        advanceUntilIdle()
        assertEquals(BagFilterTab.AllActive, vm.state.value.selectedFilter)
        assertEquals(2, vm.state.value.visibleCards.size)
        assertEquals(null, vm.state.value.activeCards.first { it.cardGroupId == "rx-1" }.folderId)
    }

    @Test
    fun dragGeometryResolvesOneThirdOverlapMergeAndGapReorderCleanly() {
        val bounds = listOf(
            CardVerticalBounds("c0", topPx = 0f, bottomPx = 150f),
            CardVerticalBounds("c1", topPx = 166f, bottomPx = 316f),
            CardVerticalBounds("c2", topPx = 332f, bottomPx = 482f),
        )

        // Dragging c2 onto c0 covering > 1/3 with center inside c0 inner band -> Merge(c0)
        val mergeTarget = resolveMyBagDragTarget(
            draggedCardGroupId = "c2",
            dragTopPx = 10f,
            dragBottomPx = 160f,
            orderedBounds = bounds,
        )
        assertTrue(mergeTarget is DragDropTarget.Merge && mergeTarget.targetCardGroupId == "c0")

        // Dragging c2 into the gap between c0 and c1 (center at 158) -> Reorder(index = 1)
        val reorderTarget = resolveMyBagDragTarget(
            draggedCardGroupId = "c2",
            dragTopPx = 83f,
            dragBottomPx = 233f,
            orderedBounds = bounds,
        )
        assertEquals(DragDropTarget.Reorder(targetIndex = 1), reorderTarget)
    }

    @Test
    fun dragMergeBlocksContraindicatedPairAndAllowsSafePairWithUnmergeRestore() = runTest(dispatcher) {
        val ibu = DrugSummary("1", "이부프로펜정 400mg", "INGR_IBUP", "이부프로펜", "소염진통", "완화")
        val asp = DrugSummary("2", "아스피린프로텍트정 100mg", "INGR_ASPI", "아스피린", "항혈전", "예방")
        val omega = DrugSummary("3", "오메가3", "INGR_OMEGA3", "오메가3", "영양제", "혈행")

        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication("rx-ibu", ibu, 6, 9, 3, 8 * 60L, prescriptionId = "rx-ibu", bagTitle = "진통제"),
                ActiveMedication("rx-asp", asp, 18, 30, 1, 8 * 60L, prescriptionId = "rx-asp", bagTitle = "순환기 처방약"),
                ActiveMedication("rx-omega", omega, 24, 30, 1, 8 * 60L, prescriptionId = "rx-omega", bagTitle = "아침 영양제"),
            ),
        )
        val catalog = FakeDrugCatalogRepository(contraindications = setOf("INGR_IBUP" to "INGR_ASPI"))
        val vm = MyBagsViewModel(medRepo, EvaluateDurSignalUseCase(catalog), FakeClockProvider(), durDispatcher = dispatcher)
        advanceUntilIdle()

        // Hover rx-ibu over rx-asp -> blocked by DUR!
        vm.onIntent(MyBagsIntent.StartDrag("rx-ibu"))
        vm.onIntent(MyBagsIntent.UpdateDragTarget(DragDropTarget.Merge("rx-asp", 0.6f)))
        assertTrue(vm.state.value.dragState.isHoverMergeBlockedByDur)
        vm.onIntent(MyBagsIntent.EndDragAndCommit)
        advanceUntilIdle()
        assertEquals(3, vm.state.value.activeCardCount)
        assertTrue(vm.effect.first() is MyBagsEffect.ShowToast)

        // Hover rx-omega over rx-ibu -> safe merge!
        vm.onIntent(MyBagsIntent.StartDrag("rx-omega"))
        vm.onIntent(MyBagsIntent.UpdateDragTarget(DragDropTarget.Merge("rx-ibu", 0.6f)))
        assertFalse(vm.state.value.dragState.isHoverMergeBlockedByDur)
        vm.onIntent(MyBagsIntent.EndDragAndCommit)
        advanceUntilIdle()

        assertEquals(2, vm.state.value.activeCardCount)
        val bundled = vm.state.value.activeCards.first { it.cardGroupId == "rx-ibu" }
        assertTrue(bundled.isMerged)
        assertEquals(2, bundled.mergedBagCount)
        assertTrue(vm.state.value.dragHintDismissed)

        // Unmerge restores 3 individual cards
        vm.onIntent(MyBagsIntent.UnmergeCardGroup("rx-ibu"))
        advanceUntilIdle()
        assertEquals(3, vm.state.value.activeCardCount)
    }

    @Test
    fun prnTakeUpdatesLastTakenLabelWithoutCompletingCard() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = "prn-tylenol",
                prescriptionId = "prn-tylenol",
                drug = DrugSummary("1", "타이레놀정 500mg", "C1", "아세트아미노펜", "해열진통", "완화"),
                remainingDoses = 0,
                totalDoses = 0,
                dailyCount = 0,
                nextAlarmEpochMinute = Long.MAX_VALUE,
                alarmEnabled = false,
                bagTitle = "두통·해열 상비약",
            ),
        )
        val clock = FakeClockProvider(epochMinutes = 14 * 60L + 10L, hour = 14, minute = 10)
        val vm = MyBagsViewModel(medRepo, EvaluateDurSignalUseCase(FakeDrugCatalogRepository()), clock, durDispatcher = dispatcher)
        advanceUntilIdle()

        assertEquals("복용 중인 약 1개 · 알람 켜짐 0개", vm.state.value.summaryText)
        assertEquals("아직 복용 기록 없음", vm.state.value.activeCards.single().lastTakenLabel)

        vm.onIntent(MyBagsIntent.TakePrnDose("prn-tylenol"))
        advanceUntilIdle()

        assertEquals(1, vm.state.value.activeCardCount)
        assertTrue(vm.state.value.completedCards.isEmpty())
        assertEquals("마지막 복용: 오늘 오후 2:10", vm.state.value.activeCards.single().lastTakenLabel)
    }

    @Test
    fun mixedAlarmMergeIsBlockedAndCompleteSyncsUnifiedAlarms() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val alarmScheduler = FakeAlarmScheduler()
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-1",
                    prescriptionId = "rx-1",
                    drug = DrugSummary("1", "감기약", "C1", "성분1", "감기", "완화"),
                    remainingDoses = 3,
                    totalDoses = 3,
                    dailyCount = 3,
                    nextAlarmEpochMinute = 10_000L,
                    alarmEnabled = true,
                ),
            ),
            alarmEpochMinutes = listOf(10_000L, 10_360L, 10_720L),
        )
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = "prn-1",
                prescriptionId = "prn-1",
                drug = DrugSummary("2", "타이레놀", "C2", "아세트아미노펜", "해열진통", "완화"),
                remainingDoses = 0,
                totalDoses = 0,
                dailyCount = 0,
                nextAlarmEpochMinute = Long.MAX_VALUE,
                alarmEnabled = false,
            ),
        )

        val vm = MyBagsViewModel(
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = 9_500L),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        vm.onIntent(MyBagsIntent.StartDrag("prn-1"))
        vm.onIntent(MyBagsIntent.UpdateDragTarget(DragDropTarget.Merge("rx-1", overlapRatio = 0.5f)))
        assertTrue(vm.state.value.dragState.isHoverMergeBlockedByDur)
        vm.onIntent(MyBagsIntent.EndDragAndCommit)
        advanceUntilIdle()

        assertEquals(2, vm.state.value.activeCardCount)
        assertTrue(vm.state.value.feedbackBanner?.contains("합칠 수 없어요") == true)

        vm.onIntent(MyBagsIntent.CompleteCardGroup("rx-1"))
        advanceUntilIdle()
        assertEquals(1, alarmScheduler.syncedUnifiedSlots.size)
        assertTrue(alarmScheduler.syncedUnifiedSlots.last().isEmpty())
    }

    @Test
    fun openQuickAddPassesSelectedFolderIdAndNullOnAllTab() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val folder = medRepo.createFolder(name = "영양제", assignCardGroupIds = emptyList(), nowEpochMinute = 100L)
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
    }
}
