package zero.friends.pilllight.shared.bridge

import kotlin.concurrent.Volatile
import zero.friends.pilllight.core.model.BagScanError
import zero.friends.pilllight.core.model.BagScanStage
import zero.friends.pilllight.core.model.DebugAlarmFireOverride
import zero.friends.pilllight.core.model.DebugDurPreviewScenario
import zero.friends.pilllight.core.model.DebugEnvironmentInfo
import zero.friends.pilllight.core.model.DebugScheduledAlarmsSnapshot
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.ScannedPrescription
import zero.friends.pilllight.domain.repository.BagScannerRepository
import zero.friends.pilllight.domain.repository.DebugToolsController

class NoOpDebugToolsController : DebugToolsController {
    override suspend fun fireAlarmNow(
        scheduledAt: EpochMinute,
        override: DebugAlarmFireOverride,
    ): Boolean = false

    override suspend fun scheduleDelayedAlarm(
        scheduledAt: EpochMinute,
        delaySeconds: Int,
        override: DebugAlarmFireOverride,
    ): Boolean = false

    override fun openAlarmAlertPreview(
        scheduledAt: EpochMinute,
        isSnoozeTrigger: Boolean,
        forceLockedPreview: Boolean,
    ): Boolean = false

    override suspend fun loadScheduledAlarmsSnapshot(): DebugScheduledAlarmsSnapshot =
        DebugScheduledAlarmsSnapshot()

    override fun stopActiveAlarmRinging() = Unit

    override fun getEnvironmentInfo(): DebugEnvironmentInfo = DebugEnvironmentInfo()

    override fun stageDurScanPreview(scenario: DebugDurPreviewScenario) = Unit

    override fun sendTestNonFatalLog(): Boolean = false

    override fun triggerTestCrash() = Unit
}

object DebugToolsRegistry {
    @Volatile
    private var delegate: DebugToolsController = NoOpDebugToolsController()

    fun install(controller: DebugToolsController) {
        delegate = controller
    }

    fun reset() {
        delegate = NoOpDebugToolsController()
    }

    fun current(): DebugToolsController = delegate

    fun delegatingController(): DebugToolsController = object : DebugToolsController {
        override suspend fun fireAlarmNow(
            scheduledAt: EpochMinute,
            override: DebugAlarmFireOverride,
        ): Boolean = current().fireAlarmNow(scheduledAt, override)

        override suspend fun scheduleDelayedAlarm(
            scheduledAt: EpochMinute,
            delaySeconds: Int,
            override: DebugAlarmFireOverride,
        ): Boolean = current().scheduleDelayedAlarm(scheduledAt, delaySeconds, override)

        override fun openAlarmAlertPreview(
            scheduledAt: EpochMinute,
            isSnoozeTrigger: Boolean,
            forceLockedPreview: Boolean,
        ): Boolean = current().openAlarmAlertPreview(scheduledAt, isSnoozeTrigger, forceLockedPreview)

        override suspend fun loadScheduledAlarmsSnapshot(): DebugScheduledAlarmsSnapshot =
            current().loadScheduledAlarmsSnapshot()

        override fun stopActiveAlarmRinging() = current().stopActiveAlarmRinging()

        override fun getEnvironmentInfo(): DebugEnvironmentInfo = current().getEnvironmentInfo()

        override fun stageDurScanPreview(scenario: DebugDurPreviewScenario) =
            current().stageDurScanPreview(scenario)

        override fun sendTestNonFatalLog(): Boolean = current().sendTestNonFatalLog()

        override fun triggerTestCrash() = current().triggerTestCrash()
    }
}

object DebugDurScanOverrideStore {
    @Volatile
    private var pendingScenario: DebugDurPreviewScenario? = null

    fun stage(scenario: DebugDurPreviewScenario) {
        pendingScenario = scenario
    }

    fun consumePendingScenario(): DebugDurPreviewScenario? {
        val current = pendingScenario
        pendingScenario = null
        return current
    }

    fun clear() {
        pendingScenario = null
    }
}

class DebugInterceptingBagScannerRepository(
    private val delegate: BagScannerRepository,
) : BagScannerRepository {
    override fun stageCapturedBag(imageBytes: ByteArray, mimeType: String) {
        DebugDurScanOverrideStore.clear()
        delegate.stageCapturedBag(imageBytes, mimeType)
    }

    override suspend fun scanLatestCapturedBag(
        onStageChanged: (BagScanStage) -> Unit,
    ): ScannedPrescription {
        val scenario = DebugDurScanOverrideStore.consumePendingScenario()
            ?: return delegate.scanLatestCapturedBag(onStageChanged)
        return buildDebugPrescription(scenario)
    }

    override suspend fun reportManualCorrection(rawName: String, correctedDrug: DrugSummary) {
        delegate.reportManualCorrection(rawName, correctedDrug)
    }

    private fun buildDebugPrescription(scenario: DebugDurPreviewScenario): ScannedPrescription = when (scenario) {
        DebugDurPreviewScenario.SAFE -> ScannedPrescription(
            drugs = listOf(REBAMIPIDE, VITAMIN_D),
            dailyCount = 2,
            totalDays = 5,
            mealRelation = "식후 30분",
        )

        DebugDurPreviewScenario.WARN -> ScannedPrescription(
            drugs = listOf(TYLENOL_500, TYLENOL_ER),
            dailyCount = 3,
            totalDays = 3,
            mealRelation = "식후 30분",
        )

        DebugDurPreviewScenario.DANGER -> ScannedPrescription(
            drugs = listOf(ASPIRIN_100, IBUPROFEN_400),
            dailyCount = 2,
            totalDays = 3,
            mealRelation = "식후 30분",
        )

        DebugDurPreviewScenario.UNMATCHED -> ScannedPrescription(
            drugs = listOf(UNMATCHED_TEST_DRUG, REBAMIPIDE),
            dailyCount = 3,
            totalDays = 3,
            mealRelation = "식후 30분",
        )

        DebugDurPreviewScenario.SCAN_ERROR -> throw BagScanError(
            errorCode = "debug_simulated_error",
            userMessage = "약봉투 글씨가 흐려 인식하지 못했어요. 밝은 곳에서 다시 찍어 주세요.",
            isSystemFailure = false,
        )
    }

    private companion object {
        val TYLENOL_500 = DrugSummary(
            itemSeq = ItemSeq("202100001"),
            name = "타이레놀정 500mg",
            ingredientCode = IngredientCode("INGR_ACET"),
            ingredientName = "아세트아미노펜",
            efficacyGroup = "해열진통",
            oneLineEfficacy = "두통·발열 완화",
            cautionTag = "술 피하기",
        )
        val TYLENOL_ER = DrugSummary(
            itemSeq = ItemSeq("202100002"),
            name = "타이레놀8시간이알서방정",
            ingredientCode = IngredientCode("INGR_ACET"),
            ingredientName = "아세트아미노펜",
            efficacyGroup = "해열진통",
            oneLineEfficacy = "8시간 지속 통증 완화",
            cautionTag = "쪼개 먹기 금지",
            isExtendedRelease = true,
        )
        val REBAMIPIDE = DrugSummary(
            itemSeq = ItemSeq("202100005"),
            name = "레바미피드정 100mg",
            ingredientCode = IngredientCode("INGR_REBA"),
            ingredientName = "레바미피드",
            efficacyGroup = "위장보호",
            oneLineEfficacy = "위 점막 보호",
            cautionTag = "식후 30분",
        )
        val IBUPROFEN_400 = DrugSummary(
            itemSeq = ItemSeq("202100006"),
            name = "이부프로펜정 400mg",
            ingredientCode = IngredientCode("INGR_IBUP"),
            ingredientName = "이부프로펜",
            efficacyGroup = "소염진통",
            oneLineEfficacy = "염증·통증 완화",
            cautionTag = "식후 복용",
        )
        val ASPIRIN_100 = DrugSummary(
            itemSeq = ItemSeq("202100007"),
            name = "아스피린프로텍트정 100mg",
            ingredientCode = IngredientCode("INGR_ASPI"),
            ingredientName = "아스피린",
            efficacyGroup = "항혈전",
            oneLineEfficacy = "혈전 생성 예방",
            cautionTag = "출혈 주의",
        )
        val VITAMIN_D = DrugSummary(
            itemSeq = ItemSeq("202100010"),
            name = "비타민D",
            ingredientCode = IngredientCode("INGR_VITD"),
            ingredientName = "비타민D",
            efficacyGroup = "영양제",
            oneLineEfficacy = "뼈 건강 보조",
        )
        val UNMATCHED_TEST_DRUG = DrugSummary(
            itemSeq = ItemSeq("ocr_debug_unmatched_1"),
            name = "테스톨정 250mg(미매칭 테스트)",
        )
    }
}
