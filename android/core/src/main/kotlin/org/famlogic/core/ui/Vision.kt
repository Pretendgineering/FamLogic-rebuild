package org.famlogic.core.ui

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Colours for colour vision, the same four choices as the web client: two palettes that keep accent, secondary and danger
 * apart for the people they are named for, and black and white. Chosen on top of any theme (not the High contrast one,
 * which keeps its own colours), kept on this device, and a look only. Colour is never the only cue anyway.
 */
enum class Vision(val id: String, val label: String, val note: String) {
    Standard("standard", "Standard", "The theme's own colours."),
    RedGreen("red-green", "Red-green safe", "Blue, burnt orange and crimson, kept apart for protanopia and deuteranopia."),
    BlueYellow("blue-yellow", "Blue-yellow safe", "Teal, purple and red, kept apart for tritanopia."),
    Mono("mono", "Black and white", "Everything in greys.");

    companion object {
        fun from(id: String?): Vision = entries.firstOrNull { it.id == id } ?: Standard
    }
}

/** Every colour as its grey, by brightness as the eye sees it; the alpha stays. */
fun grey(argb: Long): Long {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    val y = Math.round(0.2126 * r + 0.7152 * g + 0.0722 * b)
    return (argb and 0xFF000000L) or (y shl 16) or (y shl 8) or y
}

private fun poly(vararg p: Float) = GenericShape { size, _ ->
    for (i in p.indices step 2) {
        val x = p[i] * size.width
        val y = p[i + 1] * size.height
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

private val ring = GenericShape { size, _ ->
    fillType = PathFillType.EvenOdd
    addOval(Rect(Offset.Zero, size))
    val inset = size.width * 0.31f
    addOval(Rect(Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset)))
}

private val hollowSquare = GenericShape { size, _ ->
    fillType = PathFillType.EvenOdd
    addRect(Rect(Offset.Zero, size))
    addRect(Rect(Offset(size.width * 0.25f, size.height * 0.25f), Size(size.width * 0.5f, size.height * 0.5f)))
}

private val shapes: Map<String, Shape> = mapOf(
    "red" to CircleShape,
    "orange" to RoundedCornerShape(2.dp),
    "yellow" to poly(0.5f, 0f, 1f, 1f, 0f, 1f),
    "green" to poly(0.5f, 0f, 1f, 0.5f, 0.5f, 1f, 0f, 0.5f),
    "teal" to ring,
    "blue" to poly(0f, 0f, 1f, 0f, 0.5f, 1f),
    "indigo" to poly(0.25f, 0.05f, 0.75f, 0.05f, 1f, 0.5f, 0.75f, 0.95f, 0.25f, 0.95f, 0f, 0.5f),
    "purple" to poly(0.35f, 0f, 0.65f, 0f, 0.65f, 0.35f, 1f, 0.35f, 1f, 0.65f, 0.65f, 0.65f, 0.65f, 1f, 0.35f, 1f, 0.35f, 0.65f, 0f, 0.65f, 0f, 0.35f, 0.35f, 0.35f),
    "pink" to poly(0.5f, 0f, 0.61f, 0.35f, 0.98f, 0.35f, 0.68f, 0.57f, 0.79f, 0.91f, 0.5f, 0.7f, 0.21f, 0.91f, 0.32f, 0.57f, 0.02f, 0.35f, 0.39f, 0.35f),
    "brown" to RoundedCornerShape(2.dp),
    "gray" to hollowSquare,
)

/** A calendar colour's own shape for when a palette or black and white is chosen; round dots otherwise. */
@androidx.compose.runtime.Composable
@androidx.compose.runtime.ReadOnlyComposable
fun Fam.dotShape(colorName: String): Shape = if (vision == Vision.Standard) CircleShape else shapes[colorName] ?: CircleShape

/** Brown is a wide bar, the rest are square marks. */
@androidx.compose.runtime.Composable
@androidx.compose.runtime.ReadOnlyComposable
fun Fam.dotWidthFactor(colorName: String): Float = if (vision != Vision.Standard && colorName == "brown") 2.5f else 1f
