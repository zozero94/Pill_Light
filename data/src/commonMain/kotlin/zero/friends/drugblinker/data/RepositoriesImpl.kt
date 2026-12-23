package zero.friends.drugblinker.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import zero.friends.drugblinker.core.model.ActiveMedication
import zero.friends.drugblinker.core.model.DoseAlarmPlan
import zero.friends.drugblinker.core.model.DrugSummary
import zero.friends.drugblinker.core.model.ScannedPrescription
import zero.friends.drugblinker.domain.repository.AlarmScheduler
import zero.friends.drugblinker.domain.repository.BagScannerRepository
import zero.friends.drugblinker.domain.repository.DrugCatalogRepository
import zero.friends.drugblinker.domain.repository.MedicationRepository

class SeededDrugCatalogRepository : DrugCatalogRepository {
    private val drugs = listOf(
        DrugSummary("202100001", "타이레놀정 500mg", "INGR_ACET", "아세트아미노펜", "해열진통", "두통·발열 완화", "술 피하기"),
        DrugSummary("202100002", "타이레놀8시간이알서방정", "INGR_ACET", "아세트아미노펜", "해열진통", "8시간 지속 통증 완화", "쪼개 먹기 금지", isExtendedRelease = true),
        DrugSummary("202100003", "어린이타이레놀현탁액", "INGR_ACET", "아세트아미노펜", "해열진통", "어린이 해열·진통 시럽", "정량 계량"),
        DrugSummary("202100004", "록소프로펜나트륨정 60mg", "INGR_LOXO", "록소프로펜", "소염진통", "소염·진통 완화", "술 피하기"),
        DrugSummary("202100005", "레바미피드정 100mg", "INGR_REBA", "레바미피드", "위장보호", "위 점막 보호", "식후 30분"),
        DrugSummary("202100006", "이부프로펜정 400mg", "INGR_IBUP", "이부프로펜", "소염진통", "염증·통증 완화", "식후 복용"),
        DrugSummary("202100007", "아스피린프로텍트정 100mg", "INGR_ASPI", "아스피린", "항혈전", "혈전 생성 예방", "출혈 주의"),
        DrugSummary("202100008", "코대원정", "INGR_ACET", "아세트아미노펜", "감기·진해", "기침·가래·발열 완화", "졸음 주의"),
        DrugSummary("202100009", "오메가3", "INGR_OMEGA3", "오메가3", "영양제", "혈행 개선 보조"),
        DrugSummary("202100010", "비타민D", "INGR_VITD", "비타민D", "영양제", "뼈 건강 보조"),
    )

    private val contraindications = setOf(
        "INGR_IBUP" to "INGR_ASPI",
    )

    override suspend fun getAllDrugs(): List<DrugSummary> = drugs
    override suspend fun getContraindicationPairs(): Set<Pair<String, String>> = contraindications
}

class InMemoryMedicationRepository(
    initialMedications: List<ActiveMedication> = defaultMedications(),
    initialStreak: Int = 3,
) : MedicationRepository {
    private val medications = MutableStateFlow(initialMedications)
    private var streak = initialStreak

    override fun observeActiveMedications(): Flow<List<ActiveMedication>> = medications.asStateFlow()
    override suspend fun getActiveMedications(): List<ActiveMedication> = medications.value

    override suspend fun addMedications(medications: List<ActiveMedication>) {
        this.medications.update { current -> current + medications }
    }

    override suspend fun updateMedication(medication: ActiveMedication) {
        this.medications.update { list ->
            list.map { if (it.id == medication.id) medication else it }
        }
    }

    override suspend fun getStreakDays(): Int = streak
    override suspend fun incrementStreakDays(): Int {
        streak += 1
        return streak
    }

    companion object {
        fun defaultMedications(): List<ActiveMedication> = listOf(
            ActiveMedication(
                id = "med-amox-1",
                drug = DrugSummary(
                    itemSeq = "202100101",
                    name = "아목시실린캡슐 500mg",
                    ingredientCode = "INGR_AMOX",
                    ingredientName = "아목시실린",
                    efficacyGroup = "항생제",
                    oneLineEfficacy = "세균 감염 염증 완화",
                    cautionTag = "끝까지 복용",
                ),
                remainingDoses = 6,
                totalDoses = 9,
                dailyCount = 3,
                nextAlarmEpochMinute = 18 * 60L + 30L,
            ),
        )
    }
}

class LocalDemoBagScannerRepository(
    private val catalog: DrugCatalogRepository,
) : BagScannerRepository {
    override suspend fun scanLatestCapturedBag(): ScannedPrescription {
        val all = catalog.getAllDrugs()
        val picked = all.filter { it.itemSeq == "202100004" || it.itemSeq == "202100005" }
        return ScannedPrescription(
            drugs = picked,
            dailyCount = 3,
            totalDays = 3,
            mealRelation = "식후 30분",
        )
    }
}

class NoOpAlarmScheduler : AlarmScheduler {
    override suspend fun schedulePlan(prescriptionId: String, plan: DoseAlarmPlan) = Unit
    override suspend fun rescheduleNextAlarm(medicationId: String, newEpochMinute: Long) = Unit
}
