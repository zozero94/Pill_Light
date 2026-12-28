package zero.friends.pilllight.domain.usecase

import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.DurAlert
import zero.friends.pilllight.core.model.DurAlertType
import zero.friends.pilllight.core.model.DurCheckResult
import zero.friends.pilllight.core.model.DurSignal
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.domain.repository.DrugCatalogRepository

class EvaluateDurSignalUseCase(
    private val drugCatalogRepository: DrugCatalogRepository,
) {
    suspend operator fun invoke(
        newDrugs: List<DrugSummary>,
        existingDrugs: List<DrugSummary>,
    ): DurCheckResult {
        val contraindications = drugCatalogRepository.getContraindicationPairs()
        val contraindicationReasons = drugCatalogRepository.getContraindicationReasons()
        val alerts = mutableListOf<DurAlert>()

        fun normalizedPairKey(a: IngredientCode, b: IngredientCode): Pair<IngredientCode, IngredientCode> =
            if (a.value <= b.value) a to b else b to a

        fun findContraindicationReason(a: DrugSummary, b: DrugSummary): String? {
            val codesA = extractRealDurCodes(a.ingredientCode)
            val codesB = extractRealDurCodes(b.ingredientCode)
            if (codesA.isEmpty() || codesB.isEmpty()) return null
            for (codeA in codesA) {
                for (codeB in codesB) {
                    if (codeA == codeB) continue
                    val matched = (codeA to codeB) in contraindications || (codeB to codeA) in contraindications
                    if (!matched) continue
                    val reason = contraindicationReasons[normalizedPairKey(codeA, codeB)]?.trim()
                    if (!reason.isNullOrEmpty() && !reason.contains("함께 복용하면 안 돼요")) {
                        return reason
                    }
                    return ""
                }
            }
            return null
        }

        fun formatContraindicationMessage(base: String, detailReason: String): String =
            if (detailReason.isNotBlank()) "$base ($detailReason)" else base

        // Compare each new drug against existing active medications/supplements
        for (newDrug in newDrugs) {
            for (existing in existingDrugs) {
                val contraReason = findContraindicationReason(newDrug, existing)
                when {
                    contraReason != null -> {
                        alerts += DurAlert(
                            type = DurAlertType.CONTRAINDICATION,
                            severity = DurSignal.DANGER,
                            newDrugName = newDrug.name,
                            conflictingDrugName = existing.name,
                            reason = formatContraindicationMessage(
                                base = "함께 드시면 부작용 위험이 커지는 병용금기 조합이에요",
                                detailReason = contraReason,
                            ),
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
                        newDrug.efficacyGroup != "영양제" &&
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

        // Also check within the newly scanned/single bag itself (contraindications & exact ingredient duplicates; skip broad efficacy duplicates)
        for (i in newDrugs.indices) {
            for (j in i + 1 until newDrugs.size) {
                val a = newDrugs[i]
                val b = newDrugs[j]
                val contraReason = findContraindicationReason(a, b)
                if (contraReason != null) {
                    alerts += DurAlert(
                        type = DurAlertType.CONTRAINDICATION,
                        severity = DurSignal.DANGER,
                        newDrugName = a.name,
                        conflictingDrugName = b.name,
                        reason = formatContraindicationMessage(
                            base = "처방전 내 병용금기 조합이 감지되었어요",
                            detailReason = contraReason,
                        ),
                        newDrugItemSeq = a.itemSeq,
                        newDrugIngredientName = a.ingredientName,
                        conflictingDrugItemSeq = b.itemSeq,
                        conflictingDrugIngredientName = b.ingredientName,
                        isIntraPrescription = true,
                    )
                } else if (hasOverlappingIngredient(a, b)) {
                    val overlappedIngredient = findOverlappingIngredientName(a, b) ?: a.ingredientName
                    alerts += DurAlert(
                        type = DurAlertType.INGREDIENT_DUPLICATE,
                        severity = DurSignal.WARN,
                        newDrugName = a.name,
                        conflictingDrugName = b.name,
                        reason = "$overlappedIngredient 성분이 겹쳐요. 같은 성분의 약이 한 봉투에 들어 있지 않은지 확인해 주세요",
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

    private fun extractRealDurCodes(rawCode: IngredientCode): Set<IngredientCode> {
        val raw = rawCode.value
        if (raw.isBlank()) return emptySet()
        return raw.split(CODE_SPLIT_REGEX)
            .asSequence()
            .map { it.trim() }
            .filter { token ->
                token.isNotEmpty() && SYNTHETIC_CODE_PREFIXES.none { prefix -> token.startsWith(prefix) }
            }
            .map(::IngredientCode)
            .toSet()
    }

    private fun hasOverlappingIngredient(a: DrugSummary, b: DrugSummary): Boolean {
        val codesA = extractRealDurCodes(a.ingredientCode)
        val codesB = extractRealDurCodes(b.ingredientCode)
        if (codesA.isNotEmpty() && codesB.isNotEmpty() && codesA.any { it in codesB }) return true
        // Health functional foods store manufacturer name in ingredientName; skip token comparison
        if (a.isHealthFunctionalFood || b.isHealthFunctionalFood) return false
        val tokensA = extractIngredientTokens(a)
        if (tokensA.isEmpty()) return false
        val tokensB = extractIngredientTokens(b)
        return tokensA.any { it in tokensB }
    }

    private fun findOverlappingIngredientName(a: DrugSummary, b: DrugSummary): String? {
        val codesA = extractRealDurCodes(a.ingredientCode)
        val codesB = extractRealDurCodes(b.ingredientCode)
        if (codesA.isNotEmpty() && codesB.isNotEmpty() && codesA.any { it in codesB }) {
            return a.ingredientName.ifBlank { b.ingredientName }
        }
        if (a.isHealthFunctionalFood || b.isHealthFunctionalFood) return null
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
        raw.replace(INGREDIENT_NORMALIZE_REGEX, "")
            .replace(INGREDIENT_SALT_SUFFIX_REGEX, "")
            .lowercase()

    private fun isSingleMucolyticDrug(drug: DrugSummary): Boolean {
        val tokens = extractIngredientTokens(drug)
        if (tokens.size != 1) return false
        val token = tokens.first()
        return MUCOLYTIC_INGREDIENTS.any { mucolytic -> token == mucolytic || token.startsWith(mucolytic) }
    }

    private fun shouldSkipMucolyticEfficacyDuplicate(a: DrugSummary, b: DrugSummary): Boolean {
        if (a.efficacyGroup !in MUCOLYTIC_BROAD_GROUPS) return false
        // Only exempt when exactly one side is a single-ingredient mucolytic (keep mucolytic+mucolytic & combo warnings)
        return isSingleMucolyticDrug(a) xor isSingleMucolyticDrug(b)
    }

    private companion object {
        val CODE_SPLIT_REGEX = Regex("[|,;]+")
        val SYNTHETIC_CODE_PREFIXES = listOf("MFDS_", "OCR_", "DUR_NONE_", "HTFS_")
        val INGREDIENT_SPLIT_REGEX = Regex("[,·/+;]")
        val INGREDIENT_NORMALIZE_REGEX = Regex("[\\s()_-]")
        val INGREDIENT_SALT_SUFFIX_REGEX = Regex(
            "(브롬화수소산염|말레산염|염산염|황산염|인산염|시트르산염|푸마르산염|베실산염|메실산염|타르타르산염|일수화물|이수화물|삼수화물|반수화물|수화물|무수물|나트륨|칼륨|칼슘|마그네슘)+$",
        )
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
