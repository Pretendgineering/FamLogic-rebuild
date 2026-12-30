package org.famlogic.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.famlogic.core.design.Tokens

/** The colours of one theme and scheme, by the token names in contracts/design/tokens.yaml. */
@Immutable
class FamColors(private val values: Map<String, Long>) {
    private fun c(name: String) = Color(values.getValue(name))
    val bg get() = c("bg")
    val surface get() = c("surface")
    val surface2 get() = c("surface-2")
    val text get() = c("text")
    val muted get() = c("muted")
    val line get() = c("line")
    val accent get() = c("accent")
    val onAccent get() = c("on-accent")
    val accentSoft get() = c("accent-soft")
    val secondary get() = c("secondary")
    val danger get() = c("danger")
    val onDanger get() = c("on-danger")
    val sos get() = c("sos")
    val onSos get() = c("on-sos")
}

/** Sizes for the viewing mode. Fonts are in sp so the device's own font size still applies. */
@Immutable
class FamSizes(private val values: Map<String, Int>, size: ReadingSize = ReadingSize.Standard, private val touchUp: Int = 0) {
    /** The same sizes at another reading size; the bars use the standard one. */
    fun at(size: ReadingSize) = FamSizes(values, size, touchUp)
    val controlMin: Dp = (values.getValue("control-min") + touchUp).dp
    val fontTitle: TextUnit = (values.getValue("font-title") + size.titleUp).sp
    val fontCard: TextUnit = (values.getValue("font-card") + size.titleUp).sp
    val fontBody: TextUnit = (values.getValue("font-body") + size.bodyUp).sp
    val fontHint: TextUnit = (values.getValue("font-hint") + size.bodyUp).sp
}

private val LocalColors = staticCompositionLocalOf { FamColors(Tokens.themes.getValue(UiPrefs.DEFAULT_THEME).getValue("light")) }
private val LocalDark = staticCompositionLocalOf { false }
private val LocalReading = staticCompositionLocalOf { Reading() }
private val LocalVision = staticCompositionLocalOf { Vision.Standard }
private val LocalTouch = staticCompositionLocalOf { Touch() }
private val LocalSizes = staticCompositionLocalOf { FamSizes(Tokens.modes.getValue("standard")) }

/** Read the current look. Screens use these and never hard-code a colour, size or gap. */
object Fam {
    val colors: FamColors @Composable @ReadOnlyComposable get() = LocalColors.current
    val sizes: FamSizes @Composable @ReadOnlyComposable get() = LocalSizes.current

    /** A calendar's colour by its palette name, for the scheme showing now. Unknown names are gray. */
    @Composable
    fun eventColor(name: String): Color {
        val scheme = if (LocalDark.current) "dark" else "light"
        val set = Tokens.eventColors[name] ?: Tokens.eventColors.getValue("gray")
        val v = set.getValue(scheme)
        return Color(if (LocalVision.current == Vision.Mono) grey(v) else v)
    }

    /** Spacing steps 1 to 5 (4, 8, 12, 16, 24 dp). */
    fun space(step: Int): Dp = Tokens.space.getValue(step).dp

    /** Corner radius by name: badge, field, card, tile, button. */
    fun radius(name: String): Dp = Tokens.radius.getValue(name).dp

    /** Titles and names: the serif, unless the person chose other letter shapes, which then cover titles too. */
    val serif: FontFamily @Composable @ReadOnlyComposable get() = LocalReading.current.font.family ?: FontFamily.Serif
    val sans: FontFamily @Composable @ReadOnlyComposable get() = LocalReading.current.font.family ?: FamSans

    /** Touch and keyboard choices: control size, thick focus ring, ignore repeat presses, no movement. */
    val touch: Touch @Composable @ReadOnlyComposable get() = LocalTouch.current

    /** The colour-vision choice: a palette, black and white, or the theme's own colours. */
    val vision: Vision @Composable @ReadOnlyComposable get() = LocalVision.current

    /** How this person chose to read: letter shapes, spacing, weight, alignment and line length. */
    val reading: Reading @Composable @ReadOnlyComposable get() = LocalReading.current
}

/** The bars at the edge keep the person's letter shapes but a fixed size and normal spacing, so names are never cut off. */
@Composable
fun FamBars(content: @Composable () -> Unit) {
    val r = LocalReading.current
    CompositionLocalProvider(LocalReading provides r.forBars(), LocalSizes provides LocalSizes.current.at(ReadingSize.Standard), content = content)
}

/** The size of a label on the bars: 14, or 11 for OpenDyslexic, whose letters are wide. */
@Composable
@ReadOnlyComposable
fun barLabelSize(): TextUnit = if (LocalReading.current.font == ReadingFont.Dyslexia) 11.sp else 14.sp

private val FamSans = FontFamily.SansSerif

/** Whether this choice of Colors shows the dark scheme right now. */
fun SchemePref.isDark(systemDark: Boolean): Boolean = when (this) {
    SchemePref.Dark -> true
    SchemePref.Light -> false
    SchemePref.System -> systemDark
}

@Composable
fun FamTheme(prefs: UiPrefs, systemDark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (prefs.scheme.isDark(systemDark)) "dark" else "light"
    val colors = FamColors(withVision(Tokens.themes.getValue(prefs.theme).getValue(scheme), prefs.vision, prefs.theme, scheme))
    val sizes = FamSizes(Tokens.modes.getValue(prefs.mode.id), prefs.reading.size, prefs.touch.size.up)
    CompositionLocalProvider(LocalColors provides colors, LocalSizes provides sizes, LocalDark provides (scheme == "dark"), LocalReading provides prefs.reading, LocalVision provides prefs.vision, LocalTouch provides prefs.touch) { content() }
}

/** Text in the design system's own styles. */
@Composable
fun FamText(
    text: String,
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
    style: FamTextStyle = FamTextStyle.Body,
    color: Color = Fam.colors.text,
    weight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    softWrap: Boolean = true,
    textAlign: androidx.compose.ui.text.style.TextAlign? = null,
    textDecoration: androidx.compose.ui.text.style.TextDecoration? = null,
    size: TextUnit = TextUnit.Unspecified,
) {
    val r = Fam.reading
    // Always-from-the-left turns centred paragraphs to start at the left; one-line labels stay centred in their controls.
    val aligned = if (r.align == ReadingAlign.Left && textAlign == androidx.compose.ui.text.style.TextAlign.Center && maxLines != 1) androidx.compose.ui.text.style.TextAlign.Start else textAlign
    BasicText(
        text = if (style == FamTextStyle.Section) text.uppercase() else text,
        modifier = modifier,
        maxLines = maxLines,
        softWrap = softWrap,
        style = style.resolve(color, weight, size).let { it.copy(textAlign = aligned ?: it.textAlign, textDecoration = textDecoration ?: it.textDecoration) },
    )
}

/** Section is the small uppercase label that heads a group inside a page: hint size, bold, spaced, muted. */
enum class FamTextStyle { Title, Card, Body, Hint, Section, Head }

@Composable
private fun FamTextStyle.resolve(color: Color, weight: FontWeight?, size: TextUnit = TextUnit.Unspecified): TextStyle {
    val s = Fam.sizes
    val r = Fam.reading
    // Bolder makes running text semibold; titles and anything already given a weight keep it.
    val body = weight ?: if (r.weight == ReadingWeight.Bold) FontWeight.SemiBold else null
    val base = when (this) {
        FamTextStyle.Title -> TextStyle(color = color, fontSize = s.fontTitle, fontFamily = Fam.serif, fontWeight = weight ?: FontWeight.Bold)
        FamTextStyle.Card -> TextStyle(color = color, fontSize = s.fontCard, fontFamily = Fam.serif, fontWeight = weight ?: FontWeight.Bold)
        FamTextStyle.Body -> TextStyle(color = color, fontSize = s.fontBody, fontFamily = Fam.sans, fontWeight = body)
        FamTextStyle.Hint -> TextStyle(color = color, fontSize = s.fontHint, fontFamily = Fam.sans, fontWeight = body)
        // Head: a tile or section name, in the serif at body size.
        FamTextStyle.Head -> TextStyle(color = color, fontSize = s.fontBody, fontFamily = Fam.serif, fontWeight = weight ?: FontWeight.Bold)
        FamTextStyle.Section -> TextStyle(color = color, fontSize = s.fontHint, fontFamily = Fam.sans, fontWeight = weight ?: FontWeight.Bold, letterSpacing = 1.sp)
    }
    val sized = if (size != TextUnit.Unspecified) base.copy(fontSize = size) else base
    val sp = r.spacing
    if (sp == ReadingSpacing.Standard) return sized
    return sized.copy(
        lineHeight = (sized.fontSize.value * (sp.line ?: 1f)).sp,
        letterSpacing = if (this == FamTextStyle.Section) sized.letterSpacing else sp.letter.em,
    )
}

/**
 * The theme's colours with a colour-vision choice on top: a palette replaces only the colours that carry meaning (accent, secondary,
 * danger, SOS), so the theme keeps its backgrounds, text and lines; black and white greys everything. The High contrast theme keeps its own.
 */
fun withVision(base: Map<String, Long>, vision: Vision, theme: String, scheme: String): Map<String, Long> {
    if (theme == "contrast") return base
    return when (vision) {
        Vision.Standard -> base
        Vision.Mono -> base.mapValues { grey(it.value) }
        else -> base + (Tokens.visions[vision.id]?.get(scheme) ?: emptyMap())
    }
}
