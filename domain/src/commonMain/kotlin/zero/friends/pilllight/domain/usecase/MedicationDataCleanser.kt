package zero.friends.pilllight.domain.usecase

import zero.friends.pilllight.core.model.DrugSummary

object MedicationDataCleanser {
    val LEGACY_BROAD_EFFICACY_GROUPS: Set<String> = setOf(
        "호흡기관용약",
        "기타의 호흡기관용약",
        "기타의 중추신경용약",
        "기타의 순환계용약",
        "기타의 소화기관용약",
    )

    fun needsEfficacyCleansing(drug: DrugSummary): Boolean =
        drug.efficacyGroup.trim() in LEGACY_BROAD_EFFICACY_GROUPS

    fun cleanseLocally(drug: DrugSummary): DrugSummary =
        if (needsEfficacyCleansing(drug)) {
            drug.copy(efficacyGroup = "")
        } else {
            drug
        }

    fun mergeRefreshedMetadata(current: DrugSummary, refreshed: DrugSummary): DrugSummary {
        val hasVerifiedRemoteIngredient =
            refreshed.ingredientCode.isNotBlank() &&
                !refreshed.ingredientCode.startsWith("MFDS_") &&
                !refreshed.ingredientCode.startsWith("OCR_")
        val nextEfficacyGroup = when {
            needsEfficacyCleansing(refreshed) -> ""
            refreshed.efficacyGroup.isNotBlank() -> refreshed.efficacyGroup.trim()
            needsEfficacyCleansing(current) -> ""
            else -> current.efficacyGroup
        }
        return current.copy(
            ingredientCode = if (hasVerifiedRemoteIngredient) refreshed.ingredientCode else current.ingredientCode,
            ingredientName = if (hasVerifiedRemoteIngredient && refreshed.ingredientName.isNotBlank()) {
                refreshed.ingredientName
            } else {
                current.ingredientName
            },
            efficacyGroup = nextEfficacyGroup,
            pillImageUrl = current.pillImageUrl?.takeIf { it.isNotBlank() } ?: refreshed.pillImageUrl,
            catalogRevision = current.catalogRevision ?: refreshed.catalogRevision,
        )
    }
}
