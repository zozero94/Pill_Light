package zero.friends.pilllight.shared

import androidx.compose.runtime.saveable.SaverScope
import zero.friends.pilllight.core.model.BagDrugRef
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.ItemSeq
import kotlin.test.Test
import kotlin.test.assertEquals

class QuickSearchModalStateSaverTest {

    private val saverScope = SaverScope { true }

    @Test
    fun roundTripsHiddenAddAndReplaceStates() {
        val cases = listOf(
            QuickSearchModalState.Hidden,
            QuickSearchModalState.AddMedication(sessionId = 1, targetFolderId = null),
            QuickSearchModalState.AddMedication(sessionId = 2, targetFolderId = FolderId("folder-vit")),
            QuickSearchModalState.AddToBag(sessionId = 4, cardGroupId = CardGroupId("grp-cold")),
            QuickSearchModalState.AddToDurBag(
                sessionId = 5,
                existingDrugs = listOf(
                    BagDrugRef(ItemSeq("100"), "타이레놀정"),
                    BagDrugRef(ItemSeq("200"), "레바미피드정"),
                ),
            ),
            QuickSearchModalState.AddToDurBag(sessionId = 6, existingDrugs = emptyList()),
            QuickSearchModalState.ReplaceDurDrug(sessionId = 3, targetItemSeq = ItemSeq("ocr_keltu")),
        )

        for (original in cases) {
            val saved = with(QuickSearchModalStateSaver) { saverScope.save(original) }
            val restored = QuickSearchModalStateSaver.restore(saved!!)
            assertEquals(original, restored)
        }
    }

    @Test
    fun corruptedPayloadsFallbackSafelyToHiddenOrNullFolder() {
        assertEquals(
            QuickSearchModalState.Hidden,
            QuickSearchModalStateSaver.restore(listOf("unknown", 1, "x")),
        )
        assertEquals(
            QuickSearchModalState.Hidden,
            QuickSearchModalStateSaver.restore(listOf("replace", 3, "")),
        )
        assertEquals(
            QuickSearchModalState.Hidden,
            QuickSearchModalStateSaver.restore(listOf("replace", 3, null)),
        )
        assertEquals(
            QuickSearchModalState.AddMedication(sessionId = 0, targetFolderId = null),
            QuickSearchModalStateSaver.restore(listOf("add", "not-int", "")),
        )
        assertEquals(
            QuickSearchModalState.Hidden,
            QuickSearchModalStateSaver.restore(listOf("add_to_bag", 4, "")),
        )
        assertEquals(
            QuickSearchModalState.Hidden,
            QuickSearchModalStateSaver.restore(listOf("add_to_bag", 4, null)),
        )
        assertEquals(
            QuickSearchModalState.Hidden,
            QuickSearchModalStateSaver.restore(listOf("add_to_bag")),
        )
        assertEquals(
            QuickSearchModalState.Hidden,
            QuickSearchModalStateSaver.restore(listOf("add_to_dur", "bad")),
        )
        assertEquals(
            QuickSearchModalState.Hidden,
            QuickSearchModalStateSaver.restore(listOf("add_to_dur", 8, 2, "100", "약A", "truncated")),
        )
        assertEquals(
            QuickSearchModalState.Hidden,
            QuickSearchModalStateSaver.restore(listOf<Any?>("add_to_dur", 8, -1)),
        )
        assertEquals(
            QuickSearchModalState.Hidden,
            QuickSearchModalStateSaver.restore(listOf<Any?>("add_to_dur", 8, 21)),
        )
    }

    @Test
    fun nativeScannerSessionStateSaverRoundTripsAndHandlesCorruptedPayloads() {
        val cases = listOf(
            NativeScannerSessionState.Idle,
            NativeScannerSessionState.Launched(sessionId = 3),
            NativeScannerSessionState.Fallback(sessionId = 7),
        )
        for (original in cases) {
            val saved = with(NativeScannerSessionStateSaver) { saverScope.save(original) }
            val restored = NativeScannerSessionStateSaver.restore(saved!!)
            assertEquals(original, restored)
        }
        assertEquals(
            NativeScannerSessionState.Idle,
            NativeScannerSessionStateSaver.restore(emptyList<Any>()),
        )
        assertEquals(
            NativeScannerSessionState.Idle,
            NativeScannerSessionStateSaver.restore(listOf("launched", "bad")),
        )
        assertEquals(
            NativeScannerSessionState.Idle,
            NativeScannerSessionStateSaver.restore(listOf("fallback")),
        )
    }
}
