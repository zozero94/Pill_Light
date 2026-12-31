package zero.pilllight.shared.di

import kotlinx.coroutines.flow.Flow
import me.tatarka.inject.annotations.Component
import me.tatarka.inject.annotations.Provides
import zero.pilllight.core.model.AlarmAlertLaunch
import zero.pilllight.core.model.AppThemeMode
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.MonthlyCalendarLaunch
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.data.di.DataComponent
import zero.pilllight.data.di.createDataComponent
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.AlarmSoundPreviewPlayer
import zero.pilllight.domain.repository.BagScannerRepository
import zero.pilllight.domain.repository.DebugToolsController
import zero.pilllight.domain.repository.DrugCatalogRepository
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.CompleteAlarmSlotUseCase
import zero.pilllight.domain.usecase.DebugSeedUseCase
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.pilllight.domain.usecase.LoadAlarmTriggerPayloadUseCase
import zero.pilllight.domain.usecase.ResyncUpcomingAlarmsUseCase
import zero.pilllight.domain.usecase.SearchDrugsByChoseongUseCase
import zero.pilllight.domain.usecase.SnoozeAlarmSlotUseCase
import zero.pilllight.feature.alarmalert.AlarmAlertViewModel
import zero.pilllight.feature.camera.CameraViewModel
import zero.pilllight.feature.debug.DebugViewModel
import zero.pilllight.feature.durresult.DurResultViewModel
import zero.pilllight.feature.home.HomeViewModel
import zero.pilllight.feature.home.MonthlyCalendarViewModel
import zero.pilllight.feature.medicinesearch.MedicineSearchViewModel
import zero.pilllight.feature.medicinesearch.SearchPurpose
import zero.pilllight.feature.mybags.BagDetailViewModel
import zero.pilllight.feature.mybags.MyBagsViewModel
import zero.pilllight.feature.onboarding.OnboardingViewModel
import zero.pilllight.feature.settings.SettingsViewModel
import zero.pilllight.shared.bridge.AlarmSchedulerRegistry
import zero.pilllight.shared.bridge.AlarmSoundPreviewRegistry
import zero.pilllight.shared.bridge.DebugInterceptingBagScannerRepository
import zero.pilllight.shared.bridge.DebugToolsRegistry
import zero.pilllight.shared.util.PlatformClockProvider

@Component
abstract class AppComponent(
    val dataComponent: DataComponent,
) {
    @Provides
    fun provideDrugCatalogRepository(): DrugCatalogRepository = dataComponent.drugCatalogRepository

    @Provides
    fun provideMedicationRepository(): MedicationRepository = dataComponent.medicationRepository

    @Provides
    fun provideBagScannerRepository(): BagScannerRepository =
        DebugInterceptingBagScannerRepository(dataComponent.bagScannerRepository)

    @Provides
    fun provideDebugToolsController(): DebugToolsController =
        DebugToolsRegistry.delegatingController()

    @Provides
    fun provideDebugSeedUseCase(
        medicationRepository: MedicationRepository,
        drugCatalogRepository: DrugCatalogRepository,
        alarmScheduler: AlarmScheduler,
        resyncUpcomingAlarmsUseCase: ResyncUpcomingAlarmsUseCase,
    ): DebugSeedUseCase = DebugSeedUseCase(
        medicationRepository = medicationRepository,
        drugCatalogRepository = drugCatalogRepository,
        alarmScheduler = alarmScheduler,
        resyncUpcomingAlarmsUseCase = resyncUpcomingAlarmsUseCase,
    )

    @Provides
    fun provideAlarmScheduler(): AlarmScheduler = AlarmSchedulerRegistry.delegatingScheduler()

    @Provides
    fun provideAlarmSoundPreviewPlayer(): AlarmSoundPreviewPlayer =
        AlarmSoundPreviewRegistry.delegatingPlayer()

    @Provides
    fun provideLoadAlarmTriggerPayloadUseCase(
        medicationRepository: MedicationRepository,
    ): LoadAlarmTriggerPayloadUseCase = LoadAlarmTriggerPayloadUseCase(
        medicationRepository = medicationRepository,
    )

    @Provides
    fun provideCompleteAlarmSlotUseCase(
        medicationRepository: MedicationRepository,
        alarmScheduler: AlarmScheduler,
    ): CompleteAlarmSlotUseCase = CompleteAlarmSlotUseCase(
        medicationRepository = medicationRepository,
        alarmScheduler = alarmScheduler,
    )

    @Provides
    fun provideSnoozeAlarmSlotUseCase(
        medicationRepository: MedicationRepository,
        alarmScheduler: AlarmScheduler,
    ): SnoozeAlarmSlotUseCase = SnoozeAlarmSlotUseCase(
        medicationRepository = medicationRepository,
        alarmScheduler = alarmScheduler,
    )

    @Provides
    fun provideResyncUpcomingAlarmsUseCase(
        medicationRepository: MedicationRepository,
        alarmScheduler: AlarmScheduler,
    ): ResyncUpcomingAlarmsUseCase = ResyncUpcomingAlarmsUseCase(
        medicationRepository = medicationRepository,
        alarmScheduler = alarmScheduler,
    )

    @Provides
    fun provideClockProvider(): ClockProvider = PlatformClockProvider

    @Provides
    fun provideEvaluateDurSignalUseCase(
        drugCatalogRepository: DrugCatalogRepository,
    ): EvaluateDurSignalUseCase = EvaluateDurSignalUseCase(drugCatalogRepository)

    @Provides
    fun provideSearchDrugsByChoseongUseCase(
        drugCatalogRepository: DrugCatalogRepository,
    ): SearchDrugsByChoseongUseCase = SearchDrugsByChoseongUseCase(drugCatalogRepository)

    @Provides
    fun provideOnboardingViewModel(): OnboardingViewModel = OnboardingViewModel()

    @Provides
    fun provideCameraViewModelFactory(): (String?) -> CameraViewModel = { initialErrorMessage ->
        CameraViewModel(initialErrorMessage = initialErrorMessage)
    }

    @Provides
    fun provideHomeViewModel(
        medicationRepository: MedicationRepository,
        alarmScheduler: AlarmScheduler,
        clockProvider: ClockProvider,
        completeAlarmSlotUseCase: CompleteAlarmSlotUseCase,
        resyncUpcomingAlarmsUseCase: ResyncUpcomingAlarmsUseCase,
        evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
    ): HomeViewModel = HomeViewModel(
        medicationRepository = medicationRepository,
        alarmScheduler = alarmScheduler,
        clockProvider = clockProvider,
        completeAlarmSlotUseCase = completeAlarmSlotUseCase,
        resyncUpcomingAlarmsUseCase = resyncUpcomingAlarmsUseCase,
        evaluateDurSignalUseCase = evaluateDurSignalUseCase,
    )

    @Provides
    fun provideMonthlyCalendarViewModelFactory(
        medicationRepository: MedicationRepository,
        clockProvider: ClockProvider,
    ): (MonthlyCalendarLaunch) -> MonthlyCalendarViewModel = { launch ->
        MonthlyCalendarViewModel(
            launch = launch,
            medicationRepository = medicationRepository,
            clockProvider = clockProvider,
        )
    }

    @Provides
    fun provideDurResultViewModel(
        bagScannerRepository: BagScannerRepository,
        medicationRepository: MedicationRepository,
        evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
        alarmScheduler: AlarmScheduler,
        clockProvider: ClockProvider,
    ): DurResultViewModel = DurResultViewModel(
        bagScannerRepository = bagScannerRepository,
        medicationRepository = medicationRepository,
        evaluateDurSignalUseCase = evaluateDurSignalUseCase,
        alarmScheduler = alarmScheduler,
        clockProvider = clockProvider,
    )

    @Provides
    fun provideMedicineSearchViewModelFactory(
        searchDrugsByChoseongUseCase: SearchDrugsByChoseongUseCase,
        medicationRepository: MedicationRepository,
        clockProvider: ClockProvider,
        alarmScheduler: AlarmScheduler,
        drugCatalogRepository: DrugCatalogRepository,
        evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
    ): (Int, SearchPurpose) -> MedicineSearchViewModel = { sessionId, purpose ->
        MedicineSearchViewModel(
            searchDrugsUseCase = searchDrugsByChoseongUseCase,
            medicationRepository = medicationRepository,
            clockProvider = clockProvider,
            alarmScheduler = alarmScheduler,
            drugCatalogRepository = drugCatalogRepository,
            purpose = purpose,
            initialSessionId = sessionId,
            evaluateDurSignalUseCase = evaluateDurSignalUseCase,
        )
    }

    @Provides
    fun provideMyBagsViewModel(
        medicationRepository: MedicationRepository,
        evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
        clockProvider: ClockProvider,
        alarmScheduler: AlarmScheduler,
    ): MyBagsViewModel = MyBagsViewModel(
        medicationRepository = medicationRepository,
        evaluateDurSignalUseCase = evaluateDurSignalUseCase,
        clockProvider = clockProvider,
        alarmScheduler = alarmScheduler,
    )

    @Provides
    fun provideBagDetailViewModelFactory(
        medicationRepository: MedicationRepository,
        evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
        clockProvider: ClockProvider,
        alarmScheduler: AlarmScheduler,
    ): (BagDetailTarget) -> BagDetailViewModel = { target ->
        BagDetailViewModel(
            target = target,
            medicationRepository = medicationRepository,
            evaluateDurSignalUseCase = evaluateDurSignalUseCase,
            clockProvider = clockProvider,
            alarmScheduler = alarmScheduler,
        )
    }

    @Provides
    fun provideSettingsViewModel(
        medicationRepository: MedicationRepository,
        alarmScheduler: AlarmScheduler,
        alarmSoundPreviewPlayer: AlarmSoundPreviewPlayer,
        clockProvider: ClockProvider,
    ): SettingsViewModel = SettingsViewModel(
        medicationRepository = medicationRepository,
        alarmScheduler = alarmScheduler,
        alarmSoundPreviewPlayer = alarmSoundPreviewPlayer,
        clockProvider = clockProvider,
    )

    @Provides
    fun provideDebugViewModel(
        medicationRepository: MedicationRepository,
        alarmScheduler: AlarmScheduler,
        alarmSoundPreviewPlayer: AlarmSoundPreviewPlayer,
        debugToolsController: DebugToolsController,
        debugSeedUseCase: DebugSeedUseCase,
        resyncUpcomingAlarmsUseCase: ResyncUpcomingAlarmsUseCase,
        clockProvider: ClockProvider,
    ): DebugViewModel = DebugViewModel(
        medicationRepository = medicationRepository,
        alarmScheduler = alarmScheduler,
        alarmSoundPreviewPlayer = alarmSoundPreviewPlayer,
        debugToolsController = debugToolsController,
        debugSeedUseCase = debugSeedUseCase,
        resyncUpcomingAlarmsUseCase = resyncUpcomingAlarmsUseCase,
        clockProvider = clockProvider,
    )

    @Provides
    fun provideAlarmAlertViewModelFactory(
        medicationRepository: MedicationRepository,
        alarmScheduler: AlarmScheduler,
        completeAlarmSlotUseCase: CompleteAlarmSlotUseCase,
        snoozeAlarmSlotUseCase: SnoozeAlarmSlotUseCase,
        clockProvider: ClockProvider,
    ): (AlarmAlertLaunch) -> AlarmAlertViewModel = { launch ->
        AlarmAlertViewModel(
            initialLaunch = launch,
            medicationRepository = medicationRepository,
            alarmScheduler = alarmScheduler,
            completeAlarmSlotUseCase = completeAlarmSlotUseCase,
            snoozeAlarmSlotUseCase = snoozeAlarmSlotUseCase,
            clockProvider = clockProvider,
        )
    }

    fun observeThemeMode(): Flow<AppThemeMode> = dataComponent.medicationRepository.observeThemeMode()

    abstract val onboardingViewModelFactory: () -> OnboardingViewModel
    abstract val homeViewModelFactory: () -> HomeViewModel
    abstract val monthlyCalendarViewModelFactory: (MonthlyCalendarLaunch) -> MonthlyCalendarViewModel
    abstract val myBagsViewModelFactory: () -> MyBagsViewModel
    abstract val bagDetailViewModelFactory: (BagDetailTarget) -> BagDetailViewModel
    abstract val cameraViewModelFactory: (String?) -> CameraViewModel
    abstract val durResultViewModelFactory: () -> DurResultViewModel
    abstract val medicineSearchViewModelFactory: (Int, SearchPurpose) -> MedicineSearchViewModel
    abstract val settingsViewModelFactory: () -> SettingsViewModel
    abstract val debugViewModelFactory: () -> DebugViewModel
    abstract val alarmAlertViewModelFactory: (AlarmAlertLaunch) -> AlarmAlertViewModel
    abstract val loadAlarmTriggerPayloadUseCase: LoadAlarmTriggerPayloadUseCase
    abstract val completeAlarmSlotUseCase: CompleteAlarmSlotUseCase
    abstract val snoozeAlarmSlotUseCase: SnoozeAlarmSlotUseCase
    abstract val resyncUpcomingAlarmsUseCase: ResyncUpcomingAlarmsUseCase
    abstract val clockProvider: ClockProvider
}

expect fun createAppComponent(
    dataComponent: DataComponent = createDataComponent(),
): AppComponent
