package zero.pilllight.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.AddDrugToBagOutcome
import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.AlarmPreferences
import zero.pilllight.core.model.AlarmRingBehavior
import zero.pilllight.core.model.AlarmSound
import zero.pilllight.core.model.AppThemeMode
import zero.pilllight.core.model.BuiltInAlarmSound
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.RemoveDrugFromBagOutcome
import zero.pilllight.core.model.RestoreBagSchedule
import zero.pilllight.core.model.ScheduleDuration
import zero.pilllight.core.model.UtcOffsetMinutes
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.data.local.RoomDrugCatalogLocalDataSource
import zero.pilllight.data.remote.BagScannerRemoteDataSource
import zero.pilllight.data.remote.DrugCatalogRemoteDataSource
import zero.pilllight.data.remote.RemoteBagParseResult
import zero.pilllight.data.remote.RemoteContraindicationRule
import zero.pilllight.data.remote.RemoteDrugEnrichResult
import zero.pilllight.data.source.MIGRATION_3_4
import zero.pilllight.data.source.MIGRATION_4_5
import zero.pilllight.data.source.MIGRATION_5_6
import zero.pilllight.data.source.MIGRATION_6_7
import zero.pilllight.data.source.MIGRATION_7_8
import zero.pilllight.data.source.PillLightDatabase
import zero.pilllight.data.source.dao.DurRuleDao
import zero.pilllight.data.source.entity.DurContraindicationRuleEntity
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * Real SQLite regression tests (via Robolectric's native host SQLite engine) for [PillLightDatabase],
 * [zero.pilllight.data.source.dao.MedicationDao] SQL queries, @Transaction atomicity,
 * and schema migrations. Zero emulator required.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RealSqliteMedicationDaoTest {

    private lateinit var db: PillLightDatabase
    private lateinit var repo: RoomMedicationRepository

    private val kstOffset = UtcOffsetMinutes(540)
    // 2026-12-27 00:00 KST = 2026-12-26 15:00 UTC
    private val kstDayStart = EpochMinute(20_813L * 1.days.inWholeMinutes + 15.hours.inWholeMinutes)

    @BeforeTest
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, PillLightDatabase::class.java)
            .allowMainThreadQueries()
            .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
            .build()
        repo = RoomMedicationRepository(db.medicationDao())
    }

    @AfterTest
    fun tearDown() {
        if (::db.isInitialized) db.close()
    }

    @Test
    fun registerScheduleAndTakeSlotShiftsCloseAlarmAtomically() = runTest {
        val lunch = kstDayStart + 12.hours + 30.minutes
        val dinner = kstDayStart + 18.hours + 30.minutes
        val tomorrowMorning = kstDayStart + 1.days + 8.hours

        val coldMed = ActiveMedication(
            id = MedicationId("cold-0"),
            prescriptionId = PrescriptionId("rx-cold"),
            drug = DrugSummary(ItemSeq("100"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화"),
            schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 2, totalDoses = 2, nextAlarmAt = lunch),
            cardGroupId = CardGroupId("grp-cold"),
            bagTitle = "감기약 봉투",
        )
        val vitMed = ActiveMedication(
            id = MedicationId("vit-0"),
            prescriptionId = PrescriptionId("rx-vit"),
            drug = DrugSummary(ItemSeq("200"), "비타민D", IngredientCode("C2"), "비타민D", "영양제", "보조"),
            schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 2, totalDoses = 2, nextAlarmAt = lunch),
            cardGroupId = CardGroupId("grp-vit"),
            bagTitle = "영양제",
        )

        repo.registerPrescriptionSchedule(listOf(coldMed), listOf(lunch, dinner))
        repo.registerPrescriptionSchedule(listOf(vitMed), listOf(lunch, tomorrowMorning))

        assertEquals(lunch, repo.getFirstPendingSlotMinute())

        // Take lunch late at 15:00 -> shifts rx-cold dinner (18:30 -> 20:00, min 5h gap) AND rx-vit tomorrowMorning (08:00 -> 09:00, min 18h gap)
        val takenAt = kstDayStart + 15.hours
        val outcome = repo.takeTimelineSlot(scheduledAt = lunch, takenAt = takenAt)

        assertEquals(
            mapOf(
                PrescriptionId("rx-cold") to (kstDayStart + 20.hours),
                PrescriptionId("rx-vit") to (kstDayStart + 1.days + 9.hours),
            ),
            outcome.shiftedAlarms,
        )
        assertEquals(2, outcome.takenScheduleCount)
        assertEquals(kstDayStart + 20.hours, repo.getFirstPendingSlotMinute())

        val persisted = repo.getActiveMedications().associateBy { it.id }
        assertEquals(1, persisted[MedicationId("cold-0")]?.scheduledOrNull?.remainingDoses)
        assertEquals(kstDayStart + 20.hours, persisted[MedicationId("cold-0")]?.scheduledOrNull?.nextAlarmAt)
        assertEquals(1, persisted[MedicationId("vit-0")]?.scheduledOrNull?.remainingDoses)
        assertEquals(kstDayStart + 1.days + 9.hours, persisted[MedicationId("vit-0")]?.scheduledOrNull?.nextAlarmAt)
    }

    @Test
    fun mergeCardGroupsUsesKstMealBucketsExcludesCompletedAndAssignsDistinctGroupId() = runTest {
        val lunch = kstDayStart + 12.hours + 30.minutes
        val dinner = kstDayStart + 18.hours + 30.minutes
        val past = kstDayStart - 1.days + 8.hours

        val doneMed = ActiveMedication(
            id = MedicationId("done-0"),
            prescriptionId = PrescriptionId("rx-done"),
            drug = DrugSummary(ItemSeq("1"), "완료약"),
            schedule = DosageSchedule.Scheduled(1, 0, 1, past),
            cardGroupId = CardGroupId("grp-a"),
            completedAt = past,
        )
        val medA = ActiveMedication(
            id = MedicationId("a-0"),
            prescriptionId = PrescriptionId("rx-a"),
            drug = DrugSummary(ItemSeq("2"), "약A"),
            schedule = DosageSchedule.Scheduled(2, 2, 2, lunch),
            cardGroupId = CardGroupId("grp-a"),
        )
        val medB = ActiveMedication(
            id = MedicationId("b-0"),
            prescriptionId = PrescriptionId("rx-b"),
            drug = DrugSummary(ItemSeq("3"), "약B"),
            schedule = DosageSchedule.Scheduled(2, 2, 2, lunch + 20.minutes),
            cardGroupId = CardGroupId("grp-b"),
        )

        repo.registerPrescriptionSchedule(listOf(doneMed), listOf(past))
        repo.registerPrescriptionSchedule(listOf(medA), listOf(lunch, dinner))
        repo.registerPrescriptionSchedule(listOf(medB), listOf(lunch + 20.minutes, dinner + 20.minutes))

        repo.mergeCardGroups(
            sourceGroupId = CardGroupId("grp-b"),
            targetGroupId = CardGroupId("grp-a"),
            localUtcOffset = kstOffset,
        )

        val all = repo.getActiveMedications().associateBy { it.id }
        val mergedGroupA = all[MedicationId("a-0")]!!.cardGroupId
        val mergedGroupB = all[MedicationId("b-0")]!!.cardGroupId
        assertEquals(mergedGroupA, mergedGroupB)
        assertTrue(mergedGroupA.value.startsWith("grp-"))
        // Completed prescription must stay isolated on its old group id
        assertEquals(CardGroupId("grp-a"), all[MedicationId("done-0")]?.cardGroupId)

        // KST lunch and dinner slots must remain TWO distinct buckets (not collapsed into one UTC bucket)
        val upcomingSlots = repo.getUpcomingPendingAlarmMinutes(kstDayStart)
        assertEquals(2, upcomingSlots.size)
        assertEquals(lunch, upcomingSlots[0])
        assertEquals(dinner, upcomingSlots[1])
    }

    @Test
    fun addDrugToCardGroupAtomicPreventsDuplicatesRejectsCompletedAndInheritsSchedule() = runTest {
        val slot = kstDayStart + 8.hours
        val base = ActiveMedication(
            id = MedicationId("base-0"),
            prescriptionId = PrescriptionId("rx-base"),
            drug = DrugSummary(ItemSeq("10"), "Tylenol"),
            schedule = DosageSchedule.Scheduled(2, 4, 4, slot),
            cardGroupId = CardGroupId("grp-live"),
            mealRelation = "식전 30분",
        )
        val completed = ActiveMedication(
            id = MedicationId("done-0"),
            prescriptionId = PrescriptionId("rx-done"),
            drug = DrugSummary(ItemSeq("11"), "완료약"),
            schedule = DosageSchedule.Scheduled(1, 0, 1, slot),
            cardGroupId = CardGroupId("grp-done"),
            completedAt = slot,
        )
        repo.registerPrescriptionSchedule(listOf(base), listOf(slot, slot + 10.hours), mealRelation = "식전 30분")
        repo.registerPrescriptionSchedule(listOf(completed), listOf(slot))

        assertEquals(
            AddDrugToBagOutcome.BagNotFound,
            repo.addDrugToCardGroup(CardGroupId(" "), DrugSummary(ItemSeq("20"), "신규약")),
        )
        assertEquals(
            AddDrugToBagOutcome.BagNotFound,
            repo.addDrugToCardGroup(CardGroupId("grp-done"), DrugSummary(ItemSeq("20"), "신규약")),
        )
        assertEquals(
            AddDrugToBagOutcome.AlreadyExists,
            repo.addDrugToCardGroup(CardGroupId("grp-live"), DrugSummary(ItemSeq("999"), "  tylenol ")),
        )
        assertEquals(
            AddDrugToBagOutcome.Added,
            repo.addDrugToCardGroup(CardGroupId("grp-live"), DrugSummary(ItemSeq("20"), "위장약")),
        )

        val liveMeds = repo.getActiveMedications().filter { it.cardGroupId == CardGroupId("grp-live") }
        assertEquals(2, liveMeds.size)
        val added = liveMeds.first { it.drug.itemSeq == ItemSeq("20") }
        assertEquals("식전 30분", added.mealRelation)
        assertEquals(4, added.scheduledOrNull?.totalDoses)
    }

    @Test
    fun calendarDateRangeQueryCompleteAndPermanentDeleteWorkAgainstRealSqlite() = runTest {
        val day1 = kstDayStart + 8.hours
        val day2 = kstDayStart + 1.days + 8.hours
        val med = ActiveMedication(
            id = MedicationId("cal-0"),
            prescriptionId = PrescriptionId("rx-cal"),
            drug = DrugSummary(ItemSeq("30"), "혈압약"),
            schedule = DosageSchedule.Scheduled(1, 2, 2, day1),
            cardGroupId = CardGroupId("grp-cal"),
        )
        repo.registerPrescriptionSchedule(listOf(med), listOf(day1, day2))

        val day1Only = repo.loadTimelineSlotsInRange(kstDayStart, kstDayStart + 1.days)
        assertEquals(1, day1Only.size)
        assertEquals(day1, day1Only.single().scheduledAt)

        val bothDays = repo.loadTimelineSlotsInRange(kstDayStart, kstDayStart + 2.days)
        assertEquals(2, bothDays.size)

        repo.completeCardGroup(CardGroupId("grp-cal"), completedAt = day1 + 1.hours)
        assertNull(repo.getFirstPendingSlotMinute())

        repo.deleteBagTargetPermanently(BagDetailTarget.CompletedBag(PrescriptionId("rx-cal")))
        assertTrue(repo.getActiveMedications().isEmpty())
        assertTrue(repo.loadTimelineSlotsInRange(kstDayStart, kstDayStart + 2.days).isEmpty())
    }

    @Test
    fun restoreCompletedBagUsesRandomIdsPreservesTakenHistoryAndSyncsDenominators() = runTest {
        val slot1 = kstDayStart + 8.hours
        val slot2 = kstDayStart + 12.hours + 30.minutes
        val slot3 = kstDayStart + 18.hours + 30.minutes
        val med = ActiveMedication(
            id = MedicationId("rx-hist-0"),
            prescriptionId = PrescriptionId("rx-hist"),
            drug = DrugSummary(ItemSeq("55"), "항생제"),
            schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 3, totalDoses = 3, nextAlarmAt = slot1),
            cardGroupId = CardGroupId("grp-hist"),
        )
        repo.registerPrescriptionSchedule(listOf(med), listOf(slot1, slot2, slot3))

        // Take 1st dose -> complete
        repo.takeTimelineSlot(slot1, slot1 + 5.minutes)
        assertEquals(1, repo.countTakenSchedules(PrescriptionId("rx-hist")))
        repo.completeCardGroup(CardGroupId("grp-hist"), completedAt = slot1 + 1.hours)

        // Simulate app restart with a fresh repository instance on the same SQLite DB
        val restartedRepo = RoomMedicationRepository(db.medicationDao())
        restartedRepo.restoreCompletedBag(
            prescriptionId = PrescriptionId("rx-hist"),
            schedule = RestoreBagSchedule.Scheduled(
                alarmEpochMinutes = listOf(slot2, slot3),
                dailyCount = 3,
                totalDoses = 3,
                startingDoseNumber = 2,
                mealRelation = "식후 30분",
            ),
        )
        // Take restored slot2 early, then simulate another restart and restore at exact same minute/doseNumber
        restartedRepo.takeTimelineSlot(slot2, slot2 - 10.minutes)
        assertEquals(2, restartedRepo.countTakenSchedules(PrescriptionId("rx-hist")))
        val afterFirstRestoreGroup = restartedRepo.getActiveMedications().single().effectiveCardGroupId
        restartedRepo.completeCardGroup(afterFirstRestoreGroup, completedAt = slot2)
        assertTrue(restartedRepo.getActiveMedications().single().isCompleted)

        val secondRestartRepo = RoomMedicationRepository(db.medicationDao())
        secondRestartRepo.restoreCompletedBag(
            prescriptionId = PrescriptionId("rx-hist"),
            schedule = RestoreBagSchedule.Scheduled(
                alarmEpochMinutes = listOf(slot2, slot3),
                dailyCount = 3,
                totalDoses = 4,
                startingDoseNumber = 2,
                mealRelation = "식후 30분",
            ),
        )
        // Existing TAKEN row at slot2 must NOT be overwritten by REPLACE PK collision
        assertEquals(2, secondRestartRepo.countTakenSchedules(PrescriptionId("rx-hist")))

        // Complete again and do full-cycle restore (startingDoseNumber = 4, totalDoses = 6) -> syncs TAKEN denominators
        secondRestartRepo.takeTimelineSlot(slot3, slot3 + 1.minutes)
        assertEquals(3, secondRestartRepo.countTakenSchedules(PrescriptionId("rx-hist")))
        val afterSecondRestoreGroup = secondRestartRepo.getActiveMedications().single().effectiveCardGroupId
        secondRestartRepo.completeCardGroup(afterSecondRestoreGroup, completedAt = slot3 + 10.minutes)
        assertTrue(secondRestartRepo.getActiveMedications().single().isCompleted)
        val next1 = kstDayStart + 1.days + 8.hours
        val next2 = kstDayStart + 1.days + 12.hours + 30.minutes
        val next3 = kstDayStart + 1.days + 18.hours + 30.minutes
        secondRestartRepo.restoreCompletedBag(
            prescriptionId = PrescriptionId("rx-hist"),
            schedule = RestoreBagSchedule.Scheduled(
                alarmEpochMinutes = listOf(next1, next2, next3),
                dailyCount = 3,
                totalDoses = 6,
                startingDoseNumber = 4,
                mealRelation = "식후 30분",
            ),
        )
        val takenRows = db.medicationDao().getTakenSchedulesForPrescriptions(listOf("rx-hist"))
        assertEquals(3, takenRows.size)
        assertTrue(takenRows.all { it.totalDoses == 6 })
    }

    @Test
    fun migration3To4PreservesExistingRowsAndAddsDefaultScheduleSpecJson() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val tempFile = File.createTempFile("pilllight_mig_3_4_", ".db", context.cacheDir)
        try {
            // Seed exact v3 schema from data/schemas/zero.pilllight.data.source.PillLightDatabase/3.json
            SQLiteDatabase.openOrCreateDatabase(tempFile, null).use { rawDb ->
                rawDb.execSQL(
                    "CREATE TABLE IF NOT EXISTS `active_medication` (`id` TEXT NOT NULL, `itemSeq` TEXT NOT NULL, `name` TEXT NOT NULL, `ingredientCode` TEXT NOT NULL, `ingredientName` TEXT NOT NULL, `efficacyGroup` TEXT NOT NULL, `oneLineEfficacy` TEXT NOT NULL, `cautionTag` TEXT, `isExtendedRelease` INTEGER NOT NULL, `pillImageUrl` TEXT, `catalogRevision` TEXT, `drugClass` TEXT NOT NULL, `remainingDoses` INTEGER NOT NULL, `totalDoses` INTEGER NOT NULL, `dailyCount` INTEGER NOT NULL, `nextAlarmEpochMinute` INTEGER NOT NULL, `syncedAtEpochMinute` INTEGER NOT NULL, `prescriptionId` TEXT NOT NULL, `mealRelation` TEXT NOT NULL, `bagTitle` TEXT NOT NULL, `cardGroupId` TEXT NOT NULL, `folderId` TEXT, `originalFolderId` TEXT, `sortOrder` INTEGER NOT NULL, `alarmEnabled` INTEGER NOT NULL, `lastTakenAtEpochMinute` INTEGER, `completedAtEpochMinute` INTEGER, PRIMARY KEY(`id`))",
                )
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_nextAlarmEpochMinute` ON `active_medication` (`nextAlarmEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_prescriptionId` ON `active_medication` (`prescriptionId`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_cardGroupId` ON `active_medication` (`cardGroupId`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_folderId` ON `active_medication` (`folderId`)")
                rawDb.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dose_schedule` (`id` TEXT NOT NULL, `prescriptionId` TEXT NOT NULL, `doseNumber` INTEGER NOT NULL, `totalDoses` INTEGER NOT NULL, `dailyCount` INTEGER NOT NULL, `mealRelation` TEXT NOT NULL, `scheduledEpochMinute` INTEGER NOT NULL, `status` TEXT NOT NULL, `takenAtEpochMinute` INTEGER, PRIMARY KEY(`id`))",
                )
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_scheduledEpochMinute` ON `dose_schedule` (`scheduledEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_status_scheduledEpochMinute` ON `dose_schedule` (`status`, `scheduledEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_prescriptionId_status_scheduledEpochMinute` ON `dose_schedule` (`prescriptionId`, `status`, `scheduledEpochMinute`)")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS `app_meta` (`key` TEXT NOT NULL, `streakDays` INTEGER NOT NULL, PRIMARY KEY(`key`))")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS `bag_folder` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAtEpochMinute` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
                rawDb.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, 'd8c2e4ca7e89e31ae934e5064c44022a')")
                rawDb.execSQL(
                    "INSERT INTO active_medication (id, itemSeq, name, ingredientCode, ingredientName, efficacyGroup, oneLineEfficacy, cautionTag, isExtendedRelease, pillImageUrl, catalogRevision, drugClass, remainingDoses, totalDoses, dailyCount, nextAlarmEpochMinute, syncedAtEpochMinute, prescriptionId, mealRelation, bagTitle, cardGroupId, folderId, originalFolderId, sortOrder, alarmEnabled, lastTakenAtEpochMinute, completedAtEpochMinute) " +
                        "VALUES ('m1', '202100001', '타이레놀정', 'INGR_1', '아세트아미노펜', '해열진통', '두통 완화', NULL, 0, NULL, 'v1', '일반의약품', 3, 9, 3, 1000, 900, 'rx1', '식후 30분', '감기 봉투', 'grp1', NULL, NULL, 0, 1, NULL, NULL)",
                )
                rawDb.version = 3
            }

            // Reopen with Room v6 + MIGRATION_3_4 -> MIGRATION_4_5 -> MIGRATION_5_6 (validates full schema hash + preserved row)
            val migratedDb = Room.databaseBuilder(context, PillLightDatabase::class.java, tempFile.absolutePath)
                .allowMainThreadQueries()
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                .build()
            try {
                val migratedRepo = RoomMedicationRepository(migratedDb.medicationDao())
                val rows = migratedRepo.getActiveMedications()
                assertEquals(1, rows.size)
                assertEquals(MedicationId("m1"), rows.single().id)
                assertEquals("타이레놀정", rows.single().drug.name)
                assertNull(rows.single().customScheduleSpec)
                assertEquals(AppThemeMode.SYSTEM, migratedRepo.getThemeMode())
            } finally {
                migratedDb.close()
            }
        } finally {
            tempFile.delete()
            File("${tempFile.absolutePath}-wal").delete()
            File("${tempFile.absolutePath}-shm").delete()
        }
    }

    @Test
    fun migration4To5PreservesStreakAndAddsDefaultThemeMode() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val tempFile = File.createTempFile("pilllight_mig_4_5_", ".db", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(tempFile, null).use { rawDb ->
                rawDb.execSQL(
                    "CREATE TABLE IF NOT EXISTS `active_medication` (`id` TEXT NOT NULL, `itemSeq` TEXT NOT NULL, `name` TEXT NOT NULL, `ingredientCode` TEXT NOT NULL, `ingredientName` TEXT NOT NULL, `efficacyGroup` TEXT NOT NULL, `oneLineEfficacy` TEXT NOT NULL, `cautionTag` TEXT, `isExtendedRelease` INTEGER NOT NULL, `pillImageUrl` TEXT, `catalogRevision` TEXT, `drugClass` TEXT NOT NULL, `remainingDoses` INTEGER NOT NULL, `totalDoses` INTEGER NOT NULL, `dailyCount` INTEGER NOT NULL, `nextAlarmEpochMinute` INTEGER NOT NULL, `syncedAtEpochMinute` INTEGER NOT NULL, `prescriptionId` TEXT NOT NULL, `mealRelation` TEXT NOT NULL, `bagTitle` TEXT NOT NULL, `cardGroupId` TEXT NOT NULL, `folderId` TEXT, `originalFolderId` TEXT, `sortOrder` INTEGER NOT NULL, `alarmEnabled` INTEGER NOT NULL, `lastTakenAtEpochMinute` INTEGER, `completedAtEpochMinute` INTEGER, `scheduleSpecJson` TEXT NOT NULL, PRIMARY KEY(`id`))",
                )
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_nextAlarmEpochMinute` ON `active_medication` (`nextAlarmEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_prescriptionId` ON `active_medication` (`prescriptionId`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_cardGroupId` ON `active_medication` (`cardGroupId`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_folderId` ON `active_medication` (`folderId`)")
                rawDb.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dose_schedule` (`id` TEXT NOT NULL, `prescriptionId` TEXT NOT NULL, `doseNumber` INTEGER NOT NULL, `totalDoses` INTEGER NOT NULL, `dailyCount` INTEGER NOT NULL, `mealRelation` TEXT NOT NULL, `scheduledEpochMinute` INTEGER NOT NULL, `status` TEXT NOT NULL, `takenAtEpochMinute` INTEGER, PRIMARY KEY(`id`))",
                )
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_scheduledEpochMinute` ON `dose_schedule` (`scheduledEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_status_scheduledEpochMinute` ON `dose_schedule` (`status`, `scheduledEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_prescriptionId_status_scheduledEpochMinute` ON `dose_schedule` (`prescriptionId`, `status`, `scheduledEpochMinute`)")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS `app_meta` (`key` TEXT NOT NULL, `streakDays` INTEGER NOT NULL, PRIMARY KEY(`key`))")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS `bag_folder` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAtEpochMinute` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
                rawDb.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '62618260f9805b171f92128d3c245b80')")
                rawDb.execSQL("INSERT INTO app_meta (`key`, streakDays) VALUES ('singleton', 7)")
                rawDb.version = 4
            }

            val migratedDb = Room.databaseBuilder(context, PillLightDatabase::class.java, tempFile.absolutePath)
                .allowMainThreadQueries()
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                .build()
            try {
                val migratedRepo = RoomMedicationRepository(migratedDb.medicationDao())
                assertEquals(7, migratedRepo.getStreakDays())
                assertEquals(AppThemeMode.SYSTEM, migratedRepo.getThemeMode())
                migratedRepo.updateThemeMode(AppThemeMode.DARK)
                assertEquals(7, migratedRepo.getStreakDays())
                assertEquals(AppThemeMode.DARK, migratedRepo.getThemeMode())
            } finally {
                migratedDb.close()
            }
        } finally {
            tempFile.delete()
            File("${tempFile.absolutePath}-wal").delete()
            File("${tempFile.absolutePath}-shm").delete()
        }
    }

    @Test
    fun clearAllMedicationDataDeletesRecordsResetsStreakAndPreservesThemeMode() = runTest {
        val slot = kstDayStart + 8.hours
        val med = ActiveMedication(
            id = MedicationId("clear-0"),
            prescriptionId = PrescriptionId("rx-clear"),
            drug = DrugSummary(ItemSeq("300"), "타이레놀정"),
            schedule = DosageSchedule.Scheduled(1, 2, 2, slot),
        )
        repo.registerPrescriptionSchedule(listOf(med), listOf(slot, slot + 1.days))
        repo.createFolder("감기약", listOf(CardGroupId("rx-clear")), kstDayStart)
        assertEquals(1, repo.incrementStreakDays())
        repo.updateThemeMode(AppThemeMode.DARK)

        repo.clearAllMedicationData()

        assertTrue(repo.getActiveMedications().isEmpty())
        assertTrue(repo.getFolders().isEmpty())
        assertNull(repo.getFirstPendingSlotMinute())
        assertEquals(0, repo.getStreakDays())
        assertEquals(AppThemeMode.DARK, repo.getThemeMode())
    }

    @Test
    fun alarmPreferencesPersistAcrossThemeAndStreakUpdatesAndSurviveClearAll() = runTest {
        val expected = AlarmPreferences(
            mode = AlarmMode.STRONG,
            ringBehavior = AlarmRingBehavior.ONCE,
            sound = AlarmSound.BuiltIn(BuiltInAlarmSound.CHIME),
            snoozeMinutes = 15,
            vibrateEnabled = true,
            strongBypassSilentMode = true,
            showDrugNamesOnLockScreen = true,
        )
        repo.updateAlarmPreferences(expected)
        repo.updateThemeMode(AppThemeMode.DARK)
        assertEquals(1, repo.incrementStreakDays())

        assertEquals(expected, repo.getAlarmPreferences())
        assertEquals(AppThemeMode.DARK, repo.getThemeMode())
        assertEquals(1, repo.getStreakDays())

        repo.clearAllMedicationData()

        assertEquals(expected, repo.getAlarmPreferences())
        assertEquals(AppThemeMode.DARK, repo.getThemeMode())
        assertEquals(0, repo.getStreakDays())
    }

    @Test
    fun migration6To7AddsAlarmPreferencesAndPreservesMetaAndDurRules() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val tempFile = File.createTempFile("pilllight_mig_6_7_", ".db", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(tempFile, null).use { rawDb ->
                rawDb.execSQL(
                    "CREATE TABLE IF NOT EXISTS `active_medication` (`id` TEXT NOT NULL, `itemSeq` TEXT NOT NULL, `name` TEXT NOT NULL, `ingredientCode` TEXT NOT NULL, `ingredientName` TEXT NOT NULL, `efficacyGroup` TEXT NOT NULL, `oneLineEfficacy` TEXT NOT NULL, `cautionTag` TEXT, `isExtendedRelease` INTEGER NOT NULL, `pillImageUrl` TEXT, `catalogRevision` TEXT, `drugClass` TEXT NOT NULL, `remainingDoses` INTEGER NOT NULL, `totalDoses` INTEGER NOT NULL, `dailyCount` INTEGER NOT NULL, `nextAlarmEpochMinute` INTEGER NOT NULL, `syncedAtEpochMinute` INTEGER NOT NULL, `prescriptionId` TEXT NOT NULL, `mealRelation` TEXT NOT NULL, `bagTitle` TEXT NOT NULL, `cardGroupId` TEXT NOT NULL, `folderId` TEXT, `originalFolderId` TEXT, `sortOrder` INTEGER NOT NULL, `alarmEnabled` INTEGER NOT NULL, `lastTakenAtEpochMinute` INTEGER, `completedAtEpochMinute` INTEGER, `scheduleSpecJson` TEXT NOT NULL, PRIMARY KEY(`id`))",
                )
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_nextAlarmEpochMinute` ON `active_medication` (`nextAlarmEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_prescriptionId` ON `active_medication` (`prescriptionId`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_cardGroupId` ON `active_medication` (`cardGroupId`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_folderId` ON `active_medication` (`folderId`)")
                rawDb.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dose_schedule` (`id` TEXT NOT NULL, `prescriptionId` TEXT NOT NULL, `doseNumber` INTEGER NOT NULL, `totalDoses` INTEGER NOT NULL, `dailyCount` INTEGER NOT NULL, `mealRelation` TEXT NOT NULL, `scheduledEpochMinute` INTEGER NOT NULL, `status` TEXT NOT NULL, `takenAtEpochMinute` INTEGER, PRIMARY KEY(`id`))",
                )
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_scheduledEpochMinute` ON `dose_schedule` (`scheduledEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_status_scheduledEpochMinute` ON `dose_schedule` (`status`, `scheduledEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_prescriptionId_status_scheduledEpochMinute` ON `dose_schedule` (`prescriptionId`, `status`, `scheduledEpochMinute`)")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS `app_meta` (`key` TEXT NOT NULL, `streakDays` INTEGER NOT NULL, `themeMode` TEXT NOT NULL, PRIMARY KEY(`key`))")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS `bag_folder` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAtEpochMinute` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS `dur_contraindication_rule` (`codeA` TEXT NOT NULL, `codeB` TEXT NOT NULL, `reason` TEXT NOT NULL, `updatedAtEpochSeconds` INTEGER NOT NULL, PRIMARY KEY(`codeA`, `codeB`))")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
                rawDb.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, 'b6f3daae219ae1765a964555e646a678')")
                rawDb.execSQL("INSERT INTO app_meta (`key`, streakDays, themeMode) VALUES ('singleton', 12, 'DARK')")
                rawDb.execSQL("INSERT INTO dur_contraindication_rule (codeA, codeB, reason, updatedAtEpochSeconds) VALUES ('D1', 'D2', '병용금기', 100)")
                rawDb.version = 6
            }

            val migratedDb = Room.databaseBuilder(context, PillLightDatabase::class.java, tempFile.absolutePath)
                .allowMainThreadQueries()
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                .build()
            try {
                val migratedRepo = RoomMedicationRepository(migratedDb.medicationDao())
                assertEquals(12, migratedRepo.getStreakDays())
                assertEquals(AppThemeMode.DARK, migratedRepo.getThemeMode())
                assertEquals(AlarmPreferences(), migratedRepo.getAlarmPreferences())
                assertEquals(1, migratedDb.durRuleDao().getAll().size)

                val deviceSound = AlarmSound.DeviceUri(uri = "content://media/internal/audio/media/42", displayName = "아침 벨")
                val updated = AlarmPreferences(
                    mode = AlarmMode.STRONG,
                    sound = deviceSound,
                    snoozeMinutes = 20,
                )
                migratedRepo.updateAlarmPreferences(updated)
                assertEquals(updated, migratedRepo.getAlarmPreferences())
                assertEquals(12, migratedRepo.getStreakDays())
                assertEquals(AppThemeMode.DARK, migratedRepo.getThemeMode())
            } finally {
                migratedDb.close()
            }
        } finally {
            tempFile.delete()
            File("${tempFile.absolutePath}-wal").delete()
            File("${tempFile.absolutePath}-shm").delete()
        }
    }

    @Test
    fun migration7To8DeletesD000147RulesAndTrimsQuotes() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val tempFile = File.createTempFile("pilllight_mig_7_8_", ".db", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(tempFile, null).use { rawDb ->
                rawDb.execSQL(
                    "CREATE TABLE IF NOT EXISTS `active_medication` (`id` TEXT NOT NULL, `itemSeq` TEXT NOT NULL, `name` TEXT NOT NULL, `ingredientCode` TEXT NOT NULL, `ingredientName` TEXT NOT NULL, `efficacyGroup` TEXT NOT NULL, `oneLineEfficacy` TEXT NOT NULL, `cautionTag` TEXT, `isExtendedRelease` INTEGER NOT NULL, `pillImageUrl` TEXT, `catalogRevision` TEXT, `drugClass` TEXT NOT NULL, `remainingDoses` INTEGER NOT NULL, `totalDoses` INTEGER NOT NULL, `dailyCount` INTEGER NOT NULL, `nextAlarmEpochMinute` INTEGER NOT NULL, `syncedAtEpochMinute` INTEGER NOT NULL, `prescriptionId` TEXT NOT NULL, `mealRelation` TEXT NOT NULL, `bagTitle` TEXT NOT NULL, `cardGroupId` TEXT NOT NULL, `folderId` TEXT, `originalFolderId` TEXT, `sortOrder` INTEGER NOT NULL, `alarmEnabled` INTEGER NOT NULL, `lastTakenAtEpochMinute` INTEGER, `completedAtEpochMinute` INTEGER, `scheduleSpecJson` TEXT NOT NULL, PRIMARY KEY(`id`))",
                )
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_nextAlarmEpochMinute` ON `active_medication` (`nextAlarmEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_prescriptionId` ON `active_medication` (`prescriptionId`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_cardGroupId` ON `active_medication` (`cardGroupId`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_folderId` ON `active_medication` (`folderId`)")
                rawDb.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dose_schedule` (`id` TEXT NOT NULL, `prescriptionId` TEXT NOT NULL, `doseNumber` INTEGER NOT NULL, `totalDoses` INTEGER NOT NULL, `dailyCount` INTEGER NOT NULL, `mealRelation` TEXT NOT NULL, `scheduledEpochMinute` INTEGER NOT NULL, `status` TEXT NOT NULL, `takenAtEpochMinute` INTEGER, PRIMARY KEY(`id`))",
                )
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_scheduledEpochMinute` ON `dose_schedule` (`scheduledEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_status_scheduledEpochMinute` ON `dose_schedule` (`status`, `scheduledEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_prescriptionId_status_scheduledEpochMinute` ON `dose_schedule` (`prescriptionId`, `status`, `scheduledEpochMinute`)")
                rawDb.execSQL(
                    "CREATE TABLE IF NOT EXISTS `app_meta` (`key` TEXT NOT NULL, `streakDays` INTEGER NOT NULL, `themeMode` TEXT NOT NULL, `alarmMode` TEXT NOT NULL, `alarmRingBehavior` TEXT NOT NULL, `alarmSoundType` TEXT NOT NULL, `alarmSoundValue` TEXT NOT NULL, `alarmSoundTitle` TEXT NOT NULL, `alarmSnoozeMinutes` INTEGER NOT NULL, `alarmVibrateEnabled` INTEGER NOT NULL, `alarmStrongBypassSilent` INTEGER NOT NULL, `alarmShowDrugNamesOnLockScreen` INTEGER NOT NULL, PRIMARY KEY(`key`))",
                )
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS `bag_folder` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAtEpochMinute` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS `dur_contraindication_rule` (`codeA` TEXT NOT NULL, `codeB` TEXT NOT NULL, `reason` TEXT NOT NULL, `updatedAtEpochSeconds` INTEGER NOT NULL, PRIMARY KEY(`codeA`, `codeB`))")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
                rawDb.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, 'f05fe69b3ed5f8cd1725e124b02803bc')")
                rawDb.execSQL(
                    "INSERT INTO dur_contraindication_rule (codeA, codeB, reason, updatedAtEpochSeconds) VALUES " +
                        "('D000147', 'D000515', '복합제 오탐', 100), " +
                        "('D000001', 'D000147', '역순 복합제 오탐', 100), " +
                        "('D000297', 'D000769', '\"병용 시 혈중농도 상승\"', 100), " +
                        "('D000259', 'D000515', '“중증 이상반응”', 100), " +
                        "('D000035', 'D000139', '세로토닌 증후군', 100)",
                )
                rawDb.version = 7
            }

            val migratedDb = Room.databaseBuilder(context, PillLightDatabase::class.java, tempFile.absolutePath)
                .allowMainThreadQueries()
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                .build()
            try {
                val rules = migratedDb.durRuleDao().getAll()
                assertEquals(3, rules.size)
                assertTrue(rules.none { it.codeA == "D000147" || it.codeB == "D000147" })
                val byPair = rules.associateBy { it.codeA to it.codeB }
                assertEquals("병용 시 혈중농도 상승", byPair["D000297" to "D000769"]?.reason)
                assertEquals("중증 이상반응", byPair["D000259" to "D000515"]?.reason)
                assertEquals("세로토닌 증후군", byPair["D000035" to "D000139"]?.reason)
            } finally {
                migratedDb.close()
            }
        } finally {
            tempFile.delete()
            File("${tempFile.absolutePath}-wal").delete()
            File("${tempFile.absolutePath}-shm").delete()
        }
    }

    @Test
    fun untakeTimelineSlotRevertsTakenSchedulesAndReopensCompletedPrescription() = runTest {
        val slot1 = kstDayStart + 8.hours
        val slot2 = kstDayStart + 18.hours
        val med = ActiveMedication(
            id = MedicationId("undo-0"),
            prescriptionId = PrescriptionId("rx-undo-sql"),
            drug = DrugSummary(ItemSeq("400"), "오티렌정"),
            schedule = DosageSchedule.Scheduled(2, 2, 2, slot1),
        )
        repo.registerPrescriptionSchedule(listOf(med), listOf(slot1, slot2))

        repo.takeTimelineSlot(slot1, slot1)
        repo.takeTimelineSlot(slot2, slot2)
        val completed = repo.getActiveMedications().single()
        assertTrue(completed.isCompleted)
        assertEquals(0, completed.scheduledOrNull?.remainingDoses)

        val undoOutcome = repo.untakeTimelineSlot(slot2)
        assertTrue(undoOutcome.didRevert)
        assertEquals(1, undoOutcome.revertedScheduleCount)
        assertEquals(slot2, undoOutcome.restoredNextAlarms[PrescriptionId("rx-undo-sql")])

        val reopened = repo.getActiveMedications().single()
        assertEquals(false, reopened.isCompleted)
        assertEquals(1, reopened.scheduledOrNull?.remainingDoses)
        assertEquals(slot2, reopened.scheduledOrNull?.nextAlarmAt)
        assertEquals(slot1, reopened.lastTakenAt)
        assertEquals(slot2, repo.getFirstPendingSlotMinute())

        // Undo slot1 too -> lastTakenAt becomes null and next alarm moves to slot1
        repo.untakeTimelineSlot(slot1)
        val fullyReverted = repo.getActiveMedications().single()
        assertEquals(2, fullyReverted.scheduledOrNull?.remainingDoses)
        assertEquals(slot1, fullyReverted.scheduledOrNull?.nextAlarmAt)
        assertNull(fullyReverted.lastTakenAt)
    }

    @Test
    fun untakeTimelineSlotRestoresFolderAndRevertsMergedSlotAtomically() = runTest {
        val folder = repo.createFolder(name = "소화기약", assignCardGroupIds = emptyList(), now = kstDayStart)
        val slot1 = kstDayStart + 8.hours
        val rxA = PrescriptionId("rx-folder-a")
        val rxB = PrescriptionId("rx-folder-b")
        val medA = ActiveMedication(
            id = MedicationId("undo-a"),
            prescriptionId = rxA,
            drug = DrugSummary(ItemSeq("401"), "오티렌정"),
            schedule = DosageSchedule.Scheduled(1, 1, 1, slot1),
            folderId = folder.id,
        )
        val medB = ActiveMedication(
            id = MedicationId("undo-b"),
            prescriptionId = rxB,
            drug = DrugSummary(ItemSeq("402"), "시네츄라시럽"),
            schedule = DosageSchedule.Scheduled(1, 1, 1, slot1),
            originalFolderId = folder.id,
        )
        repo.registerPrescriptionSchedule(listOf(medA), listOf(slot1))
        repo.registerPrescriptionSchedule(listOf(medB), listOf(slot1))
        // Simulate merged folder metadata retained on medA before completion
        repo.updateMedication(medA.copy(originalFolderId = folder.id, folderId = null))

        repo.takeTimelineSlot(slot1, slot1)
        assertTrue(repo.getActiveMedications().all { it.isCompleted })

        // Delete nothing first -> medA restores to folderA
        val eveningNow = kstDayStart + 20.hours
        val undoOutcome = repo.untakeTimelineSlot(slot1, now = eveningNow)
        assertEquals(2, undoOutcome.revertedScheduleCount)
        assertTrue(undoOutcome.restoredNextAlarms.isEmpty())
        val afterUndo = repo.getActiveMedications().associateBy { it.effectivePrescriptionId }
        assertEquals(false, afterUndo.getValue(rxA).isCompleted)
        assertEquals(false, afterUndo.getValue(rxB).isCompleted)
        assertEquals(folder.id, afterUndo.getValue(rxA).folderId)
        assertEquals(folder.id, afterUndo.getValue(rxB).folderId)

        // Delete folder -> retaking & undoing safely restores folderId = null
        repo.deleteFolder(folder.id)
        repo.takeTimelineSlot(slot1, slot1)
        repo.untakeTimelineSlot(slot1, now = eveningNow)
        val afterDeletedFolderUndo = repo.getActiveMedications().associateBy { it.effectivePrescriptionId }
        assertNull(afterDeletedFolderUndo.getValue(rxA).folderId)
        assertNull(afterDeletedFolderUndo.getValue(rxB).folderId)
    }

    @Test
    fun untakeTimelineSlotReconcilesTotalDosesAndMealRelationAfterEarlyCompleteOrAlarmOff() = runTest {
        val slot1 = kstDayStart + 8.hours
        val slot2 = kstDayStart + 14.hours
        val slot3 = kstDayStart + 20.hours
        val rxId = PrescriptionId("rx-truncate")
        val med = ActiveMedication(
            id = MedicationId("trunc-0"),
            prescriptionId = rxId,
            drug = DrugSummary(ItemSeq("403"), "타이레놀정"),
            schedule = DosageSchedule.Scheduled(3, 3, 3, slot1),
            mealRelation = "식후 30분",
        )
        repo.registerPrescriptionSchedule(listOf(med), listOf(slot1, slot2, slot3), mealRelation = "식후 30분")
        repo.takeTimelineSlot(slot1, slot1)

        // Turn alarm off (deletes pending slot2 & slot3, sets alarmEnabled=false and mealRelation="필요시 복용")
        repo.updateCardGroupAlarmSchedule(
            cardGroupId = CardGroupId(rxId.value),
            alarmEnabled = false,
            alarmEpochMinutes = emptyList(),
            dailyCount = 3,
            totalDoses = 3,
            mealRelation = "필요시 복용",
        )
        val alarmOffMed = repo.getActiveMedications().single()
        assertEquals(false, alarmOffMed.isScheduled)

        // Undo slot1 -> totalDoses reconciles from stale 3 to exact remaining schedule count 1, mealRelation restores
        repo.untakeTimelineSlot(slot1, now = slot1)
        val reverted = repo.getActiveMedications().single()
        assertEquals(true, reverted.isScheduled)
        assertEquals(1, reverted.scheduledOrNull?.remainingDoses)
        assertEquals(1, reverted.scheduledOrNull?.totalDoses)
        assertEquals("식후 30분", reverted.mealRelation)
        val row = repo.getSchedulesInRange(kstDayStart, kstDayStart + 1.days).single()
        assertEquals(1, row.doseNumber)
        assertEquals(1, row.totalDoses)
    }

    @Test
    fun migration5To6AddsDurContraindicationRuleTableAndPreservesExistingRows() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val tempFile = File.createTempFile("pilllight_mig_5_6_", ".db", context.cacheDir)
        try {
            SQLiteDatabase.openOrCreateDatabase(tempFile, null).use { rawDb ->
                rawDb.execSQL(
                    "CREATE TABLE IF NOT EXISTS `active_medication` (`id` TEXT NOT NULL, `itemSeq` TEXT NOT NULL, `name` TEXT NOT NULL, `ingredientCode` TEXT NOT NULL, `ingredientName` TEXT NOT NULL, `efficacyGroup` TEXT NOT NULL, `oneLineEfficacy` TEXT NOT NULL, `cautionTag` TEXT, `isExtendedRelease` INTEGER NOT NULL, `pillImageUrl` TEXT, `catalogRevision` TEXT, `drugClass` TEXT NOT NULL, `remainingDoses` INTEGER NOT NULL, `totalDoses` INTEGER NOT NULL, `dailyCount` INTEGER NOT NULL, `nextAlarmEpochMinute` INTEGER NOT NULL, `syncedAtEpochMinute` INTEGER NOT NULL, `prescriptionId` TEXT NOT NULL, `mealRelation` TEXT NOT NULL, `bagTitle` TEXT NOT NULL, `cardGroupId` TEXT NOT NULL, `folderId` TEXT, `originalFolderId` TEXT, `sortOrder` INTEGER NOT NULL, `alarmEnabled` INTEGER NOT NULL, `lastTakenAtEpochMinute` INTEGER, `completedAtEpochMinute` INTEGER, `scheduleSpecJson` TEXT NOT NULL, PRIMARY KEY(`id`))",
                )
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_nextAlarmEpochMinute` ON `active_medication` (`nextAlarmEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_prescriptionId` ON `active_medication` (`prescriptionId`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_cardGroupId` ON `active_medication` (`cardGroupId`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_active_medication_folderId` ON `active_medication` (`folderId`)")
                rawDb.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dose_schedule` (`id` TEXT NOT NULL, `prescriptionId` TEXT NOT NULL, `doseNumber` INTEGER NOT NULL, `totalDoses` INTEGER NOT NULL, `dailyCount` INTEGER NOT NULL, `mealRelation` TEXT NOT NULL, `scheduledEpochMinute` INTEGER NOT NULL, `status` TEXT NOT NULL, `takenAtEpochMinute` INTEGER, PRIMARY KEY(`id`))",
                )
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_scheduledEpochMinute` ON `dose_schedule` (`scheduledEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_status_scheduledEpochMinute` ON `dose_schedule` (`status`, `scheduledEpochMinute`)")
                rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_dose_schedule_prescriptionId_status_scheduledEpochMinute` ON `dose_schedule` (`prescriptionId`, `status`, `scheduledEpochMinute`)")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS `app_meta` (`key` TEXT NOT NULL, `streakDays` INTEGER NOT NULL, `themeMode` TEXT NOT NULL, PRIMARY KEY(`key`))")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS `bag_folder` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAtEpochMinute` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                rawDb.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
                rawDb.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '2778b2aadf9abeea01b7ab808ccd2ff3')")
                rawDb.execSQL("INSERT INTO app_meta (`key`, streakDays, themeMode) VALUES ('singleton', 9, 'DARK')")
                rawDb.version = 5
            }

            val migratedDb = Room.databaseBuilder(context, PillLightDatabase::class.java, tempFile.absolutePath)
                .allowMainThreadQueries()
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                .build()
            try {
                val migratedRepo = RoomMedicationRepository(migratedDb.medicationDao())
                assertEquals(9, migratedRepo.getStreakDays())
                assertEquals(AppThemeMode.DARK, migratedRepo.getThemeMode())
                assertTrue(migratedDb.durRuleDao().getAll().isEmpty())
            } finally {
                migratedDb.close()
            }
        } finally {
            tempFile.delete()
            File("${tempFile.absolutePath}-wal").delete()
            File("${tempFile.absolutePath}-shm").delete()
        }
    }

    @Test
    fun durContraindicationRulesSurviveAppRestartAndPreserveDetailedReasons() = runTest {
        val session1Local = RoomDrugCatalogLocalDataSource(db.durRuleDao())
        val noopRemote = object : DrugCatalogRemoteDataSource {
            override suspend fun searchDrugs(query: String): List<DrugSummary> = emptyList()
            override suspend fun enrichDrug(itemSeq: ItemSeq, name: String): RemoteDrugEnrichResult? = null
        }
        val session1Catalog = HybridDrugCatalogRepository(session1Local, noopRemote)
        val scannerRemote = object : BagScannerRemoteDataSource {
            override suspend fun parseBagImage(
                imageBytes: ByteArray,
                mimeType: String,
                onStageChanged: (zero.pilllight.core.model.BagScanStage) -> Unit,
            ): RemoteBagParseResult = RemoteBagParseResult(
                drugs = listOf(
                    DrugSummary(
                        itemSeq = ItemSeq("202000001"),
                        name = "심바스타틴정",
                        ingredientCode = IngredientCode("D000123"),
                        ingredientName = "심바스타틴",
                    ),
                ),
                dailyCount = 3,
                totalDays = 3,
                mealRelation = "식후 30분",
                drugDosages = emptyList(),
                contraindicationRules = listOf(
                    RemoteContraindicationRule(
                        codeA = IngredientCode("D000456"),
                        codeB = IngredientCode("D000123"),
                        reason = "횡문근융해증 위험 증가",
                    ),
                ),
                diagnostics = null,
            )

            override suspend fun reportOcrCorrection(
                rawName: String,
                matchedItemSeq: ItemSeq,
                matchedName: String,
                correctionToken: String?,
            ) = Unit
        }
        val scanner = EdgeBagScannerRepository(
            remoteDataSource = scannerRemote,
            catalogRepository = session1Catalog,
            demoFallback = LocalDemoBagScannerRepository(session1Catalog),
        )

        scanner.stageCapturedBag(ByteArray(32) { 1 })
        scanner.scanLatestCapturedBag()

        // Blank reason must NOT overwrite existing non-blank reason
        session1Catalog.recordContraindicationPairs(
            pairs = setOf(IngredientCode("D000123") to IngredientCode("D000456")),
            reasons = mapOf((IngredientCode("D000123") to IngredientCode("D000456")) to ""),
        )
        val updatedRows = db.durRuleDao().getAll()
        assertEquals(1, updatedRows.size)
        assertEquals("D000123", updatedRows.single().codeA)
        assertEquals("D000456", updatedRows.single().codeB)
        assertEquals("횡문근융해증 위험 증가", updatedRows.single().reason)

        // New non-blank reason SHOULD update existing row
        session1Catalog.recordContraindicationPairs(
            pairs = setOf(IngredientCode("D000456") to IngredientCode("D000123")),
            reasons = mapOf((IngredientCode("D000456") to IngredientCode("D000123")) to "근병증·횡문근융해증 위험 증가"),
        )

        // Simulate full app restart with brand-new LocalDataSource and failing RemoteDataSource
        val session2Local = RoomDrugCatalogLocalDataSource(db.durRuleDao())
        val throwingRemote = object : DrugCatalogRemoteDataSource {
            override suspend fun searchDrugs(query: String): List<DrugSummary> = error("Must stay offline")
            override suspend fun enrichDrug(itemSeq: ItemSeq, name: String): RemoteDrugEnrichResult = error("Must stay offline")
        }
        val session2Catalog = HybridDrugCatalogRepository(session2Local, throwingRemote)
        val useCase = EvaluateDurSignalUseCase(session2Catalog)

        val simvastatin = DrugSummary(
            itemSeq = ItemSeq("202000001"),
            name = "심바스타틴정",
            ingredientCode = IngredientCode("D000123"),
            ingredientName = "심바스타틴",
        )
        val comboAntibiotic = DrugSummary(
            itemSeq = ItemSeq("202000002"),
            name = "복합클래리정",
            ingredientCode = IngredientCode("D000111|D000456"),
            ingredientName = "보조성분·클래리트로마이신",
        )

        val result = useCase(
            newDrugs = listOf(comboAntibiotic),
            existingDrugs = listOf(simvastatin),
        )
        assertEquals(DurSignal.DANGER, result.overallSignal)
        assertEquals(1, result.alerts.size)
        assertEquals(DurAlertType.CONTRAINDICATION, result.alerts.single().type)
        assertTrue(result.alerts.single().reason.contains("근병증·횡문근융해증 위험 증가"))

        // Full reset must clear dur_contraindication_rule table AND in-memory snapshot
        val resetRepo = RoomMedicationRepository(
            dao = db.medicationDao(),
            onMedicationDataCleared = session2Local::clearContraindicationRules,
        )
        resetRepo.clearAllMedicationData()
        assertTrue(db.durRuleDao().getAll().isEmpty())
        assertEquals(DurSignal.SAFE, useCase(listOf(comboAntibiotic), listOf(simvastatin)).overallSignal)
    }

    @Test
    fun roomDurLocalDataSourceWritesDiffOnlyAndMergesBeforeHydration() = runTest {
        var upsertCalls = 0
        val delegate = db.durRuleDao()
        val countingDao = object : DurRuleDao {
            override suspend fun getAll(limit: Int) = delegate.getAll(limit)
            override suspend fun upsertRule(codeA: String, codeB: String, reason: String) {
                upsertCalls += 1
                delegate.upsertRule(codeA, codeB, reason)
            }
            override suspend fun deleteAll() = delegate.deleteAll()
            override suspend fun deleteRulesForCode(code: String) = delegate.deleteRulesForCode(code)
            override suspend fun pruneToLimit(maxRows: Int) = delegate.pruneToLimit(maxRows)
            override suspend fun upsertAll(rules: List<DurContraindicationRuleEntity>) {
                upsertCalls += rules.size
                delegate.upsertAll(rules)
            }
            override suspend fun replaceRulesForCodes(
                codes: List<String>,
                rules: List<DurContraindicationRuleEntity>,
            ) = delegate.replaceRulesForCodes(codes, rules)
        }
        // Pre-seed DB row BEFORE constructing fresh RoomDrugCatalogLocalDataSource (not yet hydrated)
        delegate.upsertRule("D000010", "D000020", "기존DB사유")
        val local = RoomDrugCatalogLocalDataSource(countingDao)

        // Save new rule before first read -> must hydrate & merge without losing existing DB row
        local.saveContraindicationRules(
            pairs = setOf(IngredientCode("D000030") to IngredientCode("D000040")),
            reasons = mapOf((IngredientCode("D000030") to IngredientCode("D000040")) to "신규사유"),
        )
        assertEquals(1, upsertCalls)
        assertTrue((IngredientCode("D000010") to IngredientCode("D000020")) in local.getContraindicationPairs())
        assertTrue((IngredientCode("D000030") to IngredientCode("D000040")) in local.getContraindicationPairs())

        // Repeat identical save -> diff is empty, 0 SQLite writes!
        local.saveContraindicationRules(
            pairs = setOf(IngredientCode("D000040") to IngredientCode("D000030")),
            reasons = mapOf((IngredientCode("D000040") to IngredientCode("D000030")) to "신규사유"),
        )
        assertEquals(1, upsertCalls)
    }

    @Test
    fun removeDrugFromCardGroupAtomicHandlesStandaloneMergedAutoGraduationAndGuardsInRealSqlite() = runTest {
        val slotA = kstDayStart + 8.hours
        val slotB = kstDayStart + 12.hours + 30.minutes
        val slotSolo1 = kstDayStart + 18.hours
        val slotSolo2 = kstDayStart + 1.days + 8.hours

        // 1. Standalone bag (cardGroupId empty in DB) with 2 drugs + TAKEN history
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("solo-1"),
                    prescriptionId = PrescriptionId("rx-solo"),
                    drug = DrugSummary(ItemSeq("1"), "단독약1"),
                    schedule = DosageSchedule.Scheduled(1, 2, 2, slotSolo1),
                ),
                ActiveMedication(
                    id = MedicationId("solo-2"),
                    prescriptionId = PrescriptionId("rx-solo"),
                    drug = DrugSummary(ItemSeq("2"), "단독약2"),
                    schedule = DosageSchedule.Scheduled(1, 2, 2, slotSolo1),
                ),
            ),
            alarmEpochMinutes = listOf(slotSolo1, slotSolo2),
        )
        repo.takeTimelineSlot(slotSolo1, slotSolo1)

        assertEquals(
            RemoveDrugFromBagOutcome.Removed(prescriptionEmptied = false, unmergedRemainingBag = false),
            repo.removeDrugFromCardGroup(CardGroupId("rx-solo"), MedicationId("solo-1")),
        )
        assertEquals(listOf(MedicationId("solo-2")), repo.getActiveMedications().map { it.id })
        assertEquals(1, db.medicationDao().getTakenSchedulesForPrescriptions(listOf("rx-solo")).size)
        assertEquals(1, db.medicationDao().getPendingSchedulesForPrescription("rx-solo").size)

        assertEquals(
            RemoveDrugFromBagOutcome.BagDeleted,
            repo.removeDrugFromCardGroup(CardGroupId("rx-solo"), MedicationId("solo-2")),
        )
        assertTrue(db.medicationDao().getTakenSchedulesForPrescriptions(listOf("rx-solo")).isEmpty())
        assertTrue(db.medicationDao().getPendingSchedulesForPrescription("rx-solo").isEmpty())

        // 2. Merged 2-rx bag across 2 folders -> removing sole drug of rx-a auto-graduates rx-b back to folderB
        val folderA = repo.createFolder("폴더A", emptyList(), kstDayStart)
        val folderB = repo.createFolder("폴더B", emptyList(), kstDayStart + 1.minutes)
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("ma"),
                    prescriptionId = PrescriptionId("rx-a"),
                    folderId = folderA.id,
                    drug = DrugSummary(ItemSeq("10"), "약A"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotA),
                ),
            ),
            alarmEpochMinutes = listOf(slotA),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("mb"),
                    prescriptionId = PrescriptionId("rx-b"),
                    folderId = folderB.id,
                    drug = DrugSummary(ItemSeq("11"), "약B"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotB),
                ),
            ),
            alarmEpochMinutes = listOf(slotB),
        )
        repo.mergeCardGroups(CardGroupId("rx-b"), CardGroupId("rx-a"), UtcOffsetMinutes(540L))

        val mergedGroupId = CardGroupId("grp-rx-a")
        // Guards
        assertEquals(
            RemoveDrugFromBagOutcome.NotFound,
            repo.removeDrugFromCardGroup(CardGroupId("other-group"), MedicationId("ma")),
        )
        assertEquals(
            RemoveDrugFromBagOutcome.NotFound,
            repo.removeDrugFromCardGroup(mergedGroupId, MedicationId("missing")),
        )

        val unmergeOutcome = repo.removeDrugFromCardGroup(mergedGroupId, MedicationId("ma"))
        assertEquals(
            RemoveDrugFromBagOutcome.Removed(prescriptionEmptied = true, unmergedRemainingBag = true),
            unmergeOutcome,
        )
        val graduated = repo.getActiveMedications().single { it.id == MedicationId("mb") }
        assertEquals(CardGroupId(""), graduated.cardGroupId)
        assertEquals(folderB.id, graduated.folderId)
        assertNull(graduated.originalFolderId)
        assertTrue(db.medicationDao().getPendingSchedulesForPrescription("rx-a").isEmpty())
        assertEquals(listOf(slotB.value), db.medicationDao().getPendingSchedulesForPrescription("rx-b").map { it.scheduledEpochMinute })
    }

    @Test
    fun deleteBagTargetPermanentlyRemovesActiveSingleAndMergedBagsWithTakenHistoryInRealSqlite() = runTest {
        val slotTaken = kstDayStart + 8.hours
        val slotPending = kstDayStart + 1.days + 8.hours
        val slotKeep = kstDayStart + 2.days + 8.hours

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("del-a"),
                    prescriptionId = PrescriptionId("rx-del-a"),
                    drug = DrugSummary(ItemSeq("1"), "삭제A"),
                    schedule = DosageSchedule.Scheduled(1, 2, 2, slotTaken),
                ),
            ),
            alarmEpochMinutes = listOf(slotTaken, slotPending),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("del-b"),
                    prescriptionId = PrescriptionId("rx-del-b"),
                    drug = DrugSummary(ItemSeq("2"), "삭제B"),
                    schedule = DosageSchedule.Scheduled(1, 2, 2, slotTaken),
                ),
            ),
            alarmEpochMinutes = listOf(slotTaken, slotPending),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("keep-1"),
                    prescriptionId = PrescriptionId("rx-keep"),
                    drug = DrugSummary(ItemSeq("3"), "유지약"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotKeep),
                ),
            ),
            alarmEpochMinutes = listOf(slotKeep),
        )
        repo.mergeCardGroups(CardGroupId("rx-del-b"), CardGroupId("rx-del-a"), UtcOffsetMinutes(540L))
        repo.takeTimelineSlot(slotTaken, slotTaken)

        repo.deleteBagTargetPermanently(BagDetailTarget.ActiveGroup(CardGroupId("grp-rx-del-a")))

        assertEquals(listOf(MedicationId("keep-1")), repo.getActiveMedications().map { it.id })
        assertTrue(db.medicationDao().getTakenSchedulesForPrescriptions(listOf("rx-del-a", "rx-del-b")).isEmpty())
        assertTrue(db.medicationDao().getPendingSchedulesForPrescription("rx-del-a").isEmpty())
        assertTrue(db.medicationDao().getPendingSchedulesForPrescription("rx-del-b").isEmpty())
        assertEquals(listOf(slotKeep.value), db.medicationDao().getPendingSchedulesForPrescription("rx-keep").map { it.scheduledEpochMinute })
    }

    @Test
    fun unlimitedScheduleNeverAutoCompletesRefillsIdempotentlyAndIsolatesMergeInRealSqlite() = runTest {
        val spec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            duration = ScheduleDuration.Unlimited,
        )
        val slotDay0 = kstDayStart + 8.hours
        val unlimitedMed = ActiveMedication(
            id = MedicationId("unl-1"),
            prescriptionId = PrescriptionId("rx-unl"),
            drug = DrugSummary(ItemSeq("1"), "혈압약"),
            schedule = DosageSchedule.Scheduled(1, 1, 0, slotDay0),
            customScheduleSpec = spec,
        )
        // Register with single slot (simulates last day of rolling buffer)
        repo.registerPrescriptionSchedule(listOf(unlimitedMed), listOf(slotDay0))
        repo.takeTimelineSlot(slotDay0, slotDay0)

        val afterLastTaken = repo.getActiveMedications().single()
        assertFalse(afterLastTaken.isCompleted)
        assertNull(afterLastTaken.completedAt)
        assertEquals(0, afterLastTaken.scheduledOrNull?.totalDoses)

        // Refill fills 90 days starting from today+interval without duplicating, then repeats idempotently
        val addedFirst = repo.refillUnlimitedSchedulesIfNeeded(slotDay0 + 1.hours, 9 to 0)
        assertEquals(89, addedFirst)
        val addedSecond = repo.refillUnlimitedSchedulesIfNeeded(slotDay0 + 2.hours, 10 to 0)
        assertEquals(0, addedSecond)
        val allPending = db.medicationDao().getPendingSchedulesForPrescription("rx-unl")
        val allTaken = db.medicationDao().getTakenSchedulesForPrescriptions(listOf("rx-unl"))
        assertEquals(89, allPending.size)
        assertTrue(allPending.all { it.totalDoses == 0 })
        assertTrue(allTaken.all { it.totalDoses == 0 })
        assertEquals((2..90).toList(), allPending.map { it.doseNumber })
        assertEquals(89, repo.getActiveMedications().single().scheduledOrNull?.remainingDoses)

        // KST midnight boundary refill respects local day anchor (00:30 KST -> 08:00 KST, not 17:00 KST)
        val kstNight = kstDayStart + 30.minutes
        val spec2 = spec.copy(dailyTimesMinuteOfDay = listOf(8 * 60))
        val medKst = ActiveMedication(
            id = MedicationId("unl-kst"),
            prescriptionId = PrescriptionId("rx-unl-kst"),
            drug = DrugSummary(ItemSeq("3"), "새벽무제한약"),
            schedule = DosageSchedule.Scheduled(1, 0, 0, kstNight),
            customScheduleSpec = spec2,
        )
        repo.registerPrescriptionSchedule(listOf(medKst), emptyList())
        db.medicationDao().deleteAllSchedulesForPrescriptions(listOf("rx-unl-kst"))
        assertEquals(90, repo.refillUnlimitedSchedulesIfNeeded(kstNight, 0 to 30))
        val firstKstPending = db.medicationDao().getPendingSchedulesForPrescription("rx-unl-kst").first()
        assertEquals((kstDayStart + 8.hours).value, firstKstPending.scheduledEpochMinute)
        db.medicationDao().deleteMedicationsByIds(listOf("unl-kst"))
        db.medicationDao().deleteAllSchedulesForPrescriptions(listOf("rx-unl-kst"))

        // Complete -> restore keeps totalDoses == 0; untake also keeps totalDoses == 0 and renumbers
        repo.untakeTimelineSlot(slotDay0, slotDay0 + 3.hours)
        val afterUntake = repo.getActiveMedications().single()
        assertEquals(0, afterUntake.scheduledOrNull?.totalDoses)
        assertEquals(90, afterUntake.scheduledOrNull?.remainingDoses)
        val afterUntakePending = db.medicationDao().getPendingSchedulesForPrescription("rx-unl")
        assertTrue(afterUntakePending.all { it.totalDoses == 0 })
        assertEquals((1..90).toList(), afterUntakePending.map { it.doseNumber })

        // Re-take day 0 so restore starts at doseNumber 2
        repo.takeTimelineSlot(slotDay0, slotDay0)
        repo.completeCardGroup(CardGroupId("rx-unl"), slotDay0 + 4.hours)
        val refillPlan = DoseScheduleCalculator.buildCustomAlarmPlan(spec, slotDay0 + 4.hours, 12 to 0)
        repo.restoreCompletedBag(
            PrescriptionId("rx-unl"),
            RestoreBagSchedule.Scheduled(
                alarmEpochMinutes = refillPlan.alarmEpochMinutes,
                dailyCount = 1,
                totalDoses = 0,
                startingDoseNumber = 2,
                scheduleSpec = spec,
            ),
        )
        val restoredMed = repo.getActiveMedications().single()
        assertFalse(restoredMed.isCompleted)
        assertEquals(0, restoredMed.scheduledOrNull?.totalDoses)
        assertEquals(refillPlan.alarmEpochMinutes.size, restoredMed.scheduledOrNull?.remainingDoses)
        assertTrue(db.medicationDao().getTakenSchedulesForPrescriptions(listOf("rx-unl")).all { it.totalDoses == 0 })

        // Unlimited -> FixedDays(5) transition with 1 taken row preserves taken history and updates totalDoses
        val fixed5Spec = spec.copy(totalDays = 5, duration = ScheduleDuration.FixedDays(5))
        val fixed5Alarms = (1..5).map { d -> slotDay0 + d.days }
        repo.updateCardGroupAlarmSchedule(
            cardGroupId = CardGroupId("rx-unl"),
            alarmEnabled = true,
            alarmEpochMinutes = fixed5Alarms,
            dailyCount = 1,
            totalDoses = 5,
            mealRelation = "식후 30분",
            scheduleSpec = fixed5Spec,
        )
        assertEquals(5, repo.getActiveMedications().single().scheduledOrNull?.totalDoses)
        assertEquals(4, repo.getActiveMedications().single().scheduledOrNull?.remainingDoses)

        // Transition back FixedDays -> Unlimited restores totalDoses == 0 and round-trips JSON
        repo.updateCardGroupAlarmSchedule(
            cardGroupId = CardGroupId("rx-unl"),
            alarmEnabled = true,
            alarmEpochMinutes = fixed5Alarms,
            dailyCount = 1,
            totalDoses = 0,
            mealRelation = "식후 30분",
            scheduleSpec = spec,
        )
        val backToUnl = repo.getActiveMedications().single()
        assertTrue(backToUnl.isUnlimitedSchedule)
        assertEquals(0, backToUnl.scheduledOrNull?.totalDoses)
        assertTrue(backToUnl.customScheduleSpec?.isUnlimited == true)

        // Partial refill (0 < pendingCount < 45 days): preserves minPendingEpochMinute & sequential doseNumbers
        val partialSpec = spec.copy(dailyTimesMinuteOfDay = listOf(8 * 60))
        val pDay0 = kstDayStart + 8.hours
        val pDay1 = kstDayStart + 1.days + 8.hours
        val partialMed = ActiveMedication(
            id = MedicationId("unl-part"),
            prescriptionId = PrescriptionId("rx-unl-part"),
            drug = DrugSummary(ItemSeq("4"), "부분리필약"),
            schedule = DosageSchedule.Scheduled(1, 2, 0, pDay0),
            customScheduleSpec = partialSpec,
        )
        repo.registerPrescriptionSchedule(listOf(partialMed), listOf(pDay0, pDay1))
        repo.refillUnlimitedSchedulesIfNeeded(pDay0 + 1.hours, 9 to 0)
        val partAfter = repo.getActiveMedications().first { it.id == MedicationId("unl-part") }
        assertEquals(90, partAfter.scheduledOrNull?.remainingDoses)
        assertEquals(pDay0, partAfter.scheduledOrNull?.nextAlarmAt)
        val partPending = db.medicationDao().getPendingSchedulesForPrescription("rx-unl-part")
        assertEquals((1..90).toList(), partPending.map { it.doseNumber })
        db.medicationDao().deleteMedicationsByIds(listOf("unl-part"))
        db.medicationDao().deleteAllSchedulesForPrescriptions(listOf("rx-unl-part"))

        // Late take of final pending slot uses SQL COALESCE(takenAtEpochMinute, scheduledEpochMinute) + 18h shift
        val lateSlot = kstDayStart + 8.hours
        val lateTakenAt = kstDayStart + 20.hours
        val lateMed = ActiveMedication(
            id = MedicationId("unl-late"),
            prescriptionId = PrescriptionId("rx-unl-late"),
            drug = DrugSummary(ItemSeq("5"), "지연복용무제한약"),
            schedule = DosageSchedule.Scheduled(1, 1, 0, lateSlot),
            customScheduleSpec = spec,
        )
        repo.registerPrescriptionSchedule(listOf(lateMed), listOf(lateSlot))
        repo.takeTimelineSlot(lateSlot, lateTakenAt)
        assertEquals(89, repo.refillUnlimitedSchedulesIfNeeded(lateTakenAt, 20 to 0))
        val firstShifted = db.medicationDao().getPendingSchedulesForPrescription("rx-unl-late").first()
        assertEquals((lateTakenAt + 18.hours).value, firstShifted.scheduledEpochMinute)
        db.medicationDao().deleteMedicationsByIds(listOf("unl-late"))
        db.medicationDao().deleteAllSchedulesForPrescriptions(listOf("rx-unl-late"))

        // Merged unlimited + fixed 1-dose bag: completing fixed bag auto-graduates unlimited bag
        val folderA = repo.createFolder("혈압", emptyList(), slotDay0)
        val folderB = repo.createFolder("감기", emptyList(), slotDay0 + 1.minutes)
        repo.assignCardGroupFolder(CardGroupId("rx-unl"), folderA.id)
        val fixedSlot = slotDay0 + 1.days + 8.hours
        val fixedMed = ActiveMedication(
            id = MedicationId("fix-1"),
            prescriptionId = PrescriptionId("rx-fix"),
            folderId = folderB.id,
            drug = DrugSummary(ItemSeq("2"), "단기감기약"),
            schedule = DosageSchedule.Scheduled(1, 1, 1, fixedSlot),
        )
        repo.registerPrescriptionSchedule(listOf(fixedMed), listOf(fixedSlot))
        repo.mergeCardGroups(CardGroupId("rx-unl"), CardGroupId("rx-fix"), UtcOffsetMinutes(540L))
        repo.takeTimelineSlot(fixedSlot, fixedSlot)

        val medsAfter = repo.getActiveMedications().associateBy { it.id }
        assertTrue(medsAfter.getValue(MedicationId("fix-1")).isCompleted)
        val survivingUnl = medsAfter.getValue(MedicationId("unl-1"))
        assertFalse(survivingUnl.isCompleted)
        assertEquals(CardGroupId(""), survivingUnl.cardGroupId)
        assertEquals(folderA.id, survivingUnl.folderId)
        assertNull(survivingUnl.originalFolderId)
    }
}
