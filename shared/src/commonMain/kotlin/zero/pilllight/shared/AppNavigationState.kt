package zero.pilllight.shared

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.PrescriptionId

internal data class AppToastMessage(
    val id: Long,
    val message: String,
    val severity: DurSignal? = null,
)

internal data class ToastBannerDisplay(
    val message: String,
    val severity: DurSignal?,
    val showAlertIcon: Boolean,
)

internal fun resolveToastBannerDisplay(
    active: AppToastMessage?,
    retained: AppToastMessage?,
): ToastBannerDisplay {
    val displayed = active ?: retained
    val severity = displayed?.severity
    val showAlertIcon = severity in listOf(DurSignal.DANGER, DurSignal.WARN)
    return ToastBannerDisplay(
        message = displayed?.message.orEmpty(),
        severity = severity,
        showAlertIcon = showAlertIcon,
    )
}

internal enum class AppRootRoute(val analyticsName: String) {
    SPLASH("splash"),
    ONBOARDING("onboarding"),
    HOME("home"),
    MONTHLY_CALENDAR("monthly_calendar"),
    MY_BAGS("my_bags"),
    BAG_DETAIL("bag_detail"),
    CAMERA("camera"),
    DUR_RESULT("dur_result"),
    SETTINGS("settings"),
    DEBUG("debug"),
}

internal enum class MainSubRoute {
    HOME,
    MONTHLY_CALENDAR,
    MY_BAGS,
    BAG_DETAIL,
    CAMERA,
    DUR_RESULT,
    SETTINGS,
    DEBUG,
}

private const val MAX_SAVED_DUR_BAG_DRUGS = 20
private const val MAX_SAVED_ITEM_SEQ_LEN = 64
private const val MAX_SAVED_DRUG_NAME_LEN = 120
private const val ADD_TO_DUR_HEADER_SIZE = 3
private const val ADD_TO_DUR_PAIR_STRIDE = 2

internal sealed interface QuickSearchModalState {
    data object Hidden : QuickSearchModalState
    data class AddMedication(val sessionId: Int, val targetFolderId: FolderId?) : QuickSearchModalState
    data class AddToBag(val sessionId: Int, val cardGroupId: CardGroupId) : QuickSearchModalState
    data class AddToDurBag(
        val sessionId: Int,
        val existingDrugs: List<BagDrugRef>,
    ) : QuickSearchModalState
    data class ReplaceDurDrug(
        val sessionId: Int,
        val targetItemSeq: ItemSeq,
        val existingDrugs: List<BagDrugRef> = emptyList(),
    ) : QuickSearchModalState
}

internal val QuickSearchModalState.isDurScoped: Boolean
    get() = this is QuickSearchModalState.ReplaceDurDrug || this is QuickSearchModalState.AddToDurBag

internal val QuickSearchModalStateSaver: Saver<QuickSearchModalState, Any> = listSaver(
    save = { state ->
        when (state) {
            QuickSearchModalState.Hidden -> listOf("hidden")
            is QuickSearchModalState.AddMedication -> listOf("add", state.sessionId, state.targetFolderId?.value)
            is QuickSearchModalState.AddToBag -> listOf("add_to_bag", state.sessionId, state.cardGroupId.value)
            is QuickSearchModalState.AddToDurBag -> {
                val capped = state.existingDrugs.take(MAX_SAVED_DUR_BAG_DRUGS)
                buildList {
                    add("add_to_dur")
                    add(state.sessionId)
                    add(capped.size)
                    for (drug in capped) {
                        add(drug.itemSeq.value.take(MAX_SAVED_ITEM_SEQ_LEN))
                        add(drug.name.take(MAX_SAVED_DRUG_NAME_LEN))
                    }
                }
            }
            is QuickSearchModalState.ReplaceDurDrug -> {
                val capped = state.existingDrugs.take(MAX_SAVED_DUR_BAG_DRUGS)
                buildList {
                    add("replace")
                    add(state.sessionId)
                    add(state.targetItemSeq.value.take(MAX_SAVED_ITEM_SEQ_LEN))
                    add(capped.size)
                    for (drug in capped) {
                        add(drug.itemSeq.value.take(MAX_SAVED_ITEM_SEQ_LEN))
                        add(drug.name.take(MAX_SAVED_DRUG_NAME_LEN))
                    }
                }
            }
        }
    },
    restore = { saved ->
        when (saved.firstOrNull()) {
            "add" -> QuickSearchModalState.AddMedication(
                sessionId = saved.getOrNull(1) as? Int ?: 0,
                targetFolderId = (saved.getOrNull(2) as? String)?.takeIf { it.isNotBlank() }?.let(::FolderId),
            )
            "add_to_bag" -> {
                val groupId = (saved.getOrNull(2) as? String)?.takeIf { it.isNotBlank() }
                if (groupId != null) {
                    QuickSearchModalState.AddToBag(
                        sessionId = saved.getOrNull(1) as? Int ?: 0,
                        cardGroupId = CardGroupId(groupId),
                    )
                } else {
                    QuickSearchModalState.Hidden
                }
            }
            "add_to_dur" -> {
                val sessionId = saved.getOrNull(1) as? Int
                val pairCount = saved.getOrNull(2) as? Int
                val expectedSize = if (pairCount != null && pairCount in 0..MAX_SAVED_DUR_BAG_DRUGS) {
                    ADD_TO_DUR_HEADER_SIZE + pairCount * ADD_TO_DUR_PAIR_STRIDE
                } else {
                    -1
                }
                if (sessionId == null || pairCount == null || saved.size != expectedSize) {
                    QuickSearchModalState.Hidden
                } else {
                    val drugs = ArrayList<BagDrugRef>(pairCount)
                    var valid = true
                    for (i in 0 until pairCount) {
                        val base = ADD_TO_DUR_HEADER_SIZE + i * ADD_TO_DUR_PAIR_STRIDE
                        val seq = saved.getOrNull(base) as? String
                        val name = saved.getOrNull(base + 1) as? String
                        if (seq == null || name == null) {
                            valid = false
                            break
                        }
                        drugs.add(
                            BagDrugRef(
                                itemSeq = ItemSeq(seq.take(MAX_SAVED_ITEM_SEQ_LEN)),
                                name = name.take(MAX_SAVED_DRUG_NAME_LEN),
                            ),
                        )
                    }
                    if (valid) {
                        QuickSearchModalState.AddToDurBag(sessionId = sessionId, existingDrugs = drugs)
                    } else {
                        QuickSearchModalState.Hidden
                    }
                }
            }
            "replace" -> {
                val seq = (saved.getOrNull(2) as? String)?.takeIf { it.isNotBlank() }
                if (seq == null) {
                    QuickSearchModalState.Hidden
                } else if (saved.size == 3) {
                    // Backward compatibility with legacy 3-element payload
                    QuickSearchModalState.ReplaceDurDrug(
                        sessionId = saved.getOrNull(1) as? Int ?: 0,
                        targetItemSeq = ItemSeq(seq.take(MAX_SAVED_ITEM_SEQ_LEN)),
                    )
                } else {
                    val sessionId = saved.getOrNull(1) as? Int
                    val pairCount = saved.getOrNull(3) as? Int
                    val headerSize = 4
                    val expectedSize = if (pairCount != null && pairCount in 0..MAX_SAVED_DUR_BAG_DRUGS) {
                        headerSize + pairCount * ADD_TO_DUR_PAIR_STRIDE
                    } else {
                        -1
                    }
                    if (sessionId == null || pairCount == null || saved.size != expectedSize) {
                        QuickSearchModalState.Hidden
                    } else {
                        val drugs = ArrayList<BagDrugRef>(pairCount)
                        var valid = true
                        for (i in 0 until pairCount) {
                            val base = headerSize + i * ADD_TO_DUR_PAIR_STRIDE
                            val itemSeq = saved.getOrNull(base) as? String
                            val name = saved.getOrNull(base + 1) as? String
                            if (itemSeq == null || name == null) {
                                valid = false
                                break
                            }
                            drugs.add(
                                BagDrugRef(
                                    itemSeq = ItemSeq(itemSeq.take(MAX_SAVED_ITEM_SEQ_LEN)),
                                    name = name.take(MAX_SAVED_DRUG_NAME_LEN),
                                ),
                            )
                        }
                        if (valid) {
                            QuickSearchModalState.ReplaceDurDrug(
                                sessionId = sessionId,
                                targetItemSeq = ItemSeq(seq.take(MAX_SAVED_ITEM_SEQ_LEN)),
                                existingDrugs = drugs,
                            )
                        } else {
                            QuickSearchModalState.Hidden
                        }
                    }
                }
            }
            else -> QuickSearchModalState.Hidden
        }
    },
)

internal class RouteViewModelStoreHolder : ViewModel() {
    private val stores = HashMap<String, ViewModelStore>()

    fun ownerFor(key: String): ViewModelStoreOwner {
        val store = stores.getOrPut(key) { ViewModelStore() }
        return object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = store
        }
    }

    fun clearKey(key: String) {
        stores.remove(key)?.clear()
    }

    fun clearKeysWithPrefix(prefix: String, keepKey: String? = null) {
        val toRemove = stores.keys.filter { it.startsWith(prefix) && it != keepKey }
        toRemove.forEach { key -> stores.remove(key)?.clear() }
    }

    override fun onCleared() {
        stores.values.forEach { it.clear() }
        stores.clear()
    }
}

internal fun encodeBagDetailTarget(target: BagDetailTarget): String = target.storageKey

internal fun decodeBagDetailTarget(raw: String): BagDetailTarget? = when {
    raw.startsWith("active:") -> raw.removePrefix("active:")
        .takeIf { it.isNotBlank() }
        ?.let { BagDetailTarget.ActiveGroup(CardGroupId(it)) }
    raw.startsWith("completed:") -> raw.removePrefix("completed:")
        .takeIf { it.isNotBlank() }
        ?.let { BagDetailTarget.CompletedBag(PrescriptionId(it)) }
    raw.isNotBlank() -> BagDetailTarget.ActiveGroup(CardGroupId(raw))
    else -> null
}

internal sealed interface PendingDurDrugMutation {
    data object None : PendingDurDrugMutation
    data class Replace(val targetItemSeq: ItemSeq, val replacement: DrugSummary) : PendingDurDrugMutation
    data class Add(val drug: DrugSummary) : PendingDurDrugMutation
}

internal enum class InAppCameraPermissionFlow {
    IDLE,
    AWAITING_SYSTEM_RESULT,
    DENIED_REQUIRES_SETTINGS,
}

internal enum class InAppNotificationPermissionFlow {
    IDLE,
    AWAITING_SYSTEM_RESULT,
    SETTINGS_DIALOG_VISIBLE,
}

// Never persist in-flight OS prompt state across process death where the callback is lost.
internal val NotificationPermissionFlowSaver: Saver<String, String> = Saver(
    save = { current ->
        if (current == InAppNotificationPermissionFlow.AWAITING_SYSTEM_RESULT.name) {
            InAppNotificationPermissionFlow.IDLE.name
        } else {
            current
        }
    },
    restore = { saved ->
        if (saved == InAppNotificationPermissionFlow.SETTINGS_DIALOG_VISIBLE.name) {
            saved
        } else {
            InAppNotificationPermissionFlow.IDLE.name
        }
    },
)

internal enum class DurResultLogStage {
    WAITING_FOR_SPIN,
    SPINNING_SEEN,
    LOGGED,
}
