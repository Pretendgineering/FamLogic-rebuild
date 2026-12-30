package org.famlogic.core.health

import org.junit.Assert.assertEquals
import org.junit.Test

class MedicineWordsTest {
    @Test fun theGapIsSaidInHoursOrMinutes() {
        assertEquals("No time between doses set", MedicineWords.gapWords(0))
        assertEquals("At least 1 hour between doses", MedicineWords.gapWords(60))
        assertEquals("At least 4 hours between doses", MedicineWords.gapWords(240))
        assertEquals("At least 45 minutes between doses", MedicineWords.gapWords(45))
        assertEquals("At least 1 h 30 min between doses", MedicineWords.gapWords(90))
    }

    @Test fun aTypedGapBecomesWholeMinutesOrIsRefused() {
        assertEquals(0, MedicineWords.gapMinutes("", true))
        assertEquals(90, MedicineWords.gapMinutes("1,5", true))
        assertEquals(45, MedicineWords.gapMinutes("45", false))
        assertEquals(-1, MedicineWords.gapMinutes("1.5", false))
        assertEquals(-1, MedicineWords.gapMinutes("two", true))
        assertEquals(-1, MedicineWords.gapMinutes("-1", true))
        assertEquals(-1, MedicineWords.gapMinutes("200", true))
        assertEquals("1.5".let { "90" to false }, MedicineWords.gapFields(90).let { it.first to it.second })
        assertEquals("4" to true, MedicineWords.gapFields(240))
    }
}
