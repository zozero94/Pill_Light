package zero.pilllight.feature.home

import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.DoseTimelineSlot
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.domain.usecase.DEFAULT_COLLAPSED_DRUG_LIMIT
import zero.pilllight.domain.usecase.formatCombinedBagTitle
import zero.pilllight.domain.usecase.hiddenCollapsedItemCount
import zero.pilllight.domain.usecase.visibleCollapsedItems

internal fun resolveMedicationDetailTarget(med: ActiveMedication): BagDetailTarget =
    if (med.isCompleted) {
        BagDetailTarget.CompletedBag(med.effectivePrescriptionId)
    } else {
        BagDetailTarget.ActiveGroup(med.effectiveCardGroupId)
    }

internal fun buildDoseBagGroups(
    slot: DoseTimelineSlot,
    prescriptionOrder: List<PrescriptionId>,
    medsByRx: Map<PrescriptionId, List<ActiveMedication>>,
): List<HomeDoseBagGroup> {
    val rxByTarget = LinkedHashMap<BagDetailTarget, MutableList<PrescriptionId>>()
    for (rxId in prescriptionOrder) {
        val rxMeds = medsByRx[rxId].orEmpty()
        if (rxMeds.isEmpty()) continue
        val target = resolveMedicationDetailTarget(rxMeds.first())
        rxByTarget.getOrPut(target) { mutableListOf() }.add(rxId)
    }
    return rxByTarget.map { (target, groupRxIds) ->
        val title = formatCombinedBagTitle(
            prescriptionIds = groupRxIds,
            medsByPrescription = medsByRx,
        )
        val groupItemSeqs = groupRxIds
            .flatMap { medsByRx[it].orEmpty() }
            .map { it.drug.itemSeq }
            .toSet()
        val matchedDrugs = slot.drugs
            .filter { it.itemSeq in groupItemSeqs }
            .distinctBy { it.itemSeq }
            .map {
                HomeDrugItem(
                    name = it.name,
                    pillImageUrl = it.pillImageUrl,
                    bagDetailTarget = target,
                )
            }
        val drugs = matchedDrugs.ifEmpty {
            groupRxIds
                .flatMap { medsByRx[it].orEmpty() }
                .distinctBy { it.drug.itemSeq }
                .map {
                    HomeDrugItem(
                        name = it.drug.name,
                        pillImageUrl = it.drug.pillImageUrl,
                        bagDetailTarget = target,
                    )
                }
        }
        HomeDoseBagGroup(
            id = target.storageKey,
            title = title.ifBlank { drugs.firstOrNull()?.name.orEmpty() },
            drugs = drugs,
            bagDetailTarget = target,
        )
    }
}

internal fun orderSlotDrugsAcrossPrescriptions(
    slot: DoseTimelineSlot,
    prescriptionOrder: List<PrescriptionId>,
    activeMedications: List<ActiveMedication>,
    medsByRx: Map<PrescriptionId, List<ActiveMedication>> = activeMedications.groupBy { it.effectivePrescriptionId },
): List<HomeDrugItem> {
    val slotScopedMeds = prescriptionOrder.flatMap { rxId -> medsByRx[rxId].orEmpty() }
    val targetByItemSeq = LinkedHashMap<ItemSeq, BagDetailTarget>()
    // Prefer medications belonging to this slot's prescriptions first, then active (!isCompleted) medications
    for (med in slotScopedMeds) {
        if (med.drug.itemSeq !in targetByItemSeq) {
            targetByItemSeq[med.drug.itemSeq] = resolveMedicationDetailTarget(med)
        }
    }
    for (med in activeMedications) {
        if (med.drug.itemSeq !in targetByItemSeq) {
            targetByItemSeq[med.drug.itemSeq] = resolveMedicationDetailTarget(med)
        }
    }

    val defaultItems = slot.drugs.map {
        HomeDrugItem(
            name = it.name,
            pillImageUrl = it.pillImageUrl,
            bagDetailTarget = targetByItemSeq[it.itemSeq],
        )
    }
    if (prescriptionOrder.size <= 1 || slot.drugs.size <= HOME_COLLAPSED_DRUG_LIMIT) {
        return defaultItems
    }
    val slotByItemSeq = slot.drugs.associateBy { it.itemSeq }
    val usedItemSeqs = HashSet<ItemSeq>(slot.drugs.size)
    val queues = prescriptionOrder.mapNotNull { rxId ->
        val rxItems = medsByRx[rxId].orEmpty().mapNotNull { med ->
            val drug = slotByItemSeq[med.drug.itemSeq] ?: return@mapNotNull null
            if (!usedItemSeqs.add(drug.itemSeq)) return@mapNotNull null
            HomeDrugItem(
                name = drug.name,
                pillImageUrl = drug.pillImageUrl,
                bagDetailTarget = resolveMedicationDetailTarget(med),
            )
        }
        if (rxItems.isNotEmpty()) ArrayDeque(rxItems) else null
    }
    if (queues.size <= 1) return defaultItems

    val ordered = ArrayList<HomeDrugItem>(slot.drugs.size)
    var progressed = true
    while (progressed) {
        progressed = false
        for (queue in queues) {
            if (queue.isNotEmpty()) {
                ordered += queue.removeFirst()
                progressed = true
            }
        }
    }
    for (drug in slot.drugs) {
        if (usedItemSeqs.add(drug.itemSeq)) {
            ordered += HomeDrugItem(
                name = drug.name,
                pillImageUrl = drug.pillImageUrl,
                bagDetailTarget = targetByItemSeq[drug.itemSeq],
            )
        }
    }
    return ordered
}

internal const val HOME_COLLAPSED_DRUG_LIMIT = DEFAULT_COLLAPSED_DRUG_LIMIT
internal fun hiddenDrugCountForHomeCard(totalCount: Int): Int =
    hiddenCollapsedItemCount(totalCount, HOME_COLLAPSED_DRUG_LIMIT)

internal fun visibleDrugsForHomeCard(
    drugs: List<HomeDrugItem>,
    expanded: Boolean,
): List<HomeDrugItem> = visibleCollapsedItems(drugs, expanded, HOME_COLLAPSED_DRUG_LIMIT)
