package zero.friends.pilllight.domain.usecase

import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DrugSummary

const val DEFAULT_COLLAPSED_DRUG_LIMIT = 3

fun hiddenCollapsedItemCount(
    totalCount: Int,
    limit: Int = DEFAULT_COLLAPSED_DRUG_LIMIT,
): Int = (totalCount - limit).coerceAtLeast(0)

fun <T> visibleCollapsedItems(
    items: List<T>,
    expanded: Boolean,
    limit: Int = DEFAULT_COLLAPSED_DRUG_LIMIT,
): List<T> = if (expanded || items.size <= limit) {
    items
} else {
    items.subList(0, limit)
}

fun isDuplicateDrugInBag(
    existingDrugs: List<DrugSummary>,
    candidate: DrugSummary,
): Boolean {
    val normalizedCandidateName = candidate.name.trim().lowercase()
    val candidateItemSeq = candidate.itemSeq.value.trim()
    return existingDrugs.any { existing ->
        (candidateItemSeq.isNotEmpty() && existing.itemSeq.value.trim() == candidateItemSeq) ||
            existing.name.trim().lowercase() == normalizedCandidateName
    }
}

fun resolveDefaultBagTitle(rxMeds: List<ActiveMedication>): String {
    if (rxMeds.isEmpty()) return ""
    val explicit = rxMeds.firstOrNull { it.bagTitle.isNotBlank() }?.bagTitle?.trim()
    if (!explicit.isNullOrEmpty()) return explicit
    val first = rxMeds.first()
    return when {
        !first.isScheduled -> "${first.drug.efficacyGroup.ifBlank { "상비" }} 상비약"
        first.drug.efficacyGroup == "영양제" -> "매일 영양제"
        rxMeds.size == 1 -> first.drug.name.trim().ifBlank { "처방 약봉투" }
        first.drug.efficacyGroup.isNotBlank() -> "${first.drug.efficacyGroup} 약봉투"
        first.drug.name.isNotBlank() -> "${first.drug.name.trim()} 외 ${rxMeds.size - 1}종"
        else -> "처방 약봉투"
    }
}
