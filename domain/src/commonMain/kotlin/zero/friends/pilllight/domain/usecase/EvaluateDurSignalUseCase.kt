package zero.friends.pilllight.domain.usecase

import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.DurAlert
import zero.friends.pilllight.core.model.DurAlertType
import zero.friends.pilllight.core.model.DurCheckResult
import zero.friends.pilllight.core.model.DurSignal
import zero.friends.pilllight.domain.repository.DrugCatalogRepository

class EvaluateDurSignalUseCase(
    private val drugCatalogRepository: DrugCatalogRepository,
) {
    suspend operator fun invoke(
        newDrugs: List<DrugSummary>,
        existingDrugs: List<DrugSummary>,
    ): DurCheckResult {
        val contraindications = drugCatalogRepository.getContraindicationPairs()
        val alerts = mutableListOf<DurAlert>()

        fun isContraindicated(codeA: String, codeB: String): Boolean =
            (codeA to codeB) in contraindications || (codeB to codeA) in contraindications

        // Compare each new drug against existing active medications/supplements
        for (newDrug in newDrugs) {
            for (existing in existingDrugs) {
                when {
                    isContraindicated(newDrug.ingredientCode, existing.ingredientCode) -> {
                        alerts += DurAlert(
                            type = DurAlertType.CONTRAINDICATION,
                            severity = DurSignal.DANGER,
                            newDrugName = newDrug.name,
                            conflictingDrugName = existing.name,
                            reason = "함께 드시면 부작용 위험이 커지는 병용금기 조합이에요",
                            newDrugItemSeq = newDrug.itemSeq,
                            newDrugIngredientName = newDrug.ingredientName,
                            conflictingDrugItemSeq = existing.itemSeq,
                            conflictingDrugIngredientName = existing.ingredientName,
                            isIntraPrescription = false,
                        )
                    }

                    hasOverlappingIngredient(newDrug, existing) -> {
                        val overlappedIngredient = findOverlappingIngredientName(newDrug, existing)
                            ?: newDrug.ingredientName
                        alerts += DurAlert(
                            type = DurAlertType.INGREDIENT_DUPLICATE,
                            severity = DurSignal.WARN,
                            newDrugName = newDrug.name,
                            conflictingDrugName = existing.name,
                            reason = "$overlappedIngredient 성분이 겹쳐요. 처방약을 드시는 동안 기존 약은 잠시 멈춰주세요",
                            newDrugItemSeq = newDrug.itemSeq,
                            newDrugIngredientName = newDrug.ingredientName,
                            conflictingDrugItemSeq = existing.itemSeq,
                            conflictingDrugIngredientName = existing.ingredientName,
                            isIntraPrescription = false,
                        )
                    }

                    newDrug.efficacyGroup.isNotBlank() &&
                        newDrug.efficacyGroup == existing.efficacyGroup &&
                        !shouldSkipMucolyticEfficacyDuplicate(newDrug, existing) -> {
                        alerts += DurAlert(
                            type = DurAlertType.EFFICACY_DUPLICATE,
                            severity = DurSignal.WARN,
                            newDrugName = newDrug.name,
                            conflictingDrugName = existing.name,
                            reason = "같은 계열(${newDrug.efficacyGroup}) 약이에요. 함께 처방받은 경우 단기 병용할 수 있지만, 졸음 등 부작용이 겹치지 않는지 살펴주세요",
                            newDrugItemSeq = newDrug.itemSeq,
                            newDrugIngredientName = newDrug.ingredientName,
                            conflictingDrugItemSeq = existing.itemSeq,
                            conflictingDrugIngredientName = existing.ingredientName,
                            isIntraPrescription = false,
                        )
                    }
                }
            }
        }

        // Also check within the newly scanned bag itself
        for (i in newDrugs.indices) {
            for (j in i + 1 until newDrugs.size) {
                val a = newDrugs[i]
                val b = newDrugs[j]
                if (isContraindicated(a.ingredientCode, b.ingredientCode)) {
                    alerts += DurAlert(
                        type = DurAlertType.CONTRAINDICATION,
                        severity = DurSignal.DANGER,
                        newDrugName = a.name,
                        conflictingDrugName = b.name,
                        reason = "처방전 내 병용금기 조합이 감지되었어요",
                        newDrugItemSeq = a.itemSeq,
                        newDrugIngredientName = a.ingredientName,
                        conflictingDrugItemSeq = b.itemSeq,
                        conflictingDrugIngredientName = b.ingredientName,
                        isIntraPrescription = true,
                    )
                }
            }
        }

        val sortedAlerts = alerts.sortedBy {
            when (it.severity) {
                DurSignal.DANGER -> 0
                DurSignal.WARN -> 1
                DurSignal.SAFE -> 2
            }
        }

        val overall = when {
            sortedAlerts.any { it.severity == DurSignal.DANGER } -> DurSignal.DANGER
            sortedAlerts.any { it.severity == DurSignal.WARN } -> DurSignal.WARN
            else -> DurSignal.SAFE
        }

        return DurCheckResult(overallSignal = overall, alerts = sortedAlerts)
    }

    private fun hasOverlappingIngredient(a: DrugSummary, b: DrugSummary): Boolean {
        if (a.ingredientCode == b.ingredientCode) return true
        val tokensA = extractIngredientTokens(a)
        if (tokensA.isEmpty()) return false
        val tokensB = extractIngredientTokens(b)
        return tokensA.any { it in tokensB }
    }

    private fun findOverlappingIngredientName(a: DrugSummary, b: DrugSummary): String? {
        if (a.ingredientCode == b.ingredientCode) return a.ingredientName
        val tokensB = extractIngredientTokens(b)
        return a.ingredientName
            .split(INGREDIENT_SPLIT_REGEX)
            .map { it.trim() }
            .firstOrNull { raw ->
                val normalized = normalizeIngredientToken(raw)
                normalized.length >= 2 && normalized in tokensB
            }
    }

    private fun extractIngredientTokens(drug: DrugSummary): Set<String> =
        drug.ingredientName
            .split(INGREDIENT_SPLIT_REGEX)
            .map(::normalizeIngredientToken)
            .filter { it.length >= 2 }
            .toSet()

    private fun normalizeIngredientToken(raw: String): String =
        raw.replace(INGREDIENT_NORMALIZE_REGEX, "").lowercase()

    private fun isMucolyticDrug(drug: DrugSummary): Boolean {
        val haystack = "${drug.ingredientName} ${drug.name}"
            .replace(INGREDIENT_NORMALIZE_REGEX, "")
            .lowercase()
        return MUCOLYTIC_INGREDIENTS.any { token -> haystack.contains(token) }
    }

    private fun shouldSkipMucolyticEfficacyDuplicate(a: DrugSummary, b: DrugSummary): Boolean {
        if (a.efficacyGroup !in MUCOLYTIC_BROAD_GROUPS) return false
        return isMucolyticDrug(a) || isMucolyticDrug(b)
    }

    private companion object {
        val INGREDIENT_SPLIT_REGEX = Regex("[,·/+;]")
        val INGREDIENT_NORMALIZE_REGEX = Regex("[\\s()_-]")
        val MUCOLYTIC_BROAD_GROUPS = setOf("진해거담제", "호흡기관용약")
        val MUCOLYTIC_INGREDIENTS = setOf(
            "아세틸시스테인",
            "에르도스테인",
            "카르보시스테인",
            "암브록솔",
            "브롬헥신",
            "소브레롤",
            "acetylcysteine",
            "erdosteine",
            "carbocisteine",
            "ambroxol",
            "bromhexine",
            "sobreol",
        )
    }
}
