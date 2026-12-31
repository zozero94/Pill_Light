package zero.pilllight.feature.durresult

import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.ScannedPrescription
import zero.pilllight.domain.usecase.isDuplicateDrugInBag

internal const val MAX_SCANNED_BAG_DRUGS = 20

internal data class ReplacedDrugOutcome(
    val updatedPrescription: ScannedPrescription,
    val shouldReportManualCorrection: Boolean,
    val originalDrug: DrugSummary,
)

internal class DurScannedBagEditor {
    fun addDrug(prescription: ScannedPrescription, drug: DrugSummary): ScannedPrescription? {
        if (prescription.drugs.size >= MAX_SCANNED_BAG_DRUGS) return null
        if (isDuplicateDrugInBag(prescription.drugs, drug)) return null
        return prescription.withUpdatedDrugs(prescription.drugs + drug)
    }

    fun replaceDrug(
        prescription: ScannedPrescription,
        oldItemSeq: ItemSeq,
        replacement: DrugSummary,
    ): ReplacedDrugOutcome? {
        val originalDrug = prescription.drugs.firstOrNull { it.itemSeq == oldItemSeq } ?: return null
        val otherDrugs = prescription.drugs.filterNot { it.itemSeq == oldItemSeq }
        if (replacement.isManualCustom && isDuplicateDrugInBag(otherDrugs, replacement)) return null
        val shouldReportManualCorrection = originalDrug.isUnverifiedOcr &&
            originalDrug.name.trim() != replacement.name.trim() &&
            replacement.isCatalogVerified
        val replaced = if (isDuplicateDrugInBag(otherDrugs, replacement)) {
            otherDrugs
        } else {
            val seen = HashSet<ItemSeq>()
            buildList {
                for (drug in prescription.drugs) {
                    val next = if (drug.itemSeq == oldItemSeq) replacement else drug
                    if (seen.add(next.itemSeq)) add(next)
                }
            }
        }
        val updatedPrescription = prescription.withUpdatedDrugs(
            updatedDrugs = replaced,
            replacedSeqPair = oldItemSeq to replacement.itemSeq,
        )
        return ReplacedDrugOutcome(
            updatedPrescription = updatedPrescription,
            shouldReportManualCorrection = shouldReportManualCorrection,
            originalDrug = originalDrug,
        )
    }
}
