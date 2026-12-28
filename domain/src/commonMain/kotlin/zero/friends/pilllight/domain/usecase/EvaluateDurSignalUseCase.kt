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
    private sealed interface ContraindicationMatch {
        data object None : ContraindicationMatch
        data class Matched(val detailReason: String) : ContraindicationMatch
    }

    private data class AnalyzedDrug(
        val drug: DrugSummary,
        val realDurCodes: Set<IngredientCode>,
        val normalizedTokens: Set<String>,
        val isSingleMucolytic: Boolean,
    )

    suspend operator fun invoke(
        newDrugs: List<DrugSummary>,
        existingDrugs: List<DrugSummary>,
    ): DurCheckResult {
        val contraindications = drugCatalogRepository.getContraindicationPairs()
        val contraindicationReasons = drugCatalogRepository.getContraindicationReasons()
        val alerts = mutableListOf<DurAlert>()

        val analyzedNew = newDrugs.map(::analyzeDrug)
        val analyzedExisting = existingDrugs.map(::analyzeDrug)

        fun normalizedPairKey(a: IngredientCode, b: IngredientCode): Pair<IngredientCode, IngredientCode> =
            if (a.value <= b.value) a to b else b to a

        fun matchContraindication(a: AnalyzedDrug, b: AnalyzedDrug): ContraindicationMatch {
            if (a.realDurCodes.isEmpty() || b.realDurCodes.isEmpty()) return ContraindicationMatch.None
            var matchedAny = false
            var bestReason = ""
            for (codeA in a.realDurCodes) {
                for (codeB in b.realDurCodes) {
                    if (codeA == codeB) continue
                    val matched = (codeA to codeB) in contraindications || (codeB to codeA) in contraindications
                    if (!matched) continue
                    matchedAny = true
                    val candidateReason = (
                        contraindicationReasons[normalizedPairKey(codeA, codeB)]
                            ?: contraindicationReasons[codeA to codeB]
                            ?: contraindicationReasons[codeB to codeA]
                        )?.trim().orEmpty()
                    if (candidateReason.length > bestReason.length) {
                        bestReason = candidateReason
                    }
                }
            }
            return if (matchedAny) ContraindicationMatch.Matched(bestReason) else ContraindicationMatch.None
        }

        fun formatContraindicationMessage(base: String, detailReason: String): String =
            if (detailReason.isNotBlank()) "$base ($detailReason)" else base

        fun addAlert(
            type: DurAlertType,
            severity: DurSignal,
            first: DrugSummary,
            second: DrugSummary,
            reason: String,
            isIntraPrescription: Boolean,
        ) {
            alerts += DurAlert(
                type = type,
                severity = severity,
                newDrugName = first.name,
                conflictingDrugName = second.name,
                reason = reason,
                newDrugItemSeq = first.itemSeq,
                newDrugIngredientName = first.ingredientName,
                conflictingDrugItemSeq = second.itemSeq,
                conflictingDrugIngredientName = second.ingredientName,
                isIntraPrescription = isIntraPrescription,
            )
        }

        // Compare each new drug against existing active medications/supplements
        for (newEntry in analyzedNew) {
            val newDrug = newEntry.drug
            for (existingEntry in analyzedExisting) {
                val existing = existingEntry.drug
                val contraindicationMatch = matchContraindication(newEntry, existingEntry)
                val overlappingIngredient = if (contraindicationMatch is ContraindicationMatch.None) {
                    findOverlappingIngredient(newEntry, existingEntry)
                } else {
                    null
                }
                when {
                    contraindicationMatch is ContraindicationMatch.Matched -> {
                        addAlert(
                            type = DurAlertType.CONTRAINDICATION,
                            severity = DurSignal.DANGER,
                            first = newDrug,
                            second = existing,
                            reason = formatContraindicationMessage(
                                base = "함께 드시면 부작용 위험이 커지는 병용금기 조합이에요",
                                detailReason = contraindicationMatch.detailReason,
                            ),
                            isIntraPrescription = false,
                        )
                    }

                    overlappingIngredient != null -> {
                        addAlert(
                            type = DurAlertType.INGREDIENT_DUPLICATE,
                            severity = DurSignal.WARN,
                            first = newDrug,
                            second = existing,
                            reason = "$overlappingIngredient 성분이 겹쳐요. 처방약을 드시는 동안 기존 약은 잠시 멈춰주세요",
                            isIntraPrescription = false,
                        )
                    }

                    newDrug.efficacyGroup.isNotBlank() &&
                        newDrug.efficacyGroup != "영양제" &&
                        newDrug.efficacyGroup == existing.efficacyGroup &&
                        !shouldSkipMucolyticEfficacyDuplicate(newEntry, existingEntry) -> {
                        addAlert(
                            type = DurAlertType.EFFICACY_DUPLICATE,
                            severity = DurSignal.WARN,
                            first = newDrug,
                            second = existing,
                            reason = "같은 계열(${newDrug.efficacyGroup}) 약이에요. 함께 처방받은 경우 단기 병용할 수 있지만, 졸음 등 부작용이 겹치지 않는지 살펴주세요",
                            isIntraPrescription = false,
                        )
                    }
                }
            }
        }

        // Also check within the newly scanned/single bag itself (contraindications & exact ingredient duplicates; skip broad efficacy duplicates)
        for (i in analyzedNew.indices) {
            val firstEntry = analyzedNew[i]
            val a = firstEntry.drug
            for (j in i + 1 until analyzedNew.size) {
                val secondEntry = analyzedNew[j]
                val b = secondEntry.drug
                val contraindicationMatch = matchContraindication(firstEntry, secondEntry)
                if (contraindicationMatch is ContraindicationMatch.Matched) {
                    addAlert(
                        type = DurAlertType.CONTRAINDICATION,
                        severity = DurSignal.DANGER,
                        first = a,
                        second = b,
                        reason = formatContraindicationMessage(
                            base = "처방전 내 병용금기 조합이 감지되었어요",
                            detailReason = contraindicationMatch.detailReason,
                        ),
                        isIntraPrescription = true,
                    )
                } else {
                    val overlappingIngredient = findOverlappingIngredient(firstEntry, secondEntry)
                    if (overlappingIngredient != null) {
                        addAlert(
                            type = DurAlertType.INGREDIENT_DUPLICATE,
                            severity = DurSignal.WARN,
                            first = a,
                            second = b,
                            reason = "$overlappingIngredient 성분이 겹쳐요. 같은 성분의 약이 한 봉투에 들어 있지 않은지 확인해 주세요",
                            isIntraPrescription = true,
                        )
                    }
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

    private fun analyzeDrug(drug: DrugSummary): AnalyzedDrug {
        val tokens = extractIngredientTokens(drug)
        val isSingleMucolytic = tokens.size == 1 && tokens.first().let { token ->
            MUCOLYTIC_INGREDIENTS.any { mucolytic -> token == mucolytic || token.startsWith(mucolytic) }
        }
        return AnalyzedDrug(
            drug = drug,
            realDurCodes = extractRealDurCodes(drug.ingredientCode),
            normalizedTokens = tokens,
            isSingleMucolytic = isSingleMucolytic,
        )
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

    private fun findOverlappingIngredient(a: AnalyzedDrug, b: AnalyzedDrug): String? {
        val drugA = a.drug
        val drugB = b.drug

        // Same product registered twice (including HTFS_* supplements and synthetic-code rows)
        if (drugA.itemSeq.value.isNotBlank() && drugA.itemSeq == drugB.itemSeq) {
            return drugA.ingredientName.ifBlank { drugB.ingredientName.ifBlank { drugA.name } }
        }

        val hasRealCodeOverlap = a.realDurCodes.isNotEmpty() &&
            b.realDurCodes.isNotEmpty() &&
            a.realDurCodes.any { it in b.realDurCodes }

        // Health functional foods store manufacturer name in ingredientName; never match by token
        if (!drugA.isHealthFunctionalFood && !drugB.isHealthFunctionalFood) {
            val sharedTokenName = findSharedRawIngredientName(drugA, b.normalizedTokens)
            if (sharedTokenName != null) return sharedTokenName
        }

        if (hasRealCodeOverlap) {
            return pickMostSpecificIngredientName(drugA.ingredientName, drugB.ingredientName)
        }
        return null
    }

    private fun findSharedRawIngredientName(drugA: DrugSummary, tokensB: Set<String>): String? {
        if (tokensB.isEmpty()) return null
        return drugA.ingredientName
            .split(INGREDIENT_SPLIT_REGEX)
            .map { it.trim() }
            .firstOrNull { raw ->
                val normalized = normalizeIngredientToken(raw)
                normalized.length >= 2 && normalized in tokensB
            }
    }

    private fun pickMostSpecificIngredientName(nameA: String, nameB: String): String {
        val cleanA = nameA.trim()
        val cleanB = nameB.trim()
        return when {
            cleanA.isEmpty() -> cleanB
            cleanB.isEmpty() -> cleanA
            cleanA.length <= cleanB.length -> cleanA
            else -> cleanB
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

    private fun shouldSkipMucolyticEfficacyDuplicate(a: AnalyzedDrug, b: AnalyzedDrug): Boolean {
        if (a.drug.efficacyGroup !in MUCOLYTIC_BROAD_GROUPS) return false
        // Only exempt when exactly one side is a single-ingredient mucolytic (keep mucolytic+mucolytic & combo warnings)
        return a.isSingleMucolytic xor b.isSingleMucolytic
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
