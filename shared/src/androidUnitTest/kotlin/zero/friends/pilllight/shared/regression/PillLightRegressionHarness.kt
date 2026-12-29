package zero.friends.pilllight.shared.regression

import androidx.room.Room
import kotlinx.coroutines.Dispatchers
import kotlin.time.Duration
import kotlinx.coroutines.test.TestDispatcher
import org.robolectric.RuntimeEnvironment
import zero.friends.pilllight.core.model.AlarmAlertLaunch
import zero.friends.pilllight.core.model.BagDetailTarget
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochDay
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.core.model.MonthlyCalendarLaunch
import zero.friends.pilllight.core.model.ScannedPrescription
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.testing.FakeAlarmScheduler
import zero.friends.pilllight.core.testing.FakeBagScannerRepository
import zero.friends.pilllight.core.testing.FakeDrugCatalogRepository
import zero.friends.pilllight.data.RoomMedicationRepository
import zero.friends.pilllight.data.source.MIGRATION_3_4
import zero.friends.pilllight.data.source.MIGRATION_4_5
import zero.friends.pilllight.data.source.MIGRATION_5_6
import zero.friends.pilllight.data.source.MIGRATION_6_7
import zero.friends.pilllight.data.source.PillLightDatabase
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.usecase.CompleteAlarmSlotUseCase
import zero.friends.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.friends.pilllight.domain.usecase.LoadAlarmTriggerPayloadUseCase
import zero.friends.pilllight.domain.usecase.ResyncUpcomingAlarmsUseCase
import zero.friends.pilllight.domain.usecase.SearchDrugsByChoseongUseCase
import zero.friends.pilllight.domain.usecase.SnoozeAlarmSlotUseCase
import zero.friends.pilllight.feature.alarmalert.AlarmAlertViewModel
import zero.friends.pilllight.feature.durresult.DurResultViewModel
import zero.friends.pilllight.feature.home.HomeViewModel
import zero.friends.pilllight.feature.home.MonthlyCalendarViewModel
import zero.friends.pilllight.feature.medicinesearch.MedicineSearchViewModel
import zero.friends.pilllight.feature.medicinesearch.SearchPurpose
import zero.friends.pilllight.feature.mybags.BagDetailViewModel
import zero.friends.pilllight.feature.mybags.MyBagsViewModel
import zero.friends.pilllight.feature.settings.SettingsViewModel

/**
 * Controllable clock shared across all ViewModels in a full-flow regression test.
 */
class MutableClockProvider(
    var epochMinutes: EpochMinute,
    var hour: Int,
    var minute: Int,
) : ClockProvider {
    override fun nowEpochMinutes(): EpochMinute = epochMinutes
    override fun currentHourMinute(): Pair<Int, Int> = hour to minute

    fun setLocalTime(dayStartUtcMinute: EpochMinute, hour: Int, minute: Int) {
        this.hour = hour
        this.minute = minute
        this.epochMinutes = EpochMinute(dayStartUtcMinute.value + hour * 60L + minute)
    }
}

/**
 * Reusable headless full-flow regression harness wired to a real in-memory SQLite
 * [PillLightDatabase] + [RoomMedicationRepository] (no emulator, no FakeMedicationRepository).
 */
class PillLightRegressionHarness(
    private val dispatcher: TestDispatcher,
    val clock: MutableClockProvider,
    val drugs: List<DrugSummary> = emptyList(),
    val contraindications: Set<Pair<IngredientCode, IngredientCode>> = emptySet(),
    val parsedPrescription: ScannedPrescription = ScannedPrescription(drugs = drugs, dailyCount = 3, totalDays = 3),
    val catalogOverride: DrugCatalogRepository? = null,
) : AutoCloseable {

    val database: PillLightDatabase = Room.inMemoryDatabaseBuilder(
        RuntimeEnvironment.getApplication(),
        PillLightDatabase::class.java,
    )
        .allowMainThreadQueries()
        .setQueryExecutor { command -> command.run() }
        .setTransactionExecutor { command -> command.run() }
        .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
        .build()

    val medicationRepository = RoomMedicationRepository(database.medicationDao())
    val alarmScheduler = FakeAlarmScheduler()
    val drugCatalogRepository: DrugCatalogRepository = catalogOverride
        ?: FakeDrugCatalogRepository(drugs = drugs, contraindications = contraindications)
    val bagScannerRepository = FakeBagScannerRepository(nextResult = parsedPrescription)
    val evaluateDurSignalUseCase = EvaluateDurSignalUseCase(drugCatalogRepository)
    val searchDrugsUseCase = SearchDrugsByChoseongUseCase(drugCatalogRepository)
    val completeAlarmSlotUseCase = CompleteAlarmSlotUseCase(medicationRepository, alarmScheduler)
    val snoozeAlarmSlotUseCase = SnoozeAlarmSlotUseCase(medicationRepository, alarmScheduler)
    val loadAlarmTriggerPayloadUseCase = LoadAlarmTriggerPayloadUseCase(medicationRepository)
    val resyncUpcomingAlarmsUseCase = ResyncUpcomingAlarmsUseCase(medicationRepository, alarmScheduler)

    fun createDurResultVm(): DurResultViewModel = DurResultViewModel(
        bagScannerRepository = bagScannerRepository,
        medicationRepository = medicationRepository,
        evaluateDurSignalUseCase = evaluateDurSignalUseCase,
        alarmScheduler = alarmScheduler,
        clockProvider = clock,
    )

    fun createHomeVm(): HomeViewModel = HomeViewModel(
        medicationRepository = medicationRepository,
        alarmScheduler = alarmScheduler,
        clockProvider = clock,
        drugCatalogRepository = drugCatalogRepository,
        calendarDispatcher = dispatcher,
        completeAlarmSlotUseCase = completeAlarmSlotUseCase,
    )

    fun createAlarmAlertVm(launch: AlarmAlertLaunch): AlarmAlertViewModel = AlarmAlertViewModel(
        initialLaunch = launch,
        medicationRepository = medicationRepository,
        alarmScheduler = alarmScheduler,
        completeAlarmSlotUseCase = completeAlarmSlotUseCase,
        snoozeAlarmSlotUseCase = snoozeAlarmSlotUseCase,
        clockProvider = clock,
        completionCloseDelay = Duration.ZERO,
        snoozeCloseDelay = Duration.ZERO,
    )

    fun createMonthlyCalendarVm(initialEpochDay: EpochDay? = null): MonthlyCalendarViewModel =
        MonthlyCalendarViewModel(
            launch = MonthlyCalendarLaunch(initialEpochDay = initialEpochDay),
            medicationRepository = medicationRepository,
            clockProvider = clock,
            calendarDispatcher = dispatcher,
        )

    fun createMyBagsVm(): MyBagsViewModel = MyBagsViewModel(
        medicationRepository = medicationRepository,
        evaluateDurSignalUseCase = evaluateDurSignalUseCase,
        clockProvider = clock,
        alarmScheduler = alarmScheduler,
        durDispatcher = dispatcher,
    )

    fun createBagDetailVm(target: BagDetailTarget): BagDetailViewModel = BagDetailViewModel(
        target = target,
        medicationRepository = medicationRepository,
        evaluateDurSignalUseCase = evaluateDurSignalUseCase,
        clockProvider = clock,
        alarmScheduler = alarmScheduler,
        durDispatcher = dispatcher,
    )

    fun createMedicineSearchVm(
        purpose: SearchPurpose = SearchPurpose.AddMedication(),
        sessionId: Int = 0,
    ): MedicineSearchViewModel = MedicineSearchViewModel(
        searchDrugsUseCase = searchDrugsUseCase,
        medicationRepository = medicationRepository,
        clockProvider = clock,
        alarmScheduler = alarmScheduler,
        drugCatalogRepository = drugCatalogRepository,
        purpose = purpose,
        initialSessionId = sessionId,
    )

    fun createSettingsVm(): SettingsViewModel = SettingsViewModel(
        medicationRepository = medicationRepository,
        alarmScheduler = alarmScheduler,
    )

    override fun close() {
        database.close()
    }
}
