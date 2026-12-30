package org.famlogic.core.ui

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.famlogic.core.R

/** Letter shapes: the standard ones, or one of two open-licence faces some people find easier to read. */
enum class ReadingFont(val id: String, val label: String) {
    Standard("standard", "Standard"),
    Clear("clear", "Atkinson Hyperlegible (clear letters)"),
    Dyslexia("dyslexia", "OpenDyslexic (weighted letters)");

    /** The family for text, titles and controls alike (titles lose their serif); null keeps the standard faces. */
    val family: FontFamily? by lazy {
        when (this) {
            Standard -> null
            Clear -> FontFamily(Font(R.font.atkinson_hyperlegible_regular, FontWeight.Normal), Font(R.font.atkinson_hyperlegible_bold, FontWeight.Bold))
            Dyslexia -> FontFamily(Font(R.font.opendyslexic_regular, FontWeight.Normal), Font(R.font.opendyslexic_bold, FontWeight.Bold))
        }
    }
}

/** How far text grows over the view the person is in: one step and two steps up. */
enum class ReadingSize(val id: String, val label: String, val titleUp: Int, val bodyUp: Int) {
    Standard("standard", "Standard", 0, 0),
    Larger("larger", "Larger", 3, 2),
    Largest("largest", "Largest", 6, 4),
}

/** Line height, letter spacing in em. Wider is the most WCAG 1.4.12 asks a page to survive. */
enum class ReadingSpacing(val id: String, val label: String, val line: Float?, val letter: Float) {
    Standard("standard", "Standard", null, 0f),
    Wide("wide", "Wide", 1.6f, 0.05f),
    Wider("wider", "Wider", 1.8f, 0.12f),
}

enum class ReadingWeight(val id: String, val label: String) { Standard("standard", "Standard"), Bold("bold", "Bolder") }
enum class ReadingAlign(val id: String, val label: String) { Standard("standard", "Standard"), Left("left", "Always from the left") }
enum class ReadingWidth(val id: String, val label: String) { Standard("standard", "Standard"), Narrow("narrow", "Narrower") }

/**
 * How text is drawn, chosen by each person and kept on this device, the same six choices as the web client's
 * Reading settings. They change only how things look, never what a person may do. An id nobody knows falls
 * back to standard, never to a guess.
 */
data class Reading(
    val font: ReadingFont = ReadingFont.Standard,
    val size: ReadingSize = ReadingSize.Standard,
    val spacing: ReadingSpacing = ReadingSpacing.Standard,
    val weight: ReadingWeight = ReadingWeight.Standard,
    val align: ReadingAlign = ReadingAlign.Standard,
    val width: ReadingWidth = ReadingWidth.Standard,
) {
    val isStandard get() = this == Reading()

    /** What the bars at the edge keep: the letter shapes only, so a name is never cut off. */
    fun forBars() = Reading(font = font)

    companion object {
        private inline fun <reified E : Enum<E>> pick(id: String?, ids: (E) -> String, default: E): E =
            enumValues<E>().firstOrNull { ids(it) == id } ?: default

        fun from(font: String?, size: String?, spacing: String?, weight: String?, align: String?, width: String?) = Reading(
            pick(font, { it.id }, ReadingFont.Standard),
            pick(size, { it.id }, ReadingSize.Standard),
            pick(spacing, { it.id }, ReadingSpacing.Standard),
            pick(weight, { it.id }, ReadingWeight.Standard),
            pick(align, { it.id }, ReadingAlign.Standard),
            pick(width, { it.id }, ReadingWidth.Standard),
        )
    }
}
