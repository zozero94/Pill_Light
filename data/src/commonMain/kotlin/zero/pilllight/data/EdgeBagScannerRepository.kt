package zero.pilllight.data

import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.AlarmSound
import zero.pilllight.core.model.BagScanStage
import zero.pilllight.core.model.CapturedBagImage
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DoseAlarmPlan
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.ScanClassificationDiagnostics
import zero.pilllight.core.model.ScannedPrescription
import zero.pilllight.data.remote.BagScanException
import zero.pilllight.data.remote.BagScannerRemoteDataSource
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.AlarmSoundPreviewPlayer
import zero.pilllight.domain.repository.BagScannerRepository
import zero.pilllight.domain.repository.DrugCatalogRepository

class LocalDemoBagScannerRepository(
    private val catalog: DrugCatalogRepository,
) : BagScannerRepository {
    override suspend fun scanLatestCapturedBag(
        onStageChanged: (BagScanStage) -> Unit,
    ): ScannedPrescription {
        val all = catalog.getAllDrugs()
        val picked = all.filter {
            it.itemSeq == ItemSeq("202100004") || it.itemSeq == ItemSeq("202100005")
        }
        return ScannedPrescription(
            drugs = picked,
            dailyCount = 3,
            totalDays = 3,
            mealRelation = "식후 30분",
        )
    }
}

class EdgeBagScannerRepository(
    private val remoteDataSource: BagScannerRemoteDataSource,
    private val catalogRepository: DrugCatalogRepository,
    private val demoFallback: LocalDemoBagScannerRepository,
) : BagScannerRepository {

    private data class StagedCapture(
        val bytes: ByteArray,
        val mimeType: String,
    )

    @Volatile
    private var stagedCapture: StagedCapture? = null

    private val correctionTokenMutex = Mutex()
    private val correctionTokensByDrugName = LinkedHashMap<String, String>()

    override fun stageCapturedBag(imageBytes: ByteArray, mimeType: String) {
        stagedCapture = StagedCapture(bytes = imageBytes, mimeType = mimeType)
    }

    override suspend fun scanLatestCapturedBag(
        onStageChanged: (BagScanStage) -> Unit,
    ): ScannedPrescription {
        // Consume and clear staged bytes immediately from the singleton repository; preview bytes live only in the route-scoped DurResultViewModel
        val capture = stagedCapture
        stagedCapture = null

        if (capture == null) {
            throw BagScanException(
                errorCode = "missing_image",
                userMessage = "촬영된 약봉투 사진이 없어요. 다시 촬영해 주세요.",
                isSystemFailure = false,
            )
        }
        if (isNoOpPreviewMarker(capture.bytes)) {
            return demoFallback.scanLatestCapturedBag(onStageChanged)
        }

        val parsed = remoteDataSource.parseBagImage(
            imageBytes = capture.bytes,
            mimeType = capture.mimeType,
            onStageChanged = onStageChanged,
        )

        if (parsed.contraindicationRules.isNotEmpty()) {
            val (pairs, reasons) = toNormalizedPairAndReasonMaps(parsed.contraindicationRules)
            if (pairs.isNotEmpty()) {
                catalogRepository.recordContraindicationPairs(pairs, reasons)
            }
        }

        val diagnostics = parsed.diagnostics ?: run {
            val catalogMatched = parsed.drugs.count { it.isCatalogVerified }
            ScanClassificationDiagnostics(
                acceptedCount = parsed.drugs.size,
                mfdsMatchedCount = catalogMatched,
                unmatchedFallbackCount = parsed.drugs.size - catalogMatched,
                pillImageCount = parsed.drugs.count { !it.pillImageUrl.isNullOrBlank() },
                nonPillFormCount = parsed.drugs.count { it.isNonPillDosageForm },
            )
        }

        val validSeqs = parsed.drugs.mapTo(HashSet()) { it.itemSeq }
        val drugDosages = parsed.drugDosages
            .asSequence()
            .mapNotNull { it.normalizedOrNull() }
            .filter { it.itemSeq in validSeqs }
            .distinctBy { it.itemSeq }
            .take(parsed.drugs.size)
            .toList()

        val token = parsed.correctionToken?.trim()?.takeIf { it.isNotEmpty() }
        correctionTokenMutex.withLock {
            correctionTokensByDrugName.clear()
            if (token != null) {
                for (drug in parsed.drugs) {
                    val key = drug.name.trim()
                    if (key.isEmpty()) continue
                    correctionTokensByDrugName[key] = token
                    while (correctionTokensByDrugName.size > MAX_CACHED_CORRECTION_TOKENS) {
                        val oldestKey = correctionTokensByDrugName.entries.firstOrNull()?.key ?: break
                        correctionTokensByDrugName.remove(oldestKey)
                    }
                }
            }
        }

        return ScannedPrescription(
            drugs = parsed.drugs,
            dailyCount = parsed.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT),
            totalDays = parsed.totalDays.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS),
            mealRelation = parsed.mealRelation.trim().take(30).ifBlank { "식후 30분" },
            diagnostics = diagnostics,
            drugDosages = drugDosages,
            capturedBagImage = CapturedBagImage(capture.bytes),
        )
    }

    override suspend fun reportManualCorrection(
        rawName: String,
        correctedDrug: DrugSummary,
    ) {
        if (!correctedDrug.isCatalogVerified) return
        val token = correctionTokenMutex.withLock {
            correctionTokensByDrugName[rawName.trim()]
        }
        if (token.isNullOrBlank()) return
        withTimeoutOrNull(CORRECTION_REPORT_TIMEOUT) {
            remoteDataSource.reportOcrCorrection(
                rawName = rawName,
                matchedItemSeq = correctedDrug.itemSeq,
                matchedName = correctedDrug.name,
                correctionToken = token,
            )
        }
    }

    private fun isNoOpPreviewMarker(bytes: ByteArray): Boolean =
        bytes.size == 4 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte() &&
            bytes[3] == 0xD9.toByte()
}

class NoOpAlarmScheduler : AlarmScheduler {
    override suspend fun schedulePlan(prescriptionId: PrescriptionId, plan: DoseAlarmPlan) = Unit
    override suspend fun rescheduleNextAlarm(prescriptionId: PrescriptionId, newAlarmAt: EpochMinute) = Unit
}

object NoOpAlarmSoundPreviewPlayer : AlarmSoundPreviewPlayer {
    override fun preview(sound: AlarmSound, mode: AlarmMode) = Unit
    override fun stopPreview() = Unit
}

private val CORRECTION_REPORT_TIMEOUT: Duration = 3.seconds
private const val MAX_CACHED_CORRECTION_TOKENS = 32
