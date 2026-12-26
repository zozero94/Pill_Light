package zero.friends.pilllight.core.model

import kotlin.jvm.JvmInline
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.serialization.Serializable

@Serializable
@JvmInline
value class ItemSeq(val value: String) {
    fun isBlank(): Boolean = value.isBlank()
    fun isNotBlank(): Boolean = value.isNotBlank()
    override fun toString(): String = value
}

@Serializable
@JvmInline
value class IngredientCode(val value: String) {
    fun isBlank(): Boolean = value.isBlank()
    fun isNotBlank(): Boolean = value.isNotBlank()
    override fun toString(): String = value
}

@Serializable
@JvmInline
value class MedicationId(val value: String) {
    fun isBlank(): Boolean = value.isBlank()
    fun isNotBlank(): Boolean = value.isNotBlank()
    override fun toString(): String = value
}

@Serializable
@JvmInline
value class PrescriptionId(val value: String) {
    fun isBlank(): Boolean = value.isBlank()
    fun isNotBlank(): Boolean = value.isNotBlank()
    override fun toString(): String = value
}

@Serializable
@JvmInline
value class CardGroupId(val value: String) {
    fun isBlank(): Boolean = value.isBlank()
    fun isNotBlank(): Boolean = value.isNotBlank()
    override fun toString(): String = value
}

@Serializable
@JvmInline
value class FolderId(val value: String) {
    fun isBlank(): Boolean = value.isBlank()
    fun isNotBlank(): Boolean = value.isNotBlank()
    override fun toString(): String = value
}

@Serializable
@JvmInline
value class ScheduleId(val value: String) {
    fun isBlank(): Boolean = value.isBlank()
    fun isNotBlank(): Boolean = value.isNotBlank()
    override fun toString(): String = value
}

@Serializable
@JvmInline
value class EpochMinute(val value: Long) : Comparable<EpochMinute> {
    override fun compareTo(other: EpochMinute): Int = value.compareTo(other.value)
    operator fun plus(minutes: Long): EpochMinute = EpochMinute(value + minutes)
    operator fun plus(duration: Duration): EpochMinute = EpochMinute(value + duration.inWholeMinutes)
    operator fun plus(offset: UtcOffsetMinutes): EpochMinute = EpochMinute(value + offset.value)
    operator fun minus(minutes: Long): EpochMinute = EpochMinute(value - minutes)
    operator fun minus(duration: Duration): EpochMinute = EpochMinute(value - duration.inWholeMinutes)
    operator fun minus(other: EpochMinute): Long = value - other.value
    fun elapsedSince(earlier: EpochMinute): Duration = (value - earlier.value).minutes
    override fun toString(): String = value.toString()
}

@Serializable
@JvmInline
value class UtcOffsetMinutes(val value: Long) {
    val asDuration: Duration get() = value.minutes
    override fun toString(): String = value.toString()
}

/** Expresses a local clock time `(hour, minute)` cleanly as a Kotlin [Duration] since midnight. */
fun clockTime(hours: Int, minutes: Int = 0): Duration = hours.hours + minutes.minutes

sealed interface DrugOrigin {
    data object MfdsVerified : DrugOrigin
    data object HealthFunctionalFood : DrugOrigin
    data object UnverifiedOcr : DrugOrigin

    companion object {
        private const val OCR_FALLBACK_PREFIX = "ocr_"
        private const val HTFS_PREFIX = "HTFS_"

        fun fromItemSeq(itemSeq: ItemSeq): DrugOrigin {
            val raw = itemSeq.value.trim()
            return when {
                raw.isBlank() || raw.startsWith(OCR_FALLBACK_PREFIX, ignoreCase = true) -> UnverifiedOcr
                raw.startsWith(HTFS_PREFIX, ignoreCase = true) -> HealthFunctionalFood
                else -> MfdsVerified
            }
        }
    }
}

@Serializable
sealed interface DosageSchedule {
    @Serializable
    data class Scheduled(
        val dailyCount: Int,
        val remainingDoses: Int,
        val totalDoses: Int,
        val nextAlarmAt: EpochMinute,
    ) : DosageSchedule

    @Serializable
    data object AsNeeded : DosageSchedule
}

@Serializable
data class DrugSummary(
    val itemSeq: ItemSeq,
    val name: String,
    val ingredientCode: IngredientCode = IngredientCode(""),
    val ingredientName: String = "",
    val efficacyGroup: String = "",
    val oneLineEfficacy: String = "",
    val cautionTag: String? = null,
    val isExtendedRelease: Boolean = false,
    val pillImageUrl: String? = null,
    val catalogRevision: String? = null,
    val drugClass: String = "",
) {
    val origin: DrugOrigin
        get() = DrugOrigin.fromItemSeq(itemSeq)

    val isMfdsVerified: Boolean
        get() = origin == DrugOrigin.MfdsVerified

    val isCatalogVerified: Boolean
        get() = origin != DrugOrigin.UnverifiedOcr

    val isHealthFunctionalFood: Boolean
        get() = origin == DrugOrigin.HealthFunctionalFood

    val isSupplementCategory: Boolean
        get() = isHealthFunctionalFood || efficacyGroup == "영양제"

    val isNonPillDosageForm: Boolean
        get() {
            val base = name.substringBefore('(').substringBefore('[')
                .replace(DOSAGE_SUFFIX_REGEX, "")
                .replace(TRAILING_BARE_FORM_DOSAGE_REGEX, "$1")
                .trim()
            return NON_PILL_FORM_REGEX.containsMatchIn(base)
        }

    private companion object {
        val DOSAGE_SUFFIX_REGEX = Regex(
            "(?:(?<![A-Za-z0-9])\\d+(?:\\.\\d+)?(?:\\s*/\\s*\\d+(?:\\.\\d+)?)*\\s*(?:mg|mcg|g|ml|iu|밀리그램|밀리그람|밀리그|밀리|그램|그람|밀리리터|정|캡슐|포|회)(?:\\s*/\\s*\\d*(?:\\.\\d+)?\\s*(?:mg|mcg|g|ml|iu|밀리그램|밀리그람|밀리그|밀리|그램|그람|밀리리터|정|캡슐|포)?)?|\\d+(?:\\.\\d+)?(?:\\s*/\\s*\\d+(?:\\.\\d+)?)+)",
            RegexOption.IGNORE_CASE,
        )
        val TRAILING_BARE_FORM_DOSAGE_REGEX = Regex(
            "(정|캡슐|캅셀|시럽|현탁액|내복액|과립|세립|연고|크림|액|겔)\\s*\\d+(?:\\.\\d+)?(?:\\s*/\\s*\\d*(?:\\.\\d+)?)*\\s*$",
        )
        val NON_PILL_FORM_REGEX = Regex(
            "(건조시럽|시럽|현탁액|과립|연고|크림|점안액|점이액|비강분무액|패치|주사액?|로션|외용액|산제|액$|산$|겔$)",
        )
    }
}

@Serializable
enum class DurSignal {
    SAFE,
    WARN,
    DANGER,
}

@Serializable
enum class DurAlertType {
    CONTRAINDICATION,
    INGREDIENT_DUPLICATE,
    EFFICACY_DUPLICATE,
    SPLIT_CAUTION,
}

@Serializable
data class DurAlert(
    val type: DurAlertType,
    val severity: DurSignal,
    val newDrugName: String,
    val conflictingDrugName: String,
    val reason: String,
    val newDrugItemSeq: ItemSeq = ItemSeq(""),
    val newDrugIngredientName: String = "",
    val conflictingDrugItemSeq: ItemSeq = ItemSeq(""),
    val conflictingDrugIngredientName: String = "",
    val isIntraPrescription: Boolean = false,
)

@Serializable
data class DurCheckResult(
    val overallSignal: DurSignal,
    val alerts: List<DurAlert>,
)

@Serializable
enum class FirstDoseSlot(val label: String, val subLabel: String) {
    IMMEDIATE_CURRENT_MEAL("지금 바로", "현재 식후"),
    TODAY_DINNER("오늘 저녁", "오후 6:30"),
    TOMORROW_MORNING("내일 아침", "오전 8:00"),
}

@Serializable
data class FirstDoseOption(
    val slot: FirstDoseSlot,
    val title: String,
    val subtitle: String,
    val isRecommended: Boolean,
)

@Serializable
data class FirstDoseRecommendation(
    val recommendedSlot: FirstDoseSlot,
    val showProximityTooltip: Boolean,
    val tooltipMessage: String?,
    val options: List<FirstDoseOption>,
)

@Serializable
sealed interface DoseRecurrence {
    @Serializable
    data object Daily : DoseRecurrence

    /** Sunday = 0 .. Saturday = 6 */
    @Serializable
    data class Weekly(val weekdays: Set<Int>) : DoseRecurrence

    /** Every [intervalDays] days starting from start date (2..30). */
    @Serializable
    data class IntervalDays(val intervalDays: Int) : DoseRecurrence
}

@Serializable
data class CustomScheduleSpec(
    val startDayOffset: Int = 0,
    val dailyTimesMinuteOfDay: List<Int> = listOf(
        clockTime(8).inWholeMinutes.toInt(),
        clockTime(12, 30).inWholeMinutes.toInt(),
        clockTime(18, 30).inWholeMinutes.toInt(),
    ),
    val totalDays: Int = 3,
    val recurrence: DoseRecurrence = DoseRecurrence.Daily,
) {
    val dailyCount: Int get() = dailyTimesMinuteOfDay.size.coerceIn(1, MAX_DAILY_COUNT)
    val totalDoses: Int
        get() {
            val safeDays = totalDays.coerceIn(1, MAX_TOTAL_DAYS)
            val activeDays = when (val r = recurrence) {
                DoseRecurrence.Daily -> safeDays
                is DoseRecurrence.IntervalDays -> {
                    val step = r.intervalDays.coerceIn(MIN_INTERVAL_DAYS, MAX_INTERVAL_DAYS)
                    ((safeDays - 1) / step) + 1
                }
                is DoseRecurrence.Weekly -> {
                    val daysPerWeek = r.weekdays.count { it in 0..6 }.coerceIn(1, 7)
                    val fullWeeks = safeDays / 7
                    val rem = safeDays % 7
                    (fullWeeks * daysPerWeek + minOf(rem, daysPerWeek)).coerceAtLeast(1)
                }
            }
            return (dailyCount * activeDays).coerceAtLeast(1)
        }

    companion object {
        const val MAX_DAILY_COUNT = 6
        const val MAX_TOTAL_DAYS = 365
        const val MAX_START_DAY_OFFSET = 60
        const val MIN_INTERVAL_DAYS = 2
        const val MAX_INTERVAL_DAYS = 30
    }
}

@Serializable
data class DoseAlarmPlan(
    val firstSlot: FirstDoseSlot,
    val totalDoses: Int,
    val dailyCount: Int,
    val alarmEpochMinutes: List<EpochMinute>,
    val firstDoseLabel: String,
    val completionLabel: String,
)

@Serializable
data class BagFolder(
    val id: FolderId,
    val name: String,
    val sortOrder: Int = 0,
    val createdAt: EpochMinute = EpochMinute(0L),
)

@Serializable
data class ActiveMedication(
    val id: MedicationId,
    val drug: DrugSummary,
    val schedule: DosageSchedule,
    val syncedAt: EpochMinute = EpochMinute(0L),
    val prescriptionId: PrescriptionId = PrescriptionId(""),
    val mealRelation: String = "식후 30분",
    val bagTitle: String = "",
    val cardGroupId: CardGroupId = CardGroupId(""),
    val folderId: FolderId? = null,
    val originalFolderId: FolderId? = null,
    val sortOrder: Int = 0,
    val lastTakenAt: EpochMinute? = null,
    val completedAt: EpochMinute? = null,
) {
    val effectivePrescriptionId: PrescriptionId
        get() = if (prescriptionId.isNotBlank()) prescriptionId else PrescriptionId(id.value)

    val effectiveCardGroupId: CardGroupId
        get() = if (cardGroupId.isNotBlank()) cardGroupId else CardGroupId(effectivePrescriptionId.value)

    val scheduledOrNull: DosageSchedule.Scheduled?
        get() = schedule as? DosageSchedule.Scheduled

    val isScheduled: Boolean
        get() = schedule is DosageSchedule.Scheduled

    val isCompleted: Boolean
        get() = completedAt != null ||
            (schedule is DosageSchedule.Scheduled && schedule.totalDoses > 0 && schedule.remainingDoses <= 0)
}

@Serializable
enum class DoseScheduleStatus {
    PENDING,
    TAKEN,
}

@Serializable
data class DoseScheduleRecord(
    val id: ScheduleId,
    val prescriptionId: PrescriptionId,
    val doseNumber: Int,
    val totalDoses: Int,
    val dailyCount: Int,
    val mealRelation: String = "식후 30분",
    val scheduledAt: EpochMinute,
    val status: DoseScheduleStatus = DoseScheduleStatus.PENDING,
    val takenAt: EpochMinute? = null,
)

@Serializable
data class DoseTimelineSlot(
    val scheduledAt: EpochMinute,
    val schedules: List<DoseScheduleRecord>,
    val drugs: List<DrugSummary>,
) {
    val isAllTaken: Boolean
        get() = schedules.isNotEmpty() && schedules.all { it.status == DoseScheduleStatus.TAKEN }
    val latestTakenAt: EpochMinute?
        get() = schedules.mapNotNull { it.takenAt }.maxOrNull()
}

data class DoseTimelineWindow(
    val slots: List<DoseTimelineSlot>,
    val hasMoreOlder: Boolean,
    val hasMoreNewer: Boolean,
)

data class TakeDoseOutcome(
    val shiftedAlarms: Map<PrescriptionId, EpochMinute> = emptyMap(),
    val takenScheduleCount: Int = 0,
) {
    val shiftedAlarm: Boolean
        get() = shiftedAlarms.isNotEmpty()
}

enum class BagScanStage {
    INITIAL,
    DEEP_REANALYSIS,
}

open class BagScanError(
    val errorCode: String,
    val userMessage: String,
    val isSystemFailure: Boolean = true,
    cause: Throwable? = null,
) : Exception(userMessage, cause)

@Serializable
data class ScanClassificationDiagnostics(
    val modelUsed: String = "",
    val rawCandidateCount: Int = 0,
    val acceptedCount: Int = 0,
    val droppedCautionCount: Int = 0,
    val droppedUngroundedCount: Int = 0,
    val mfdsMatchedCount: Int = 0,
    val unmatchedFallbackCount: Int = 0,
    val mfdsBrandMismatchBlockedCount: Int = 0,
    val pillImageCount: Int = 0,
    val nonPillFormCount: Int = 0,
    val mfdsTimeoutCount: Int = 0,
    val latencyMs: Long = 0L,
)

@Serializable
data class ScannedPrescription(
    val drugs: List<DrugSummary>,
    val dailyCount: Int,
    val totalDays: Int,
    val mealRelation: String = "식후 30분",
    val diagnostics: ScanClassificationDiagnostics? = null,
) {
    val totalDoses: Int get() = (dailyCount * totalDays).coerceAtLeast(1)
}
