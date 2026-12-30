package org.famlogic.core.ui

import androidx.compose.foundation.Indication
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** How big buttons and fields are: the view's own minimum, or one or two steps up (web: 48, 56, 64; Easy Viewing 56, 64, 72). */
enum class TouchSize(val id: String, val label: String, val up: Int) {
    Standard("standard", "Standard", 0),
    Larger("larger", "Larger", 8),
    Largest("largest", "Largest", 16),
}

/**
 * Touch and keyboard choices, kept on this device like the view and colours; they change only how things are reached, never
 * what anyone may do. An id nobody knows falls back to standard.
 */
data class Touch(
    val size: TouchSize = TouchSize.Standard,
    /** A 5 dp accent ring, with a gap, around the control the keyboard or a switch is on. */
    val thickFocus: Boolean = false,
    /** A second press of the same control within 0.7 seconds is ignored. */
    val ignoreRepeat: Boolean = false,
    /** No animations or transitions of the app's own, even when the device allows them. */
    val noMovement: Boolean = false,
) {
    val isStandard get() = this == Touch()

    companion object {
        const val REPEAT_MS = 700L
        fun from(size: String?, focus: String?, repeat: String?, movement: String?) = Touch(
            TouchSize.entries.firstOrNull { it.id == size } ?: TouchSize.Standard,
            focus == "on", repeat == "on", movement == "off",
        )
    }
}

/**
 * Clickable for every control in the app. It does what [clickable] does, and also follows the person's touch and keyboard choices:
 * a repeat press within 0.7 seconds is ignored when they ask for that, and a thick ring shows where the keyboard or a switch is.
 */
fun Modifier.famClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val touch = Fam.touch
    val c = Fam.colors
    var last by remember { mutableLongStateOf(0L) }
    val source = interactionSource ?: remember { MutableInteractionSource() }
    // Focus interactions come from the keyboard or a switch; a touch never focuses a control.
    val focused by source.collectIsFocusedAsState()
    val defaultIndication = LocalIndication.current
    val press = {
        val now = System.nanoTime() / 1_000_000
        if (!(touch.ignoreRepeat && last != 0L && now - last < Touch.REPEAT_MS)) { last = now; onClick() }
    }
    val ringed = if (touch.thickFocus) {
        Modifier.drawWithContent {
            drawContent()
            if (focused) {
                val r = CornerRadius(8.dp.toPx())
                // A gap in the surface colour inside the edge, then the accent ring outside it.
                drawRoundRect(c.surface, Offset(1.5.dp.toPx(), 1.5.dp.toPx()), Size(size.width - 3.dp.toPx(), size.height - 3.dp.toPx()), r, Stroke(3.dp.toPx()))
                drawRoundRect(c.accent, Offset(-2.5.dp.toPx(), -2.5.dp.toPx()), Size(size.width + 5.dp.toPx(), size.height + 5.dp.toPx()), r, Stroke(5.dp.toPx()))
            }
        }
    } else Modifier
    val base = this.then(ringed)
    return@composed base.clickable(interactionSource = source, indication = if (interactionSource == null && indication == null) defaultIndication else indication, enabled = enabled, onClickLabel = onClickLabel, role = role, onClick = press)
}
