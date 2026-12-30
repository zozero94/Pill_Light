package zero.pilllight.core.model

import kotlin.jvm.JvmInline
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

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
    data object ManualCustom : DrugOrigin

    companion object {
        private const val OCR_FALLBACK_PREFIX = "ocr_"
        private const val HTFS_PREFIX = "HTFS_"
        const val MANUAL_CUSTOM_PREFIX = "manual_"

        fun fromItemSeq(itemSeq: ItemSeq): DrugOrigin {
            val raw = itemSeq.value.trim()
            return when {
                raw.isBlank() || raw.startsWith(OCR_FALLBACK_PREFIX, ignoreCase = true) -> UnverifiedOcr
                raw.startsWith(MANUAL_CUSTOM_PREFIX, ignoreCase = true) -> ManualCustom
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
        get() = origin == DrugOrigin.MfdsVerified || origin == DrugOrigin.HealthFunctionalFood

    val isManualCustom: Boolean
        get() = origin == DrugOrigin.ManualCustom

    val isUnverifiedOcr: Boolean
        get() = origin == DrugOrigin.UnverifiedOcr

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

    companion object {
        fun manualCustom(name: String, token: String): DrugSummary = DrugSummary(
            itemSeq = ItemSeq("${DrugOrigin.MANUAL_CUSTOM_PREFIX}$token"),
            name = name.trim(),
            ingredientCode = IngredientCode(""),
            ingredientName = "",
            efficacyGroup = "",
            oneLineEfficacy = "직접 입력한 약",
            drugClass = "직접 입력",
        )

        private val DOSAGE_SUFFIX_REGEX = Regex(
            "(?:(?<![A-Za-z0-9])\\d+(?:\\.\\d+)?(?:\\s*/\\s*\\d+(?:\\.\\d+)?)*\\s*(?:mg|mcg|g|ml|iu|%|밀리리터|밀리그램|밀리그람|밀리그|밀리리|밀리|밀(?=\\s*$)|그램|그람|정|캡슐|포|회)(?:\\s*/\\s*\\d*(?:\\.\\d+)?\\s*(?:mg|mcg|g|ml|iu|%|밀리리터|밀리그램|밀리그람|밀리그|밀리리|밀리|밀(?=\\s*$)|그램|그람|정|캡슐|포)?)?|\\d+(?:\\.\\d+)?(?:\\s*/\\s*\\d+(?:\\.\\d+)?)+)",
            RegexOption.IGNORE_CASE,
        )
        private val TRAILING_BARE_FORM_DOSAGE_REGEX = Regex(
            "(정|트로키제|트로키|캡슐|캅셀|시럽|현탁액|내복액|점비액|점안액|점안제|점이액|비강분무액|비강분무제|분무액|흡입액|가글액|외용액|주사액|주사제|주사|주|엘릭서|과립|세립|산제|카타플라스마|플라스타|프라스타|연고|크림|패취|패치|좌제|좌약|가글|액|겔)\\s*\\d+(?:\\.\\d+)?(?:\\s*/\\s*\\d*(?:\\.\\d+)?)*\\s*$",
        )
        private val NON_PILL_FORM_REGEX = Regex(
            "(건조시럽|시럽|현탁액|과립|세립|연고|크림|점안액|점안제|점이액|점비액|비강분무액|비강분무제|분무액|흡입액|가글액|엘릭서|카타플라스마|플라스타|프라스타|패취|패치|주사액|주사제|주사|주|로션|외용액|산제|좌제|좌약|가글|액|산|겔)$",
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

sealed interface AddDrugToBagOutcome {
    data object Added : AddDrugToBagOutcome
    data object AlreadyExists : AddDrugToBagOutcome
    data object BagNotFound : AddDrugToBagOutcome
}

sealed interface RemoveDrugFromBagOutcome {
    data class Removed(
        val prescriptionEmptied: Boolean,
        val unmergedRemainingBag: Boolean = false,
    ) : RemoveDrugFromBagOutcome
    data object BagDeleted : RemoveDrugFromBagOutcome
    data object NotFound : RemoveDrugFromBagOutcome
}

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
sealed interface BagDetailTarget {
    val storageKey: String

    @Serializable
    @SerialName("active_group")
    data class ActiveGroup(val cardGroupId: CardGroupId) : BagDetailTarget {
        override val storageKey: String get() = "active:${cardGroupId.value}"
    }

    @Serializable
    @SerialName("completed_bag")
    data class CompletedBag(val prescriptionId: PrescriptionId) : BagDetailTarget {
        override val storageKey: String get() = "completed:${prescriptionId.value}"
    }

    fun matches(med: ActiveMedication): Boolean = when (this) {
        is ActiveGroup -> !med.isCompleted && med.effectiveCardGroupId == cardGroupId
        is CompletedBag -> med.isCompleted && med.effectivePrescriptionId == prescriptionId
    }
}

sealed interface RestoreBagSchedule {
    val mealRelation: String
    val scheduleSpec: CustomScheduleSpec?

    data class AsNeeded(
        override val mealRelation: String = "필요시 복용",
        override val scheduleSpec: CustomScheduleSpec? = null,
    ) : RestoreBagSchedule

    data class Scheduled(
        val alarmEpochMinutes: List<EpochMinute>,
        val dailyCount: Int,
        val totalDoses: Int,
        val startingDoseNumber: Int = 1,
        override val mealRelation: String = "식후 30분",
        override val scheduleSpec: CustomScheduleSpec? = null,
    ) : RestoreBagSchedule
}

@Serializable
sealed interface DoseRecurrence {
    @Serializable
    @SerialName("daily")
    data object Daily : DoseRecurrence

    /** Sunday = 0 .. Saturday = 6 */
    @Serializable
    @SerialName("weekly")
    data class Weekly(val weekdays: Set<Int> = emptySet()) : DoseRecurrence

    /** Every [intervalDays] days starting from start date (2..30). */
    @Serializable
    @SerialName("interval_days")
    data class IntervalDays(val intervalDays: Int = 2) : DoseRecurrence
}

@Serializable
sealed interface ScheduleDuration {
    @Serializable
    @SerialName("fixed_days")
    data class FixedDays(val days: Int) : ScheduleDuration

    @Serializable
    @SerialName("unlimited")
    data object Unlimited : ScheduleDuration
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
    val duration: ScheduleDuration? = null,
) {
    val effectiveDuration: ScheduleDuration
        get() = duration ?: ScheduleDuration.FixedDays(totalDays.coerceIn(1, MAX_TOTAL_DAYS))

    val isUnlimited: Boolean
        get() = effectiveDuration is ScheduleDuration.Unlimited

    val effectiveFixedDays: Int
        get() = (effectiveDuration as? ScheduleDuration.FixedDays)?.days?.coerceIn(1, MAX_TOTAL_DAYS)
            ?: totalDays.coerceIn(1, MAX_TOTAL_DAYS)

    val dailyCount: Int
        get() = dailyTimesMinuteOfDay
            .distinct()
            .size
            .coerceIn(1, MAX_DAILY_COUNT)

    /** Use [evaluateWindowPreview] when [todayEpochDay] is available for exact weekday matching. */
    val totalDoses: Int
        get() = if (isUnlimited) 0 else evaluateWindowPreview(todayEpochDay = 0L).totalDoses

    companion object {
        const val MAX_DAILY_COUNT = 6
        const val MAX_TOTAL_DAYS = 365
        const val MAX_START_DAY_OFFSET = 60
        const val MIN_INTERVAL_DAYS = 2
        const val MAX_INTERVAL_DAYS = 30
        const val UNLIMITED_ROLLING_HORIZON_DAYS = 90
        const val UNLIMITED_REFILL_THRESHOLD_DAYS = 45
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
    val customScheduleSpec: CustomScheduleSpec? = null,
) {
    val effectivePrescriptionId: PrescriptionId
        get() = if (prescriptionId.isNotBlank()) prescriptionId else PrescriptionId(id.value)

    val effectiveCardGroupId: CardGroupId
        get() = if (cardGroupId.isNotBlank()) cardGroupId else CardGroupId(effectivePrescriptionId.value)

    val scheduledOrNull: DosageSchedule.Scheduled?
        get() = schedule as? DosageSchedule.Scheduled

    val isScheduled: Boolean
        get() = schedule is DosageSchedule.Scheduled

    val isUnlimitedSchedule: Boolean
        get() = schedule is DosageSchedule.Scheduled &&
            (schedule.totalDoses <= 0 || customScheduleSpec?.isUnlimited == true)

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

data class UntakeDoseOutcome(
    val restoredNextAlarms: Map<PrescriptionId, EpochMinute> = emptyMap(),
    val revertedScheduleCount: Int = 0,
) {
    val didRevert: Boolean
        get() = revertedScheduleCount > 0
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
data class BagDrugRef(
    val itemSeq: ItemSeq,
    val name: String,
)

@Serializable
data class ScannedDrugDosage(
    val itemSeq: ItemSeq,
    val dailyCount: Int? = null,
    val totalDays: Int? = null,
) {
    fun normalizedOrNull(): ScannedDrugDosage? {
        if (itemSeq.isBlank()) return null
        val safeDaily = dailyCount?.takeIf { it in 1..CustomScheduleSpec.MAX_DAILY_COUNT }
        val safeDays = totalDays?.takeIf { it in 1..CustomScheduleSpec.MAX_TOTAL_DAYS }
        if (safeDaily == null && safeDays == null) return null
        if (safeDaily == dailyCount && safeDays == totalDays) return this
        return ScannedDrugDosage(itemSeq = itemSeq, dailyCount = safeDaily, totalDays = safeDays)
    }
}

class CapturedBagImage(val bytes: ByteArray) {
    private val cachedHashCode: Int by lazy(LazyThreadSafetyMode.NONE) {
        bytes.contentHashCode()
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is CapturedBagImage && bytes.contentEquals(other.bytes))

    override fun hashCode(): Int = cachedHashCode

    override fun toString(): String = "CapturedBagImage(size=${bytes.size})"
}

@Serializable
data class ScannedPrescription(
    val drugs: List<DrugSummary>,
    val dailyCount: Int,
    val totalDays: Int,
    val mealRelation: String = "식후 30분",
    val diagnostics: ScanClassificationDiagnostics? = null,
    val drugDosages: List<ScannedDrugDosage> = emptyList(),
    val headerDailyCount: Int = dailyCount,
    val headerTotalDays: Int = totalDays,
    @Transient
    val capturedBagImage: CapturedBagImage? = null,
) {
    val totalDoses: Int get() = (dailyCount * totalDays).coerceAtLeast(1)

    fun representativeScheduleFor(targetDrugs: List<DrugSummary> = drugs): Pair<Int, Int> {
        val safeFallbackDaily = headerDailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
        val safeFallbackDays = headerTotalDays.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS)
        if (targetDrugs.isEmpty() || drugDosages.isEmpty()) {
            return safeFallbackDaily to safeFallbackDays
        }
        val targetSeqs = targetDrugs.mapTo(HashSet()) { it.itemSeq }
        val seen = HashSet<ItemSeq>()
        val filteredDosages = buildList {
            for (raw in drugDosages) {
                val normalized = raw.normalizedOrNull() ?: continue
                if (normalized.itemSeq in targetSeqs && seen.add(normalized.itemSeq)) {
                    add(normalized)
                }
            }
        }
        return resolveRepresentativeSchedule(
            drugs = targetDrugs,
            dosages = filteredDosages,
            fallbackDaily = safeFallbackDaily,
            fallbackDays = safeFallbackDays,
        )
    }

    fun hasMixedDrugDosages(targetDrugs: List<DrugSummary> = drugs): Boolean {
        if (targetDrugs.size < 2 || drugDosages.isEmpty()) return false
        val targetSeqs = targetDrugs.mapTo(HashSet()) { it.itemSeq }
        val seen = HashSet<ItemSeq>()
        var matchedCount = 0
        var firstDaily: Int? = null
        var firstDays: Int? = null
        var matchedDosages: MutableList<ScannedDrugDosage>? = null

        for (raw in drugDosages) {
            val normalized = raw.normalizedOrNull() ?: continue
            if (normalized.itemSeq !in targetSeqs || !seen.add(normalized.itemSeq)) continue
            matchedCount += 1
            val daily = normalized.dailyCount
            val days = normalized.totalDays
            if (daily != null) {
                if (firstDaily == null) {
                    firstDaily = daily
                } else if (daily != firstDaily) {
                    return true
                }
            }
            if (days != null) {
                if (firstDays == null) {
                    firstDays = days
                } else if (days != firstDays) {
                    return true
                }
            }
            if (matchedDosages == null) matchedDosages = ArrayList(targetDrugs.size)
            matchedDosages.add(normalized)
        }

        if (matchedCount == 0 || matchedCount >= targetDrugs.size) return false
        val (repDaily, repDays) = resolveRepresentativeSchedule(
            drugs = targetDrugs,
            dosages = matchedDosages.orEmpty(),
            fallbackDaily = headerDailyCount,
            fallbackDays = headerTotalDays,
        )
        return (firstDaily != null && firstDaily != repDaily) ||
            (firstDays != null && firstDays != repDays)
    }

    fun withUpdatedDrugs(
        updatedDrugs: List<DrugSummary>,
        replacedSeqPair: Pair<ItemSeq, ItemSeq>? = null,
    ): ScannedPrescription {
        val remappedDosages = if (drugDosages.isEmpty()) {
            emptyList()
        } else {
            val remainingSeqs = updatedDrugs.mapTo(HashSet()) { it.itemSeq }
            val hasExistingTargetDosage = replacedSeqPair != null &&
                replacedSeqPair.first != replacedSeqPair.second &&
                drugDosages.any { raw ->
                    val normalized = raw.normalizedOrNull()
                    normalized != null && normalized.itemSeq == replacedSeqPair.second
                }
            val seen = HashSet<ItemSeq>()
            buildList {
                for (raw in drugDosages) {
                    val normalized = raw.normalizedOrNull() ?: continue
                    val nextSeq = if (replacedSeqPair != null && normalized.itemSeq == replacedSeqPair.first) {
                        if (hasExistingTargetDosage) continue
                        replacedSeqPair.second
                    } else {
                        normalized.itemSeq
                    }
                    if (nextSeq in remainingSeqs && seen.add(nextSeq)) {
                        add(if (nextSeq == normalized.itemSeq) normalized else normalized.copy(itemSeq = nextSeq))
                    }
                }
            }
        }

        val (nextDaily, nextDays) = resolveRepresentativeSchedule(
            drugs = updatedDrugs,
            dosages = remappedDosages,
            fallbackDaily = headerDailyCount,
            fallbackDays = headerTotalDays,
        )

        return copy(
            drugs = updatedDrugs,
            dailyCount = nextDaily,
            totalDays = nextDays,
            drugDosages = remappedDosages,
            headerDailyCount = headerDailyCount,
            headerTotalDays = headerTotalDays,
        )
    }

    private companion object {
        data class PairKey(val daily: Int, val days: Int)
        data class GroupStat<T>(val key: T, var count: Int, var hasOral: Boolean)

        fun <T> pickBestGroup(
            entries: List<Pair<T, Boolean>>,
            isFallbackMatch: (T) -> Boolean,
            comparatorDesc: (T, T) -> Int,
        ): T {
            val stats = LinkedHashMap<T, GroupStat<T>>()
            for ((key, isOral) in entries) {
                val existing = stats[key]
                if (existing != null) {
                    existing.count += 1
                    if (isOral) existing.hasOral = true
                } else {
                    stats[key] = GroupStat(key = key, count = 1, hasOral = isOral)
                }
            }
            return stats.values.sortedWith(
                Comparator { a, b ->
                    if (a.hasOral != b.hasOral) return@Comparator if (a.hasOral) -1 else 1
                    val descOrder = comparatorDesc(a.key, b.key)
                    if (descOrder != 0) return@Comparator descOrder
                    if (b.count != a.count) return@Comparator b.count - a.count
                    val aMatches = isFallbackMatch(a.key)
                    val bMatches = isFallbackMatch(b.key)
                    if (aMatches != bMatches) return@Comparator if (aMatches) -1 else 1
                    0
                },
            ).first().key
        }

        fun resolveRepresentativeSchedule(
            drugs: List<DrugSummary>,
            dosages: List<ScannedDrugDosage>,
            fallbackDaily: Int,
            fallbackDays: Int,
        ): Pair<Int, Int> {
            val safeFallbackDaily = fallbackDaily.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
            val safeFallbackDays = fallbackDays.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS)
            if (dosages.isEmpty()) return safeFallbackDaily to safeFallbackDays

            val nonPillBySeq = drugs.associate { it.itemSeq to it.isNonPillDosageForm }
            val dosageSeqs = dosages.mapTo(HashSet()) { it.itemSeq }
            val unlabelledOralCount = drugs.count { drug ->
                !drug.isNonPillDosageForm && drug.itemSeq !in dosageSeqs
            }
            val explicitOralCount = dosages.count { item -> nonPillBySeq[item.itemSeq] != true }
            if (unlabelledOralCount > 0 && (explicitOralCount == 0 || unlabelledOralCount > dosages.size)) {
                return safeFallbackDaily to safeFallbackDays
            }

            val complete = buildList<Pair<PairKey, Boolean>> {
                for (item in dosages) {
                    val daily = item.dailyCount ?: continue
                    val days = item.totalDays ?: continue
                    add(PairKey(daily, days) to (nonPillBySeq[item.itemSeq] != true))
                }
            }
            if (complete.isNotEmpty() && (explicitOralCount == 0 || complete.any { it.second })) {
                val best = pickBestGroup(
                    entries = complete,
                    isFallbackMatch = { it.daily == safeFallbackDaily && it.days == safeFallbackDays },
                    comparatorDesc = { a, b ->
                        if (b.days != a.days) b.days - a.days else b.daily - a.daily
                    },
                )
                return best.daily to best.days
            }

            val dailyEntries = dosages.mapNotNull { item ->
                item.dailyCount?.let { it to (nonPillBySeq[item.itemSeq] != true) }
            }
            val dayEntries = dosages.mapNotNull { item ->
                item.totalDays?.let { it to (nonPillBySeq[item.itemSeq] != true) }
            }
            val bestDaily = if (dailyEntries.isNotEmpty()) {
                pickBestGroup(
                    entries = dailyEntries,
                    isFallbackMatch = { it == safeFallbackDaily },
                    comparatorDesc = { a, b -> b - a },
                )
            } else {
                safeFallbackDaily
            }
            val bestDays = if (dayEntries.isNotEmpty()) {
                pickBestGroup(
                    entries = dayEntries,
                    isFallbackMatch = { it == safeFallbackDays },
                    comparatorDesc = { a, b -> b - a },
                )
            } else {
                safeFallbackDays
            }
            return bestDaily to bestDays
        }
    }
}
