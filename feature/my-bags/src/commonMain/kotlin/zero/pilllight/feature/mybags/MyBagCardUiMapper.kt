package zero.pilllight.feature.mybags

import kotlin.time.Duration.Companion.days
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.clockTime
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.domain.usecase.resolveDefaultBagTitle

internal class MyBagCardUiMapper {
    fun buildCardUi(
        group: List<ActiveMedication>,
        isCompleted: Boolean,
        folderNameById: Map<FolderId, String>,
        nowMin: EpochMinute,
        localHm: Pair<Int, Int>,
    ): MyBagCardUi {
        val byRx = group.groupBy { it.effectivePrescriptionId }
        val isMerged = !isCompleted && byRx.size > 1
        val sample = group.first()
        val anyAlarmEnabled = group.any { it.isScheduled }
        val maxDaily = group.mapNotNull { it.scheduledOrNull?.dailyCount }.maxOrNull() ?: 0
        val mealRelation = group.firstOrNull { it.mealRelation.isNotBlank() }?.mealRelation ?: "식후 30분"

        val subGroups = byRx.entries.map { (rxId, rxMeds) ->
            val firstMed = rxMeds.first()
            val rxDrugs = rxMeds.map { it.drug }
            val baseLabel = when {
                rxDrugs.size == 1 -> rxDrugs.first().name
                else -> "${rxDrugs.first().name} 외 ${rxDrugs.size - 1}종"
            }
            val firstScheduled = firstMed.scheduledOrNull
            val onceDailyNote = if (isMerged && firstScheduled != null && firstScheduled.dailyCount == 1 && maxDaily > 1) {
                "하루 1번"
            } else {
                null
            }
            val remainingLabel = when {
                firstScheduled == null -> "필요시 복용"
                firstMed.isUnlimitedSchedule || firstScheduled.totalDoses <= 0 ->
                    if (isCompleted) "복용 완료" else "계속 복용 중"
                else -> "${firstScheduled.remainingDoses}/${firstScheduled.totalDoses}회 남음"
            }
            MyBagSubGroupUi(
                prescriptionId = rxId,
                label = baseLabel,
                thumbnailUrl = rxDrugs.firstNotNullOfOrNull { it.pillImageUrl },
                remainingLabel = remainingLabel,
                frequencyNote = onceDailyNote,
            )
        }

        val title = if (isMerged) {
            byRx.values.map(::resolveDefaultBagTitle).distinct().joinToString(" + ")
        } else {
            resolveDefaultBagTitle(group)
        }

        val sampleNextAlarm = group.mapNotNull { it.scheduledOrNull?.nextAlarmAt }.minOrNull()
        val persistedSpec = if (!isMerged) group.firstNotNullOfOrNull { it.customScheduleSpec } else null
        val alarmChipText = if (!anyAlarmEnabled || isCompleted || sampleNextAlarm == null) {
            null
        } else if (persistedSpec != null) {
            DoseScheduleCalculator.formatSpecWithTimesSummary(persistedSpec)
        } else {
            formatDailyScheduleChip(maxDaily, sampleNextAlarm, nowMin, localHm)
        }

        val primaryDrug = sample.drug
        val sampleScheduled = sample.scheduledOrNull
        val isUnlimited = group.any { it.isUnlimitedSchedule }
        val singleDrugLabel = if (group.size == 1) {
            primaryDrug.name
        } else {
            "${primaryDrug.name} 외 ${group.size - 1}종"
        }
        val doseProgressText = when {
            !anyAlarmEnabled || sampleScheduled == null -> null
            isCompleted && isUnlimited -> "복용 완료"
            isCompleted -> "총 ${sampleScheduled.totalDoses}회 복용 완료"
            isUnlimited -> "계속 복용 중"
            else -> "${sampleScheduled.remainingDoses}/${sampleScheduled.totalDoses}회 남음"
        }
        val singleSummaryText = if (doseProgressText == null) {
            singleDrugLabel
        } else {
            "$singleDrugLabel · $doseProgressText"
        }

        val lastTakenEpoch = group.mapNotNull { it.lastTakenAt ?: it.completedAt }.maxOrNull()
        val lastTakenLabel = if (isCompleted && lastTakenEpoch != null) {
            val formatted = DoseScheduleCalculator.formatTakenTimeLabel(lastTakenEpoch, nowMin, localHm)
                .removeSuffix(" 복용 완료")
            "완료: $formatted"
        } else {
            null
        }

        return MyBagCardUi(
            cardGroupId = if (isCompleted) CardGroupId(sample.effectivePrescriptionId.value) else sample.effectiveCardGroupId,
            primaryPrescriptionId = sample.effectivePrescriptionId,
            title = title,
            isMerged = isMerged,
            mergedBagCount = byRx.size,
            alarmEnabled = anyAlarmEnabled,
            isCompleted = isCompleted,
            alarmChipText = alarmChipText,
            mealRelation = mealRelation,
            folderId = sample.folderId,
            folderName = sample.folderId?.let { folderNameById[it] },
            subGroups = subGroups,
            primaryDrugName = singleDrugLabel,
            primaryThumbnailUrl = group.firstNotNullOfOrNull { it.drug.pillImageUrl },
            singleSummaryText = singleSummaryText,
            lastTakenLabel = lastTakenLabel,
            allDrugs = group.map { it.drug },
            sortOrder = group.minOf { it.sortOrder },
            doseProgressText = doseProgressText,
        )
    }

    private fun formatDailyScheduleChip(
        dailyCount: Int,
        nextAlarmAt: EpochMinute,
        nowMin: EpochMinute,
        localHm: Pair<Int, Int>,
    ): String {
        val safeDaily = dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
        if (safeDaily == 1) {
            val minutesPerDay = 1.days.inWholeMinutes
            val todayStart = nowMin - clockTime(localHm.first, localHm.second)
            val minuteOfDay = ((((nextAlarmAt - todayStart) % minutesPerDay) + minutesPerDay) % minutesPerDay).toInt()
            return "하루 1번 (${DoseScheduleCalculator.formatMinuteOfDayKorean(minuteOfDay)})"
        }
        val timesText = DoseScheduleCalculator.defaultTimesForDailyCount(safeDaily)
            .joinToString(" · ") { DoseScheduleCalculator.formatMinuteOfDayKorean(it) }
        return "하루 ${safeDaily}번 ($timesText)"
    }
}
