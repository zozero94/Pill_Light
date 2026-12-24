package zero.friends.pilllight.core.model

import kotlinx.serialization.Serializable

@Serializable
data class DrugSummary(
    val itemSeq: String,
    val name: String,
    val ingredientCode: String,
    val ingredientName: String,
    val efficacyGroup: String,
    val oneLineEfficacy: String,
    val cautionTag: String? = null,
    val isExtendedRelease: Boolean = false,
    val pillImageUrl: String? = null,
    val catalogRevision: String? = null,
)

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
)

@Serializable
data class ScannedPrescription(
    val drugs: List<DrugSummary>,
    val dailyCount: Int,
    val totalDays: Int,
    val mealRelation: String = "식후 30분",
) {
    val totalDoses: Int get() = (dailyCount * totalDays).coerceAtLeast(1)
}
