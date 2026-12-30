package org.famlogic.core.ledger

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class MoneyTest {
    @Test fun readsWhatAPersonTypes() {
        assertEquals(1200L, Money.parse("12", 2))
        assertEquals(1250L, Money.parse("12.5", 2))
        assertEquals(1250L, Money.parse("12,50", 2))
        assertEquals(-307L, Money.parse("-3.07", 2))
        assertEquals(400L, Money.parse("+4", 2))
        assertEquals(5L, Money.parse("5", 0))
    }

    @Test fun refusesWhatItCannotKeepExactly() {
        assertNull(Money.parse("", 2))
        assertNull(Money.parse("1,234.50", 2))
        assertNull(Money.parse("12.345", 2))
        assertNull(Money.parse("12.5", 0))
        assertNull(Money.parse("abc", 2))
        assertNull(Money.parse("99999999999999999", 2))
        assertNull(Money.parse("10000000000000.01", 2))
    }

    @Test fun showsEveryDigitOfTheCurrency() {
        assertEquals("1,234.50 USD", Money.format(123450, "USD", 2))
        assertEquals("\u22120.07 USD", Money.format(-7, "USD", 2))
        assertEquals("3,000 JPY", Money.format(3000, "JPY", 0))
        assertEquals("0.000 KWD", Money.format(0, "KWD", 3))
    }

    @Test fun editingTextReadsBackAsTheSameAmount() {
        for (m in listOf(0L, 1L, 99L, 100L, -5L, 123456789L, -4321L)) assertEquals(m, Money.parse(Money.editable(m, 2), 2))
        assertEquals("-0.05", Money.editable(-5, 2))
        assertEquals("1.20", Money.editable(120, 2))
    }
}
