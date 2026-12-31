package zero.pilllight.feature.settings

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.AlarmRingBehavior
import zero.pilllight.core.model.AlarmSound
import zero.pilllight.core.model.AppThemeMode
import zero.pilllight.core.model.BagFolder
import zero.pilllight.core.model.BatteryOptimizationStatus
import zero.pilllight.core.model.BuiltInAlarmSound
import zero.pilllight.core.model.CameraPermissionStatus
import zero.pilllight.core.model.DeviceSettingsPermissions
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.ExactAlarmPermissionStatus
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.FullScreenIntentPermissionStatus
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.NotificationPermissionStatus
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.SystemSettingsDestination
import zero.pilllight.core.model.isSafeExternalWebUrl
import zero.pilllight.core.testing.FakeAlarmScheduler
import zero.pilllight.core.testing.FakeAlarmSoundPreviewPlayer
import zero.pilllight.core.testing.FakeClockProvider
import zero.pilllight.core.testing.FakeMedicationRepository
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.MedicationRepository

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

    private class ControllableSettingsRepo(
        private val delegate: FakeMedicationRepository = FakeMedicationRepository(),
    ) : MedicationRepository by delegate {
        var themeUpdateHandler: (suspend (AppThemeMode) -> Unit)? = null
        var clearHandler: (suspend () -> Unit)? = null
        var clearCallCount = 0

        override suspend fun updateThemeMode(mode: AppThemeMode) {
            val handler = themeUpdateHandler
            if (handler != null) handler(mode) else delegate.updateThemeMode(mode)
        }

        override suspend fun clearAllMedicationData() {
            clearCallCount += 1
            val handler = clearHandler
            if (handler != null) handler() else delegate.clearAllMedicationData()
        }

        override fun observeThemeMode(): Flow<AppThemeMode> = delegate.observeThemeMode()
        override suspend fun getThemeMode(): AppThemeMode = delegate.getThemeMode()
        override suspend fun getStreakDays(): Int = delegate.getStreakDays()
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
                    notificationPermission = NotificationPermissionStatus.Granted,
                    cameraPermission = CameraPermissionStatus.Denied,
                    batteryOptimization = BatteryOptimizationStatus.Restricted,
                ),
                appVersionName = "1.2.3",
                privacyPolicyUrl = "",
            ),
        )

        assertTrue(vm.state.value.permissions.notificationGranted)
        assertEquals(CameraPermissionStatus.Denied, vm.state.value.permissions.cameraPermission)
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

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(
                    notificationPermission = NotificationPermissionStatus.Granted,
                    cameraPermission = CameraPermissionStatus.NotDetermined,
                    batteryOptimization = BatteryOptimizationStatus.NotApplicable,
                ),
                appVersionName = "1.2.3",
                privacyPolicyUrl = "",
            ),
        )
        vm.onIntent(SettingsIntent.ClickCameraPermission)
        assertEquals(SettingsEffect.RequestCameraPermission, vm.effect.first())

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(
                    notificationPermission = NotificationPermissionStatus.Granted,
                    cameraPermission = CameraPermissionStatus.Granted,
                    batteryOptimization = BatteryOptimizationStatus.NotApplicable,
                ),
                appVersionName = "1.2.3",
                privacyPolicyUrl = "",
            ),
        )
        vm.onIntent(SettingsIntent.ClickCameraPermission)
        assertEquals(
            SettingsEffect.OpenSystemSettings(SystemSettingsDestination.APP_DETAILS_SETTINGS),
            vm.effect.first(),
        )

        // NotApplicable (Android) ignores ClickCameraPermission without emitting any effect
        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(
                    notificationPermission = NotificationPermissionStatus.Granted,
                    cameraPermission = CameraPermissionStatus.NotApplicable,
                    batteryOptimization = BatteryOptimizationStatus.Restricted,
                ),
                appVersionName = "1.2.3",
                privacyPolicyUrl = "",
            ),
        )
        vm.onIntent(SettingsIntent.ClickCameraPermission)
        vm.onIntent(SettingsIntent.ClickNotificationPermission)
        assertEquals(
            SettingsEffect.OpenSystemSettings(SystemSettingsDestination.NOTIFICATION_SETTINGS),
            vm.effect.first(),
        )
    }

    @Test
    fun clickNotificationPermissionRequestsPromptWhenNotDeterminedAndOpensSettingsOtherwise() = runTest(dispatcher) {
        val vm = SettingsViewModel(FakeMedicationRepository(), FakeAlarmScheduler())
        val effects = mutableListOf<SettingsEffect>()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect(effects::add)
        }
        advanceUntilIdle()

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(
                    notificationPermission = NotificationPermissionStatus.NotDetermined,
                ),
                appVersionName = "1.0.0",
                privacyPolicyUrl = "",
            ),
        )
        vm.onIntent(SettingsIntent.ClickNotificationPermission)
        advanceUntilIdle()

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(
                    notificationPermission = NotificationPermissionStatus.Denied,
                ),
                appVersionName = "1.0.0",
                privacyPolicyUrl = "",
            ),
        )
        vm.onIntent(SettingsIntent.ClickNotificationPermission)
        advanceUntilIdle()

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(
                    notificationPermission = NotificationPermissionStatus.Granted,
                ),
                appVersionName = "1.0.0",
                privacyPolicyUrl = "",
            ),
        )
        vm.onIntent(SettingsIntent.ClickNotificationPermission)
        advanceUntilIdle()

        assertEquals(
            listOf<SettingsEffect>(
                SettingsEffect.RequestNotificationPermission,
                SettingsEffect.OpenSystemSettings(SystemSettingsDestination.NOTIFICATION_SETTINGS),
                SettingsEffect.OpenSystemSettings(SystemSettingsDestination.NOTIFICATION_SETTINGS),
            ),
            effects,
        )
        collectJob.cancel()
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
    fun themeModeSelectionPersistsRollsBackOnFailureAndAvoidsStaleOverwrite() = runTest(dispatcher) {
        val base = FakeMedicationRepository(initialThemeMode = AppThemeMode.SYSTEM)
        val repo = ControllableSettingsRepo(base)
        val vm = SettingsViewModel(repo, FakeAlarmScheduler())
        advanceUntilIdle()
        assertEquals(AppThemeMode.SYSTEM, vm.state.value.themeMode)

        // Failure rolls back to last confirmed theme and shows Error feedback
        repo.themeUpdateHandler = { throw IllegalStateException("disk full") }
        vm.onIntent(SettingsIntent.SelectThemeMode(AppThemeMode.DARK))
        advanceUntilIdle()
        assertEquals(AppThemeMode.SYSTEM, vm.state.value.themeMode)
        assertTrue(vm.state.value.feedback is SettingsFeedback.Error)

        // Rapid switch cancels first slow write so stale failure never overwrites latest choice
        val slowFirst = CompletableDeferred<Unit>()
        repo.themeUpdateHandler = { mode ->
            if (mode == AppThemeMode.LIGHT) {
                slowFirst.await()
                throw IllegalStateException("stale failure")
            } else {
                base.updateThemeMode(mode)
            }
        }
        vm.onIntent(SettingsIntent.SelectThemeMode(AppThemeMode.LIGHT))
        testScheduler.runCurrent()
        vm.onIntent(SettingsIntent.SelectThemeMode(AppThemeMode.DARK))
        slowFirst.complete(Unit)
        advanceUntilIdle()

        assertEquals(AppThemeMode.DARK, vm.state.value.themeMode)
        assertEquals(AppThemeMode.DARK, base.getThemeMode())
    }

    @Test
    fun resetAllDataGuardsEmptyStateFolderOnlyAndInFlightConcurrency() = runTest(dispatcher) {
        val emptyVm = SettingsViewModel(FakeMedicationRepository(), FakeAlarmScheduler())
        advanceUntilIdle()
        emptyVm.onIntent(SettingsIntent.ClickResetAllData)
        assertEquals(SettingsDialogState.Hidden, emptyVm.state.value.dialogState)
        assertTrue(emptyVm.state.value.feedback is SettingsFeedback.Info)

        // Folder-only state still enables confirmation dialog
        val folderOnly = BagFolder(id = FolderId("f-only"), name = "영양제", createdAt = EpochMinute(500L))
        val folderOnlyVm = SettingsViewModel(
            FakeMedicationRepository(initialFolders = listOf(folderOnly)),
            FakeAlarmScheduler(),
        )
        advanceUntilIdle()
        folderOnlyVm.onIntent(SettingsIntent.ClickResetAllData)
        assertEquals(
            SettingsDialogState.ConfirmResetAllData(drugCount = 0, folderCount = 1),
            folderOnlyVm.state.value.dialogState,
        )

        // In-flight reset blocks duplicate confirms and dismiss intents
        val seededMed = ActiveMedication(
            id = MedicationId("m-1"),
            prescriptionId = PrescriptionId("rx-1"),
            drug = DrugSummary(ItemSeq("1"), "타이레놀정"),
            schedule = DosageSchedule.Scheduled(3, 6, 9, EpochMinute(1_000L)),
        )
        val base = FakeMedicationRepository(
            initial = listOf(seededMed),
            streak = 5,
            initialFolders = listOf(folderOnly),
            initialThemeMode = AppThemeMode.DARK,
        )
        val repo = ControllableSettingsRepo(base)
        val gate = CompletableDeferred<Unit>()
        repo.clearHandler = {
            gate.await()
            base.clearAllMedicationData()
        }
        val scheduler = FakeAlarmScheduler()
        val vm = SettingsViewModel(repo, scheduler)
        advanceUntilIdle()

        vm.onIntent(SettingsIntent.ClickResetAllData)
        vm.onIntent(SettingsIntent.ConfirmResetAllData)
        testScheduler.runCurrent()

        assertTrue(vm.state.value.isResetting)
        vm.onIntent(SettingsIntent.ConfirmResetAllData) // duplicate ignored
        vm.onIntent(SettingsIntent.DismissDialog) // blocked while resetting
        vm.onIntent(SettingsIntent.NavigateBack) // blocked while resetting
        testScheduler.runCurrent()
        assertEquals(1, repo.clearCallCount)
        assertTrue(vm.state.value.dialogState is SettingsDialogState.ConfirmResetAllData)

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(SettingsDialogState.Hidden, vm.state.value.dialogState)
        assertFalse(vm.state.value.isResetting)
        assertEquals(0, vm.state.value.storedDrugCount)
        assertEquals(0, vm.state.value.storedFolderCount)
        assertEquals(0, repo.getStreakDays())
        assertEquals(AppThemeMode.DARK, repo.getThemeMode())
        assertEquals(listOf(emptyList()), scheduler.syncedUnifiedSlots)
        assertTrue(vm.state.value.feedback is SettingsFeedback.Success)
    }

    @Test
    fun resetAllDataReportsAlarmFailureAndDbFailureAsErrorFeedback() = runTest(dispatcher) {
        val med = ActiveMedication(
            id = MedicationId("m-err"),
            prescriptionId = PrescriptionId("rx-err"),
            drug = DrugSummary(ItemSeq("1"), "타이레놀정"),
            schedule = DosageSchedule.Scheduled(1, 1, 1, EpochMinute(1_000L)),
        )
        val failingAlarmScheduler = object : AlarmScheduler {
            override suspend fun schedulePlan(prescriptionId: PrescriptionId, plan: zero.pilllight.core.model.DoseAlarmPlan) = Unit
            override suspend fun rescheduleNextAlarm(prescriptionId: PrescriptionId, newAlarmAt: EpochMinute) = Unit
            override suspend fun syncUnifiedSlotAlarms(slotMinutes: List<EpochMinute>) {
                throw IllegalStateException("alarm manager unavailable")
            }
        }
        val vm = SettingsViewModel(FakeMedicationRepository(initial = listOf(med)), failingAlarmScheduler)
        advanceUntilIdle()

        vm.onIntent(SettingsIntent.ClickResetAllData)
        vm.onIntent(SettingsIntent.ConfirmResetAllData)
        advanceUntilIdle()
        assertTrue(vm.state.value.feedback is SettingsFeedback.Error)
        assertEquals(0, vm.state.value.storedDrugCount)

        val dbFailRepo = ControllableSettingsRepo(FakeMedicationRepository(initial = listOf(med)))
        dbFailRepo.clearHandler = { throw IllegalStateException("db locked") }
        val dbFailVm = SettingsViewModel(dbFailRepo, FakeAlarmScheduler())
        advanceUntilIdle()
        dbFailVm.onIntent(SettingsIntent.ClickResetAllData)
        dbFailVm.onIntent(SettingsIntent.ConfirmResetAllData)
        advanceUntilIdle()
        assertTrue(dbFailVm.state.value.feedback is SettingsFeedback.Error)
        assertFalse(dbFailVm.state.value.isResetting)
    }

    @Test
    fun privacyPolicyAllowsOnlySafeWebUrlsAndFallsBackToSummarySheet() = runTest(dispatcher) {
        assertTrue(isSafeExternalWebUrl("https://pilllight.example/privacy"))
        assertFalse(isSafeExternalWebUrl("http://pilllight.example:8080/privacy"))
        assertFalse(isSafeExternalWebUrl("javascript:alert(1)"))
        assertFalse(isSafeExternalWebUrl("file:///etc/passwd"))
        assertFalse(isSafeExternalWebUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(isSafeExternalWebUrl("https://"))
        assertFalse(isSafeExternalWebUrl("https://evil.com\\@trusted.com"))
        assertFalse(isSafeExternalWebUrl("https://trusted.com@evil.com"))
        assertFalse(isSafeExternalWebUrl("https://example.com:"))
        assertFalse(isSafeExternalWebUrl("https://example.com:abc"))
        assertFalse(isSafeExternalWebUrl("https://example.com:99999"))
        assertFalse(isSafeExternalWebUrl("https://[evil"))
        assertFalse(isSafeExternalWebUrl("https://a..b"))
        assertFalse(isSafeExternalWebUrl("https://foo%0a.com"))

        val vm = SettingsViewModel(FakeMedicationRepository(), FakeAlarmScheduler())
        advanceUntilIdle()

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(),
                appVersionName = "1.0.0",
                privacyPolicyUrl = "javascript:alert(1)",
            ),
        )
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

    @Test
    fun alarmPreferencesSaveAndPreviewSoundAndGuideFullScreenPermission() = runTest(dispatcher) {
        val repo = FakeMedicationRepository()
        val scheduler = FakeAlarmScheduler()
        val previewPlayer = FakeAlarmSoundPreviewPlayer()
        val vm = SettingsViewModel(
            medicationRepository = repo,
            alarmScheduler = scheduler,
            alarmSoundPreviewPlayer = previewPlayer,
            clockProvider = FakeClockProvider(),
        )
        advanceUntilIdle()

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(
                    notificationPermission = NotificationPermissionStatus.Granted,
                    fullScreenIntent = FullScreenIntentPermissionStatus.Denied,
                ),
                appVersionName = "1.0.0",
                privacyPolicyUrl = "",
            ),
        )
        vm.onIntent(SettingsIntent.SelectAlarmMode(AlarmMode.STRONG))
        advanceUntilIdle()

        assertEquals(AlarmMode.STRONG, repo.getAlarmPreferences().mode)
        assertEquals(SettingsSheetState.FullScreenIntentGuide, vm.state.value.sheetState)
        assertEquals(1, scheduler.refreshedForPreferences.size)

        vm.onIntent(SettingsIntent.SelectAlarmRingBehavior(AlarmRingBehavior.ONCE))
        vm.onIntent(SettingsIntent.ClickAlarmSoundRow)
        assertEquals(SettingsSheetState.AlarmSoundPicker, vm.state.value.sheetState)

        val chime = AlarmSound.BuiltIn(BuiltInAlarmSound.CHIME)
        vm.onIntent(SettingsIntent.SelectAlarmSound(chime))
        advanceUntilIdle()
        assertEquals<AlarmSound>(chime, repo.getAlarmPreferences().sound)
        assertEquals(listOf<Pair<AlarmSound, AlarmMode>>(chime to AlarmMode.STRONG), previewPlayer.previews)

        vm.onIntent(SettingsIntent.DismissSheet)
        assertEquals(1, previewPlayer.stopCount)
        advanceUntilIdle()
        assertTrue(scheduler.refreshedForPreferences.size >= 2)

        vm.onIntent(SettingsIntent.SelectAlarmSnoozeMinutes(15))
        advanceUntilIdle()
        assertEquals(15, repo.getAlarmPreferences().snoozeMinutes)
        assertEquals(AlarmRingBehavior.ONCE, repo.getAlarmPreferences().ringBehavior)

        vm.onIntent(SettingsIntent.ToggleAlarmVibrate(false))
        vm.onIntent(SettingsIntent.ToggleStrongBypassSilentMode(false))
        vm.onIntent(SettingsIntent.ToggleShowDrugNamesOnLockScreen(true))
        advanceUntilIdle()
        val updated = repo.getAlarmPreferences()
        assertFalse(updated.vibrateEnabled)
        assertFalse(updated.strongBypassSilentMode)
        assertTrue(updated.showDrugNamesOnLockScreen)
    }

    @Test
    fun openDebugScreenIsBlockedInReleaseAndAllowedInDebug() = runTest(dispatcher) {
        val repo = FakeMedicationRepository()
        val scheduler = FakeAlarmScheduler()
        val vm = SettingsViewModel(repo, scheduler)
        advanceUntilIdle()

        // Default release build blocks debug screen navigation.
        vm.onIntent(SettingsIntent.ClickOpenDebugScreen)
        advanceUntilIdle()
        assertFalse(vm.state.value.isDebugBuild)

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(),
                appVersionName = "1.0.0",
                privacyPolicyUrl = "",
                isDebugBuild = true,
            ),
        )
        assertTrue(vm.state.value.isDebugBuild)
        vm.onIntent(SettingsIntent.ClickOpenDebugScreen)
        assertEquals(SettingsEffect.OpenDebugScreen, vm.effect.first())
    }

    @Test
    fun sectionNavigationAndBackBehaviorAndAttentionPermissionCount() = runTest(dispatcher) {
        val repo = FakeMedicationRepository()
        val scheduler = FakeAlarmScheduler()
        val previewPlayer = FakeAlarmSoundPreviewPlayer()
        val vm = SettingsViewModel(repo, scheduler, previewPlayer)
        advanceUntilIdle()

        assertEquals(SettingsSection.Root, vm.state.value.currentSection)

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(
                    notificationPermission = NotificationPermissionStatus.Denied,
                    exactAlarm = ExactAlarmPermissionStatus.Denied,
                    fullScreenIntent = FullScreenIntentPermissionStatus.NotApplicable,
                    batteryOptimization = BatteryOptimizationStatus.Restricted,
                    cameraPermission = CameraPermissionStatus.NotDetermined,
                ),
                appVersionName = "1.0.0",
                privacyPolicyUrl = "",
            ),
        )
        assertEquals(3, vm.state.value.attentionPermissionCount)

        vm.onIntent(
            SettingsIntent.SyncPlatformEnvironment(
                permissions = DeviceSettingsPermissions(
                    notificationPermission = NotificationPermissionStatus.Granted,
                    exactAlarm = ExactAlarmPermissionStatus.Granted,
                    fullScreenIntent = FullScreenIntentPermissionStatus.Denied,
                    batteryOptimization = BatteryOptimizationStatus.Unrestricted,
                    cameraPermission = CameraPermissionStatus.Denied,
                ),
                appVersionName = "1.0.0",
                privacyPolicyUrl = "",
            ),
        )
        assertEquals(2, vm.state.value.attentionPermissionCount)

        val collectedEffects = mutableListOf<SettingsEffect>()
        val effectJob = launch {
            vm.effect.collect { collectedEffects += it }
        }

        vm.onIntent(SettingsIntent.OpenSection(SettingsSection.Alarm))
        advanceUntilIdle()
        assertEquals(SettingsSection.Alarm, vm.state.value.currentSection)

        vm.onIntent(SettingsIntent.SelectAlarmSound(AlarmSound.BuiltIn(BuiltInAlarmSound.CHIME)))
        advanceUntilIdle()

        // NavigateBack inside 1-depth section returns to Root and stops preview without exiting Settings.
        vm.onIntent(SettingsIntent.NavigateBack)
        advanceUntilIdle()
        assertEquals(SettingsSection.Root, vm.state.value.currentSection)
        assertTrue(previewPlayer.stopCount >= 1)
        assertTrue(collectedEffects.isEmpty())

        // NavigateBack at Root exits Settings.
        vm.onIntent(SettingsIntent.NavigateBack)
        advanceUntilIdle()
        assertEquals(listOf<SettingsEffect>(SettingsEffect.NavigateBack), collectedEffects)
        effectJob.cancel()
    }
}
