package org.famlogic.core.ledger

/**
 * Money in Budget is a whole number of minor units (cents) and never a float. These helpers turn what a person types into that number, and back
 * into words, without arithmetic on fractions. They match web/src/ledger/money.ts.
 */
object Money {
    /** Largest amount the server accepts, in minor units. */
    const val MAX_MINOR = 1_000_000_000_000_000L

    private val shape = Regex("^([+-]?)(\\d+)(?:[.,](\\d*))?$")

    /** "12", "12.5", "12,50", "-3.07" or "+4" as minor units for a currency with [digits] decimals; null for anything else. */
    fun parse(text: String, digits: Int): Long? {
        val m = shape.find(text.trim().replace(Regex("\\s"), "")) ?: return null
        val frac = m.groupValues[3]
        if (frac.length > digits) return null
        val whole = m.groupValues[2].trimStart('0').ifEmpty { "0" }
        if (whole.length > 16) return null
        val n = (whole + frac.padEnd(digits, '0')).toLongOrNull() ?: return null
        if (n > MAX_MINOR) return null
        return if (m.groupValues[1] == "-") -n else n
    }

    /** Minor units as an amount in the currency, keeping every digit the currency has: "−1,234.50 USD". */
    fun format(minor: Long, currency: String, digits: Int): String {
        val neg = minor < 0
        val abs = if (minor == Long.MIN_VALUE) Long.MAX_VALUE else Math.abs(minor)
        var base = 1L
        repeat(digits) { base *= 10 }
        val whole = grouped(abs / base)
        val text = if (digits > 0) whole + "." + (abs % base).toString().padStart(digits, '0') else whole
        return (if (neg) "\u2212" else "") + text + " " + currency
    }

    /** What goes in an amount box while a person edits an existing amount: plain digits, a dot for the decimal. */
    fun editable(minor: Long, digits: Int): String {
        val neg = minor < 0
        val abs = Math.abs(minor).toString().padStart(digits + 1, '0')
        val cut = abs.length - digits
        val text = if (digits > 0) abs.substring(0, cut) + "." + abs.substring(cut) else abs
        return (if (neg) "-" else "") + text
    }

    private fun grouped(n: Long): String {
        val s = n.toString()
        val out = StringBuilder()
        for ((i, ch) in s.withIndex()) {
            if (i > 0 && (s.length - i) % 3 == 0) out.append(',')
            out.append(ch)
        }
        return out.toString()
    }
}
