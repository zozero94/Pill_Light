package zero.friends.pilllight.core.model

import kotlinx.serialization.Serializable

@Serializable
data class DrugSummary(
    val itemSeq: String,
    val name: String,
    val ingredientCode: String = "",
    val ingredientName: String = "",
    val efficacyGroup: String = "",
    val oneLineEfficacy: String = "",
    val cautionTag: String? = null,
    val isExtendedRelease: Boolean = false,
    val pillImageUrl: String? = null,
    val catalogRevision: String? = null,
) {
    val isMfdsVerified: Boolean
        get() = itemSeq.isNotBlank() && !itemSeq.startsWith("ocr_")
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
    val newDrugItemSeq: String = "",
    val newDrugIngredientName: String = "",
    val conflictingDrugItemSeq: String = "",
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
data class DoseAlarmPlan(
    val firstSlot: FirstDoseSlot,
    val totalDoses: Int,
    val dailyCount: Int,
    val alarmEpochMinutes: List<Long>,
    val firstDoseLabel: String,
    val completionLabel: String,
)

@Serializable
data class ActiveMedication(
    val id: String,
    val drug: DrugSummary,
    val remainingDoses: Int,
    val totalDoses: Int,
    val dailyCount: Int,
    val nextAlarmEpochMinute: Long,
    val syncedAtEpochMinute: Long = 0L,
    val prescriptionId: String = "",
    val mealRelation: String = "식후 30분",
) {
    val effectivePrescriptionId: String
        get() = prescriptionId.ifBlank { id }
}

@Serializable
enum class DoseScheduleStatus {
    PENDING,
    TAKEN,
}

@Serializable
data class DoseScheduleRecord(
    val id: String,
    val prescriptionId: String,
    val doseNumber: Int,
    val totalDoses: Int,
    val dailyCount: Int,
    val mealRelation: String = "식후 30분",
    val scheduledEpochMinute: Long,
    val status: DoseScheduleStatus = DoseScheduleStatus.PENDING,
    val takenAtEpochMinute: Long? = null,
)

@Serializable
data class DoseTimelineSlot(
    val scheduledEpochMinute: Long,
    val schedules: List<DoseScheduleRecord>,
    val drugs: List<DrugSummary>,
) {
    val isAllTaken: Boolean
        get() = schedules.isNotEmpty() && schedules.all { it.status == DoseScheduleStatus.TAKEN }
    val latestTakenAtEpochMinute: Long?
        get() = schedules.mapNotNull { it.takenAtEpochMinute }.maxOrNull()
}

data class DoseTimelineWindow(
    val slots: List<DoseTimelineSlot>,
    val hasMoreOlder: Boolean,
    val hasMoreNewer: Boolean,
)

data class TakeDoseOutcome(
    val shiftedAlarms: Map<String, Long> = emptyMap(),
    val takenScheduleCount: Int = 0,
) {
    val shiftedAlarm: Boolean
        get() = shiftedAlarms.isNotEmpty()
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
