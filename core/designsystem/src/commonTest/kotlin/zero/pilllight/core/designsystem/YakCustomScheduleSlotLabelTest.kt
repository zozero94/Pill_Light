package zero.pilllight.core.designsystem

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class YakCustomScheduleSlotLabelTest {

    @Test
    fun alarmSlotLabelFormatsDoseRoundWithoutMealPeriodParentheses() {
        val expected = listOf("1회차", "2회차", "3회차", "4회차", "5회차", "6회차")
        val forbiddenTerms = listOf("아침", "점심", "저녁", "취침")

        expected.forEachIndexed { idx, label ->
            val actual = alarmSlotLabel(idx)
            assertEquals(label, actual)
            forbiddenTerms.forEach { term ->
                assertFalse(actual.contains(term), "Expected no '$term' in '$actual'")
            }
        }
        assertEquals("1회차", alarmSlotLabel(-1))
    }
}
