package zero.pilllight.shared

import androidx.compose.runtime.saveable.SaverScope
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.ItemSeq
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
            QuickSearchModalState.ReplaceDurDrug(
                sessionId = 9,
                targetItemSeq = ItemSeq("ocr_keltu"),
                existingDrugs = listOf(
                    BagDrugRef(ItemSeq("100"), "타이레놀정"),
                    BagDrugRef(ItemSeq("manual_1"), "직접약"),
                ),
            ),
        )

        for (original in cases) {
            val saved = with(QuickSearchModalStateSaver) { saverScope.save(original) }
            val restored = QuickSearchModalStateSaver.restore(saved!!)
            assertEquals(original, restored)
        }

        // Legacy 3-element payload remains compatible
        assertEquals(
            QuickSearchModalState.ReplaceDurDrug(sessionId = 3, targetItemSeq = ItemSeq("ocr_old")),
            QuickSearchModalStateSaver.restore(listOf("replace", 3, "ocr_old")),
        )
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
}
