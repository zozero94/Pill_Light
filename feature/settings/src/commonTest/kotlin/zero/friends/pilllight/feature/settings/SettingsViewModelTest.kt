package zero.friends.pilllight.feature.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.AppThemeMode
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.BatteryOptimizationStatus
import zero.friends.pilllight.core.model.DeviceSettingsPermissions
import zero.friends.pilllight.core.model.DosageSchedule
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.MedicationId
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.model.SystemSettingsDestination
import zero.friends.pilllight.core.testing.FakeAlarmScheduler
import zero.friends.pilllight.core.testing.FakeMedicationRepository

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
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
    fun syncPlatformEnvironmentAndPermissionClicksEmitExpectedEffects() = runTest(dispatcher) {
        val repo = FakeMedicationRepository()
        val scheduler = FakeAlarmScheduler()
        val vm = SettingsViewModel(repo, scheduler)
        advanceUntilIdle()

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(
                    notificationGranted = true,
                    cameraGranted = false,
                    batteryOptimization = BatteryOptimizationStatus.Restricted,
                ),
                appVersionName = "1.2.3",
                privacyPolicyUrl = "",
            ),
        )

        assertTrue(vm.state.value.permissions.notificationGranted)
        assertFalse(vm.state.value.permissions.cameraGranted)
        assertEquals(BatteryOptimizationStatus.Restricted, vm.state.value.permissions.batteryOptimization)
        assertEquals("1.2.3", vm.state.value.appVersionName)

        vm.onIntent(SettingsIntent.ClickNotificationPermission)
        assertEquals(
            SettingsEffect.OpenSystemSettings(SystemSettingsDestination.NOTIFICATION_SETTINGS),
            vm.effect.first(),
        )

        vm.onIntent(SettingsIntent.ClickCameraPermission)
        assertEquals(
            SettingsEffect.OpenSystemSettings(SystemSettingsDestination.APP_DETAILS_SETTINGS),
            vm.effect.first(),
        )

        vm.onIntent(SettingsIntent.ClickBatteryOptimization)
        assertEquals(SettingsSheetState.BatteryOptimizationGuide, vm.state.value.sheetState)

        vm.onIntent(SettingsIntent.ConfirmOpenBatteryAppSettings)
        assertEquals(SettingsSheetState.Hidden, vm.state.value.sheetState)
        assertEquals(
            SettingsEffect.OpenSystemSettings(SystemSettingsDestination.APP_DETAILS_SETTINGS),
            vm.effect.first(),
        )
    }

    @Test
    fun batteryGuideIsIgnoredWhenNotApplicableOnIos() = runTest(dispatcher) {
        val vm = SettingsViewModel(FakeMedicationRepository(), FakeAlarmScheduler())
        advanceUntilIdle()

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(
                    batteryOptimization = BatteryOptimizationStatus.NotApplicable,
                ),
                appVersionName = "1.0.0",
                privacyPolicyUrl = "",
            ),
        )
        vm.onIntent(SettingsIntent.ClickBatteryOptimization)

        assertEquals(SettingsSheetState.Hidden, vm.state.value.sheetState)
    }

    @Test
    fun themeModeSelectionPersistsAndUpdatesState() = runTest(dispatcher) {
        val repo = FakeMedicationRepository(initialThemeMode = AppThemeMode.SYSTEM)
        val vm = SettingsViewModel(repo, FakeAlarmScheduler())
        advanceUntilIdle()
        assertEquals(AppThemeMode.SYSTEM, vm.state.value.themeMode)

        vm.onIntent(SettingsIntent.SelectThemeMode(AppThemeMode.DARK))
        advanceUntilIdle()
        assertEquals(AppThemeMode.DARK, vm.state.value.themeMode)
        assertEquals(AppThemeMode.DARK, repo.getThemeMode())

        vm.onIntent(SettingsIntent.SelectThemeMode(AppThemeMode.LIGHT))
        advanceUntilIdle()
        assertEquals(AppThemeMode.LIGHT, vm.state.value.themeMode)
        assertEquals(AppThemeMode.LIGHT, repo.getThemeMode())
    }

    @Test
    fun resetAllDataGuardsEmptyStateAndClearsDataWhilePreservingTheme() = runTest(dispatcher) {
        val emptyRepo = FakeMedicationRepository()
        val emptyVm = SettingsViewModel(emptyRepo, FakeAlarmScheduler())
        advanceUntilIdle()

        emptyVm.onIntent(SettingsIntent.ClickResetAllData)
        assertEquals(SettingsDialogState.Hidden, emptyVm.state.value.dialogState)
        assertEquals("초기화할 복약 기록이 없어요", emptyVm.state.value.feedbackMessage)

        val seededMed = ActiveMedication(
            id = MedicationId("m-1"),
            prescriptionId = PrescriptionId("rx-1"),
            drug = DrugSummary(ItemSeq("1"), "타이레놀정"),
            schedule = DosageSchedule.Scheduled(3, 6, 9, EpochMinute(1_000L)),
        )
        val seededFolder = BagFolder(id = FolderId("f-1"), name = "감기약", createdAt = EpochMinute(500L))
        val repo = FakeMedicationRepository(
            initial = listOf(seededMed),
            streak = 5,
            initialFolders = listOf(seededFolder),
            initialThemeMode = AppThemeMode.DARK,
        )
        val scheduler = FakeAlarmScheduler()
        val vm = SettingsViewModel(repo, scheduler)
        advanceUntilIdle()

        assertEquals(1, vm.state.value.storedDrugCount)
        assertEquals(1, vm.state.value.storedFolderCount)

        vm.onIntent(SettingsIntent.ClickResetAllData)
        assertEquals(
            SettingsDialogState.ConfirmResetAllData(drugCount = 1, folderCount = 1),
            vm.state.value.dialogState,
        )

        vm.onIntent(SettingsIntent.ConfirmResetAllData)
        advanceUntilIdle()

        assertEquals(SettingsDialogState.Hidden, vm.state.value.dialogState)
        assertEquals(0, vm.state.value.storedDrugCount)
        assertEquals(0, vm.state.value.storedFolderCount)
        assertEquals(0, repo.getStreakDays())
        assertEquals(AppThemeMode.DARK, repo.getThemeMode())
        assertEquals(listOf(emptyList()), scheduler.syncedUnifiedSlots)
        assertEquals("모든 복약 기록을 초기화했어요", vm.state.value.feedbackMessage)
    }

    @Test
    fun privacyPolicyBranchesOnUrlPresenceAndDisclaimerOpensSheet() = runTest(dispatcher) {
        val vm = SettingsViewModel(FakeMedicationRepository(), FakeAlarmScheduler())
        advanceUntilIdle()

        vm.onIntent(SettingsIntent.ClickPrivacyPolicy)
        assertEquals(SettingsSheetState.PrivacyPolicySummary, vm.state.value.sheetState)

        vm.onIntent(SettingsIntent.ClickDataSourceAndDisclaimer)
        assertEquals(SettingsSheetState.DataSourceAndDisclaimer, vm.state.value.sheetState)

        vm.onIntent(SettingsIntent.DismissSheet)
        assertEquals(SettingsSheetState.Hidden, vm.state.value.sheetState)

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(),
                appVersionName = "1.0.0",
                privacyPolicyUrl = "https://example.com/privacy",
            ),
        )
        vm.onIntent(SettingsIntent.ClickPrivacyPolicy)
        assertEquals(
            SettingsEffect.OpenExternalUrl("https://example.com/privacy"),
            vm.effect.first(),
        )
    }
}
