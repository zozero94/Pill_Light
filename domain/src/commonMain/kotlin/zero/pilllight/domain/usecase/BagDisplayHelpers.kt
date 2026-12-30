package zero.pilllight.domain.usecase

import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.PrescriptionId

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
): Boolean = isDuplicateDrugFields(
    existingPairs = existingDrugs.map { it.itemSeq.value to it.name },
    candidateItemSeq = candidate.itemSeq.value,
    candidateName = candidate.name,
)

private val CONSECUTIVE_WHITESPACE_REGEX = Regex("\\s+")

internal fun normalizeDrugNameForComparison(name: String): String =
    name.trim().replace(CONSECUTIVE_WHITESPACE_REGEX, " ").lowercase()

fun isDuplicateDrugFields(
    existingDrugs: List<BagDrugRef>,
    candidateItemSeq: ItemSeq,
    candidateName: String,
): Boolean {
    val normalizedCandidateName = normalizeDrugNameForComparison(candidateName)
    val trimmedItemSeq = candidateItemSeq.value.trim()
    return existingDrugs.any { existing ->
        (trimmedItemSeq.isNotEmpty() && existing.itemSeq.value.trim() == trimmedItemSeq) ||
            normalizeDrugNameForComparison(existing.name) == normalizedCandidateName
    }
}

fun isDuplicateDrugFields(
    existingPairs: List<Pair<String, String>>,
    candidateItemSeq: String,
    candidateName: String,
): Boolean {
    val normalizedCandidateName = normalizeDrugNameForComparison(candidateName)
    val trimmedItemSeq = candidateItemSeq.trim()
    return existingPairs.any { (existingSeq, existingName) ->
        (trimmedItemSeq.isNotEmpty() && existingSeq.trim() == trimmedItemSeq) ||
            normalizeDrugNameForComparison(existingName) == normalizedCandidateName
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

fun formatCombinedBagTitle(
    prescriptionIds: List<PrescriptionId>,
    medsByPrescription: Map<PrescriptionId, List<ActiveMedication>>,
    fallbackTitle: String = "",
): String {
    val bagTitles = prescriptionIds
        .mapNotNull { rxId ->
            medsByPrescription[rxId]
                ?.takeIf { it.isNotEmpty() }
                ?.let(::resolveDefaultBagTitle)
        }
        .filter { it.isNotBlank() }
        .distinct()
    return when {
        bagTitles.isEmpty() -> fallbackTitle
        bagTitles.size <= 2 -> bagTitles.joinToString(" + ")
        else -> "${bagTitles[0]} 외 ${bagTitles.size - 1}개 약봉투"
    }
}
