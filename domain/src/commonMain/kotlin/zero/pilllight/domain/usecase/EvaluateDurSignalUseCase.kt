package zero.pilllight.domain.usecase

import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurAlert
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurCheckResult
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.domain.repository.DrugCatalogRepository

data class ActiveGroupsDurSummary(
    val cautionByGroupId: Map<CardGroupId, DurSignal>,
    val blockedMergePairs: Set<Pair<CardGroupId, CardGroupId>>,
    val topAlertGroupId: CardGroupId?,
    val topAlert: DurAlert?,
)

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
        val displayTokenByNormalized: Map<String, String>,
        val effectiveEfficacyGroup: String,
        val isSingleMucolytic: Boolean,
    )

    suspend fun evaluateActiveGroups(
        groupedDrugs: Map<CardGroupId, List<DrugSummary>>,
    ): ActiveGroupsDurSummary {
        val nonEmptyGroups = groupedDrugs.entries.filter { it.value.isNotEmpty() }
        if (nonEmptyGroups.isEmpty()) {
            return ActiveGroupsDurSummary(emptyMap(), emptySet(), null, null)
        }
        val contraindications = drugCatalogRepository.getContraindicationPairs()
        val contraindicationReasons = drugCatalogRepository.getContraindicationReasons()
        val analyzedByGroup = nonEmptyGroups.map { (groupId, drugs) ->
            groupId to drugs.map(::analyzeDrug)
        }

        val cautions = LinkedHashMap<CardGroupId, DurSignal>()
        val blockedPairs = LinkedHashSet<Pair<CardGroupId, CardGroupId>>()
        var topDangerGroupId: CardGroupId? = null
        var topDangerAlert: DurAlert? = null
        var topWarnGroupId: CardGroupId? = null
        var topWarnAlert: DurAlert? = null

        fun recordCaution(groupId: CardGroupId, severity: DurSignal) {
            if (severity == DurSignal.SAFE) return
            val existing = cautions[groupId]
            if (existing == null || severityRank(severity) < severityRank(existing)) {
                cautions[groupId] = severity
            }
        }

        fun recordTopAlert(groupId: CardGroupId, alert: DurAlert) {
            if (alert.severity == DurSignal.DANGER && topDangerAlert == null) {
                topDangerGroupId = groupId
                topDangerAlert = alert
            } else if (alert.severity == DurSignal.WARN && topWarnAlert == null) {
                topWarnGroupId = groupId
                topWarnAlert = alert
            }
        }

        for ((groupId, entries) in analyzedByGroup) {
            if (entries.size < 2) continue
            val intraAlerts = evaluatePairwise(entries, emptyList(), contraindications, contraindicationReasons)
            for (alert in intraAlerts) {
                recordCaution(groupId, alert.severity)
                recordTopAlert(groupId, alert)
            }
        }

        for (i in analyzedByGroup.indices) {
            val (groupA, entriesA) = analyzedByGroup[i]
            for (j in i + 1 until analyzedByGroup.size) {
                val (groupB, entriesB) = analyzedByGroup[j]
                val crossAlerts = evaluateCrossOnly(entriesA, entriesB, contraindications, contraindicationReasons)
                for (alert in crossAlerts) {
                    if (alert.severity == DurSignal.DANGER) {
                        blockedPairs.add(groupA to groupB)
                    }
                    recordCaution(groupA, alert.severity)
                    recordCaution(groupB, alert.severity)
                    recordTopAlert(groupA, alert)
                }
            }
        }

        return ActiveGroupsDurSummary(
            cautionByGroupId = cautions,
            blockedMergePairs = blockedPairs,
            topAlertGroupId = topDangerGroupId ?: topWarnGroupId,
            topAlert = topDangerAlert ?: topWarnAlert,
        )
    }

    suspend operator fun invoke(
        newDrugs: List<DrugSummary>,
        existingDrugs: List<DrugSummary>,
    ): DurCheckResult {
        val contraindications = drugCatalogRepository.getContraindicationPairs()
        val contraindicationReasons = drugCatalogRepository.getContraindicationReasons()
        val analyzedNew = newDrugs.map(::analyzeDrug)
        val analyzedExisting = existingDrugs.map(::analyzeDrug)
        val sortedAlerts = evaluatePairwise(analyzedNew, analyzedExisting, contraindications, contraindicationReasons)
            .distinctBy {
                listOf(it.type, it.severity, it.newDrugName, it.conflictingDrugName, it.isIntraPrescription)
            }
            .sortedBy { severityRank(it.severity) }

        val overall = when {
            sortedAlerts.any { it.severity == DurSignal.DANGER } -> DurSignal.DANGER
            sortedAlerts.any { it.severity == DurSignal.WARN } -> DurSignal.WARN
            else -> DurSignal.SAFE
        }

        return DurCheckResult(overallSignal = overall, alerts = sortedAlerts)
    }

    private fun severityRank(severity: DurSignal): Int = when (severity) {
        DurSignal.DANGER -> 0
        DurSignal.WARN -> 1
        DurSignal.SAFE -> 2
    }

    private fun evaluateCrossOnly(
        analyzedNew: List<AnalyzedDrug>,
        analyzedExisting: List<AnalyzedDrug>,
        contraindications: Set<Pair<IngredientCode, IngredientCode>>,
        contraindicationReasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ): List<DurAlert> {
        val alerts = mutableListOf<DurAlert>()
        for (newEntry in analyzedNew) {
            val newDrug = newEntry.drug
            for (existingEntry in analyzedExisting) {
                val existing = existingEntry.drug
                val contraindicationMatch = matchContraindication(newEntry, existingEntry, contraindications, contraindicationReasons)
                val overlappingIngredient = if (contraindicationMatch is ContraindicationMatch.None) {
                    findOverlappingIngredient(newEntry, existingEntry)
                } else {
                    null
                }
                when {
                    contraindicationMatch is ContraindicationMatch.Matched -> {
                        alerts += DurAlert(
                            type = DurAlertType.CONTRAINDICATION,
                            severity = DurSignal.DANGER,
                            newDrugName = newDrug.name,
                            conflictingDrugName = existing.name,
                            reason = formatContraindicationMessage(
                                base = "함께 드시면 부작용 위험이 커지는 병용금기 조합이에요",
                                detailReason = contraindicationMatch.detailReason,
                            ),
                            newDrugItemSeq = newDrug.itemSeq,
                            newDrugIngredientName = newDrug.ingredientName,
                            conflictingDrugItemSeq = existing.itemSeq,
                            conflictingDrugIngredientName = existing.ingredientName,
                            isIntraPrescription = false,
                        )
                    }

                    overlappingIngredient != null -> {
                        alerts += DurAlert(
                            type = DurAlertType.INGREDIENT_DUPLICATE,
                            severity = DurSignal.WARN,
                            newDrugName = newDrug.name,
                            conflictingDrugName = existing.name,
                            reason = "$overlappingIngredient 성분이 겹쳐요. 처방약을 드시는 동안 기존 약은 잠시 멈춰주세요",
                            newDrugItemSeq = newDrug.itemSeq,
                            newDrugIngredientName = newDrug.ingredientName,
                            conflictingDrugItemSeq = existing.itemSeq,
                            conflictingDrugIngredientName = existing.ingredientName,
                            isIntraPrescription = false,
                        )
                    }

                    newEntry.effectiveEfficacyGroup.isNotBlank() &&
                        newEntry.effectiveEfficacyGroup == existingEntry.effectiveEfficacyGroup &&
                        !shouldSkipMucolyticEfficacyDuplicate(newEntry, existingEntry) -> {
                        alerts += DurAlert(
                            type = DurAlertType.EFFICACY_DUPLICATE,
                            severity = DurSignal.WARN,
                            newDrugName = newDrug.name,
                            conflictingDrugName = existing.name,
                            reason = "같은 계열(${newEntry.effectiveEfficacyGroup}) 약이에요. 함께 처방받은 경우 단기 병용할 수 있지만, 졸음 등 부작용이 겹치지 않는지 살펴주세요",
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
        return alerts
    }

    private fun evaluatePairwise(
        analyzedNew: List<AnalyzedDrug>,
        analyzedExisting: List<AnalyzedDrug>,
        contraindications: Set<Pair<IngredientCode, IngredientCode>>,
        contraindicationReasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ): List<DurAlert> {
        val alerts = evaluateCrossOnly(analyzedNew, analyzedExisting, contraindications, contraindicationReasons).toMutableList()

        // Also check within the newly scanned/single bag itself (contraindications, exact ingredient duplicates, and high-risk efficacy groups; skip broad efficacy duplicates)
        for (i in analyzedNew.indices) {
            val firstEntry = analyzedNew[i]
            val a = firstEntry.drug
            for (j in i + 1 until analyzedNew.size) {
                val secondEntry = analyzedNew[j]
                val b = secondEntry.drug
                val contraindicationMatch = matchContraindication(firstEntry, secondEntry, contraindications, contraindicationReasons)
                if (contraindicationMatch is ContraindicationMatch.Matched) {
                    alerts += DurAlert(
                        type = DurAlertType.CONTRAINDICATION,
                        severity = DurSignal.DANGER,
                        newDrugName = a.name,
                        conflictingDrugName = b.name,
                        reason = formatContraindicationMessage(
                            base = "처방전 내 병용금기 조합이 감지되었어요",
                            detailReason = contraindicationMatch.detailReason,
                        ),
                        newDrugItemSeq = a.itemSeq,
                        newDrugIngredientName = a.ingredientName,
                        conflictingDrugItemSeq = b.itemSeq,
                        conflictingDrugIngredientName = b.ingredientName,
                        isIntraPrescription = true,
                    )
                } else {
                    val overlappingIngredient = findOverlappingIngredient(firstEntry, secondEntry)
                    if (overlappingIngredient != null) {
                        alerts += DurAlert(
                            type = DurAlertType.INGREDIENT_DUPLICATE,
                            severity = DurSignal.WARN,
                            newDrugName = a.name,
                            conflictingDrugName = b.name,
                            reason = "$overlappingIngredient 성분이 겹쳐요. 같은 성분의 약이 한 봉투에 들어 있지 않은지 확인해 주세요",
                            newDrugItemSeq = a.itemSeq,
                            newDrugIngredientName = a.ingredientName,
                            conflictingDrugItemSeq = b.itemSeq,
                            conflictingDrugIngredientName = b.ingredientName,
                            isIntraPrescription = true,
                        )
                    } else if (
                        firstEntry.effectiveEfficacyGroup.isNotBlank() &&
                        firstEntry.effectiveEfficacyGroup in HIGH_RISK_INTRA_EFFICACY_GROUPS &&
                        firstEntry.effectiveEfficacyGroup == secondEntry.effectiveEfficacyGroup
                    ) {
                        alerts += DurAlert(
                            type = DurAlertType.EFFICACY_DUPLICATE,
                            severity = DurSignal.WARN,
                            newDrugName = a.name,
                            conflictingDrugName = b.name,
                            reason = "같은 계열(${firstEntry.effectiveEfficacyGroup}) 약이 함께 들어 있어요. 부작용이 겹칠 수 있으니 복용 전 약사와 확인해 주세요",
                            newDrugItemSeq = a.itemSeq,
                            newDrugIngredientName = a.ingredientName,
                            conflictingDrugItemSeq = b.itemSeq,
                            conflictingDrugIngredientName = b.ingredientName,
                            isIntraPrescription = true,
                        )
                    }
                }
            }
        }
        return alerts
    }

    private fun normalizedPairKey(a: IngredientCode, b: IngredientCode): Pair<IngredientCode, IngredientCode> =
        if (a.value <= b.value) a to b else b to a

    private fun matchContraindication(
        a: AnalyzedDrug,
        b: AnalyzedDrug,
        contraindications: Set<Pair<IngredientCode, IngredientCode>>,
        contraindicationReasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ): ContraindicationMatch {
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

    private fun formatContraindicationMessage(base: String, detailReason: String): String =
        if (detailReason.isNotBlank()) "$base ($detailReason)" else base

    private fun analyzeDrug(drug: DrugSummary): AnalyzedDrug {
        val displayMap = extractDisplayTokenMap(drug)
        val tokens = displayMap.keys
        val isSingleMucolytic = tokens.size == 1 && tokens.first().let { token ->
            MUCOLYTIC_INGREDIENTS.any { mucolytic -> token == mucolytic || token.startsWith(mucolytic) }
        }
        return AnalyzedDrug(
            drug = drug,
            realDurCodes = extractRealDurCodes(drug),
            normalizedTokens = tokens,
            displayTokenByNormalized = displayMap,
            effectiveEfficacyGroup = resolveEffectiveEfficacyGroup(drug, tokens),
            isSingleMucolytic = isSingleMucolytic,
        )
    }

    private fun resolveEffectiveEfficacyGroup(drug: DrugSummary, tokens: Set<String>): String {
        if (drug.isHealthFunctionalFood || drug.efficacyGroup == "영양제") return ""
        val rawGroup = drug.efficacyGroup.trim()
        val sanitizedRaw = if (rawGroup in LEGACY_BROAD_EFFICACY_GROUPS) "" else rawGroup
        val normalized = LEGACY_EFFICACY_GROUP_ALIASES[sanitizedRaw] ?: sanitizedRaw
        if (normalized.isNotBlank()) return normalized
        if (drug.isNonPillDosageForm) return ""
        return when {
            tokens.any { it in NSAID_INGREDIENT_TOKENS } -> NSAID_EFFICACY_GROUP
            tokens.any { it in STATIN_INGREDIENT_TOKENS } -> STATIN_EFFICACY_GROUP
            else -> ""
        }
    }

    private fun extractRealDurCodes(drug: DrugSummary): Set<IngredientCode> {
        val raw = drug.ingredientCode.value
        if (raw.isBlank()) return emptySet()
        val isTopicalKetoconazole = isTopicalExcludedDrug(drug.name, "D000769")
        return raw.split(CODE_SPLIT_REGEX)
            .asSequence()
            .map(String::trim)
            .filter { token ->
                token.isNotEmpty() &&
                    SYNTHETIC_CODE_PREFIXES.none { prefix -> token.startsWith(prefix, ignoreCase = true) } &&
                    !(isTopicalKetoconazole && token == "D000769")
            }
            .map(::IngredientCode)
            .toSet()
    }

    private fun isTopicalExcludedDrug(itemName: String, ingrCode: String): Boolean {
        val prefix = itemName.substringBefore('(').substringBefore('[')
            .replace(DOSAGE_TOKEN_REGEX, "")
            .replace(NON_ALNUM_HANGUL_REGEX, "")
        if (TOPICAL_EXCLUDED_SUFFIX_REGEX.containsMatchIn(prefix)) return true
        return ingrCode == "D000769" && prefix.endsWith("액")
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
            val sharedNormalized = a.normalizedTokens.firstOrNull { it in b.normalizedTokens }
            if (sharedNormalized != null) {
                return a.displayTokenByNormalized[sharedNormalized]
                    ?: b.displayTokenByNormalized[sharedNormalized]
                    ?: sharedNormalized
            }
        }

        if (hasRealCodeOverlap) {
            return pickMostSpecificIngredientName(drugA.ingredientName, drugB.ingredientName)
        }
        return null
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

    private fun extractDisplayTokenMap(drug: DrugSummary): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        fun addFromRaw(raw: String) {
            for (part in raw.split(INGREDIENT_SPLIT_REGEX)) {
                val trimmed = part.trim()
                if (trimmed.length < 2) continue
                val normalized = normalizeIngredientToken(trimmed)
                if (normalized.length < 2 || normalized in map) continue
                val hasLatin = trimmed.any { it in 'a'..'z' || it in 'A'..'Z' }
                val hasHangulNormalized = normalized.any { it in '가'..'힣' }
                map[normalized] = if (hasLatin && hasHangulNormalized) normalized else trimmed
            }
        }
        if (drug.ingredientName.isNotBlank()) {
            addFromRaw(drug.ingredientName)
        }
        if (drug.name.isNotBlank()) {
            BRACKET_CONTENT_REGEX.findAll(drug.name).forEach { match ->
                val inner = match.groupValues[1].trim()
                if (inner.startsWith("수출") || inner.startsWith("군납") || inner.firstOrNull()?.isDigit() == true) {
                    return@forEach
                }
                addFromRaw(inner)
            }
        }
        return map
    }

    private fun normalizeIngredientToken(raw: String): String {
        val withoutParens = raw.replace(PAREN_SEGMENT_REGEX, "")
        var cleaned = withoutParens
            .replace(INGREDIENT_NORMALIZE_REGEX, "")
            .lowercase()
        repeat(4) {
            val next = cleaned
                .replace(ENGLISH_PREP_PREFIX_REGEX, "")
                .replace(INGREDIENT_SALT_SUFFIX_REGEX, "")
                .replace(ENGLISH_PREP_SUFFIX_REGEX, "")
                .replace(ENGLISH_SALT_SUFFIX_REGEX, "")
            if (next == cleaned || next.length < 2) return@repeat
            cleaned = next
        }
        return ENGLISH_TO_KOREAN_INGREDIENT_ALIASES[cleaned] ?: cleaned
    }

    private fun shouldSkipMucolyticEfficacyDuplicate(a: AnalyzedDrug, b: AnalyzedDrug): Boolean {
        if (a.effectiveEfficacyGroup !in MUCOLYTIC_BROAD_GROUPS) return false
        // Only exempt when exactly one side is a single-ingredient mucolytic (keep mucolytic+mucolytic & combo warnings)
        return a.isSingleMucolytic xor b.isSingleMucolytic
    }

    private companion object {
        const val NSAID_EFFICACY_GROUP = "비스테로이드성 소염제"
        const val STATIN_EFFICACY_GROUP = "HMG-CoA 환원효소 저해제"
        const val ACETAMINOPHEN_EFFICACY_GROUP = "아닐리드계 해열진통제"
        val HIGH_RISK_INTRA_EFFICACY_GROUPS = setOf(
            NSAID_EFFICACY_GROUP,
            STATIN_EFFICACY_GROUP,
        )
        val LEGACY_BROAD_EFFICACY_GROUPS = setOf(
            "호흡기관용약",
            "기타의 호흡기관용약",
            "기타의 중추신경용약",
            "기타의 순환계용약",
            "기타의 소화기관용약",
        )
        val LEGACY_EFFICACY_GROUP_ALIASES = mapOf(
            "소염진통" to NSAID_EFFICACY_GROUP,
            "해열진통" to ACETAMINOPHEN_EFFICACY_GROUP,
        )
        val CODE_SPLIT_REGEX = Regex("[|,;]+")
        val SYNTHETIC_CODE_PREFIXES = listOf("MFDS_", "OCR_", "DUR_NONE_", "HTFS_", "MANUAL_")
        val INGREDIENT_SPLIT_REGEX = Regex("[,·/+;]")
        val PAREN_SEGMENT_REGEX = Regex("\\([^)]*\\)|\\[[^]]*]")
        val BRACKET_CONTENT_REGEX = Regex("[(\\[]([^()\\[\\]]{2,})[)\\]]")
        val INGREDIENT_NORMALIZE_REGEX = Regex("[\\s()_.,-]")
        val DOSAGE_TOKEN_REGEX = Regex("\\d+(?:\\.\\d+)?(?:\\s*/\\s*\\d+(?:\\.\\d+)?)*\\s*(?:mg|mcg|g|ml|iu|%|밀리그램|밀리그람|밀리리터|그램|그람)", RegexOption.IGNORE_CASE)
        val NON_ALNUM_HANGUL_REGEX = Regex("[^가-힣a-zA-Z0-9]")
        val TOPICAL_EXCLUDED_SUFFIX_REGEX = Regex("(?:외용현탁액|외용액|구강세정액|점안액|점안제|점이액|가글액|가글|샴푸|크림|연고|로션|겔|플라스타|프라스타|카타플라스마|파스)$")
        val ENGLISH_PREP_PREFIX_REGEX = Regex("^(?:diluted?|concentrated|micronized|coated|희석된|희석한|희석|미분화|코팅)+")
        val ENGLISH_PREP_SUFFIX_REGEX = Regex(
            "(?:sustainedrelease|extendedrelease|controlledrelease|delayedrelease|modifiedrelease|soliddispersions?|dispersions?|coated|micronized|solution|suspension|granules?|powder|pellets?|dc)+$",
        )
        val ENGLISH_SALT_SUFFIX_REGEX = Regex(
            "(?:dihydrochloride|hydrochloride|hydrobromide|hyclate|trihydrate|dihydrate|monohydrate|hemihydrate|hydrate|anhydrous|calcium|sodium|potassium|magnesium|maleate|citrate|fumarate|besylate|besilate|mesylate|mesilate|tartrate|sulfate|sulphate|phosphate|succinate|acetate|oxalate|dc)+$",
        )
        val INGREDIENT_SALT_SUFFIX_REGEX = Regex(
            "(브롬화수소산염|말레산염|염산염|황산염|인산염|시트르산염|푸마르산염|베실산염|메실산염|타르타르산염|아세트산염|옥살산염|하이클레이트|일수화물|이수화물|삼수화물|반수화물|수화물|무수물|나트륨|칼륨|칼슘|마그네슘|지속성|지속|서방성|서방|장용성|장용|제피|코팅|미분화|과립|세립|디씨)+$",
        )
        val ENGLISH_TO_KOREAN_INGREDIENT_ALIASES = mapOf(
            "atorvastatin" to "아토르바스타틴",
            "rosuvastatin" to "로수바스타틴",
            "simvastatin" to "심바스타틴",
            "pitavastatin" to "피타바스타틴",
            "pravastatin" to "프라바스타틴",
            "fluvastatin" to "플루바스타틴",
            "lovastatin" to "로바스타틴",
            "ibuprofen" to "이부프로펜",
            "dexibuprofen" to "덱시부프로펜",
            "loxoprofen" to "록소프로펜",
            "pelubiprofen" to "펠루비프로펜",
            "celecoxib" to "세레콕시브",
            "etoricoxib" to "에토리콕시브",
            "polmacoxib" to "폴마콕시브",
            "naproxen" to "나프록센",
            "aceclofenac" to "아세클로페낙",
            "diclofenac" to "디클로페낙",
            "meloxicam" to "멜록시캄",
            "piroxicam" to "피록시캄",
            "ketoprofen" to "케토프로펜",
            "ketorolac" to "케토롤락",
            "zaltoprofen" to "잘토프로펜",
            "talniflumate" to "탈니플루메이트",
            "clonixin" to "클로닉신",
            "mefenamicacid" to "메페남산",
            "nabumetone" to "나부메톤",
            "indomethacin" to "인도메타신",
            "sulindac" to "술린닥",
            "etodolac" to "에토돌락",
            "flurbiprofen" to "플루르비프로펜",
            "lornoxicam" to "로르녹시캄",
            "tenoxicam" to "테녹시캄",
            "morniflumate" to "모니플루메이트",
            "pranoprofen" to "프란프로펜",
            "acetaminophen" to "아세트아미노펜",
            "paracetamol" to "아세트아미노펜",
            "sildenafil" to "실데나필",
            "nitroglycerin" to "니트로글리세린",
            "domperidone" to "돔페리돈",
            "clarithromycin" to "클래리트로마이신",
            "isotretinoin" to "이소트레티노인",
            "doxycycline" to "독시사이클린",
            "selegiline" to "셀레길린",
            "dapoxetine" to "다폭세틴",
            "escitalopram" to "에스시탈로프람",
            "rivaroxaban" to "리바록사반",
            "itraconazole" to "이트라코나졸",
            "isosorbidedinitrate" to "이소소르비드이질산염",
        )
        val NSAID_INGREDIENT_TOKENS = setOf(
            "이부프로펜", "덱시부프로펜", "록소프로펜", "펠루비프로펜", "세레콕시브",
            "에토리콕시브", "폴마콕시브", "나프록센", "아세클로페낙", "디클로페낙",
            "멜록시캄", "피록시캄", "케토프로펜", "케토롤락", "잘토프로펜",
            "탈니플루메이트", "클로닉신", "메페남산", "나부메톤", "인도메타신",
            "술린닥", "에토돌락", "플루르비프로펜", "로르녹시캄", "테녹시캄",
            "모니플루메이트", "프란프로펜",
        )
        val STATIN_INGREDIENT_TOKENS = setOf(
            "아토르바스타틴", "로수바스타틴", "심바스타틴", "피타바스타틴",
            "프라바스타틴", "플루바스타틴", "로바스타틴",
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
