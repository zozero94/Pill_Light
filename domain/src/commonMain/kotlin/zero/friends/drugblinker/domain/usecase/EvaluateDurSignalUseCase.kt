package zero.friends.drugblinker.domain.usecase

import zero.friends.drugblinker.core.model.DrugSummary
import zero.friends.drugblinker.core.model.DurAlert
import zero.friends.drugblinker.core.model.DurAlertType
import zero.friends.drugblinker.core.model.DurCheckResult
import zero.friends.drugblinker.core.model.DurSignal
import zero.friends.drugblinker.domain.repository.DrugCatalogRepository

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
                        )
                    }

                    newDrug.ingredientCode == existing.ingredientCode -> {
                        alerts += DurAlert(
                            type = DurAlertType.INGREDIENT_DUPLICATE,
                            severity = DurSignal.WARN,
                            newDrugName = newDrug.name,
                            conflictingDrugName = existing.name,
                            reason = "${newDrug.ingredientName} 성분이 겹쳐 과다 복용 주의가 필요해요",
                        )
                    }

                    newDrug.efficacyGroup.isNotBlank() && newDrug.efficacyGroup == existing.efficacyGroup -> {
                        alerts += DurAlert(
                            type = DurAlertType.EFFICACY_DUPLICATE,
                            severity = DurSignal.WARN,
                            newDrugName = newDrug.name,
                            conflictingDrugName = existing.name,
                            reason = "${newDrug.efficacyGroup} 효능이 겹쳐 약사·의사 확인이 필요해요",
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
}
