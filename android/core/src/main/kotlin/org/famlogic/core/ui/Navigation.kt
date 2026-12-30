package org.famlogic.core.ui

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A plain line icon from an SVG path on a 24 by 24 grid, the same paths the web uses, drawn in [color]. */
@Composable
fun FamIcon(paths: List<String>, modifier: Modifier = Modifier, size: Dp = 24.dp, color: Color = Fam.colors.text) {
    val parsed = remember(paths) { paths.map { PathParser().parsePathString(it).toPath() } }
    Canvas(modifier.size(size)) {
        val k = this.size.width / 24f
        withTransform({ scale(k, k, pivot = Offset.Zero) }) {
            for (p in parsed) drawPath(p, color, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

data class NavItem(val id: String, val label: String, val icon: List<String>)

/** More tabs than this do not fit one phone row with their full names, so the track scrolls sideways. */
const val TABS_BEFORE_SCROLLING = 4

/**
 * Tabs: a pill track in the quiet fill with the chosen tab raised on the surface. They switch views of one thing. In Easy Viewing
 * they are two per row so a label is never squeezed. Past [TABS_BEFORE_SCROLLING] the track scrolls sideways with every name whole,
 * and a small still arrow at the end says there is more; the chosen tab is brought into view.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FamTabs(items: List<NavItem>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = Fam.colors
    val easy = Fam.sizes.controlMin >= 56.dp
    val track = modifier
        .fillMaxWidth()
        .background(c.surface2, RoundedCornerShape(Fam.radius("button")))
        .padding(Fam.space(1))
        .semantics { contentDescription = "Tabs" }
    if (!easy && items.size > TABS_BEFORE_SCROLLING) {
        val scroll = androidx.compose.foundation.rememberScrollState()
        val index = items.indexOfFirst { it.id == selected }.coerceAtLeast(0)
        // Bring the chosen tab into view: tabs are about the same width, so its share of the track is a good guide.
        androidx.compose.runtime.LaunchedEffect(selected, scroll.maxValue) {
            if (items.size > 1) scroll.scrollTo(scroll.maxValue * index / (items.size - 1))
        }
        Row(track, verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(Fam.space(1))) {
                for (it in items) Tab(it, it.id == selected, { onSelect(it.id) }, Modifier)
            }
            // The arrow's room is always kept, so showing and hiding it never changes the track's width.
            FamText("\u203A", color = if (scroll.canScrollForward) c.muted else androidx.compose.ui.graphics.Color.Transparent, weight = FontWeight.Bold, modifier = Modifier.padding(horizontal = Fam.space(2)).clearAndSetSemantics {})
        }
        return
    }
    FlowRow(
        track,
        horizontalArrangement = Arrangement.spacedBy(Fam.space(1)),
        verticalArrangement = Arrangement.spacedBy(Fam.space(1)),
        maxItemsInEachRow = if (easy) 2 else items.size,
    ) {
        for (it in items) Tab(it, it.id == selected, { onSelect(it.id) }, Modifier.weight(1f))
    }
}

@Composable
private fun Tab(item: NavItem, isSelected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = Fam.colors
    val shape = RoundedCornerShape(Fam.radius("button"))
    Box(
        modifier
            .defaultMinSize(minHeight = Fam.sizes.controlMin)
            .then(if (isSelected) Modifier.shadow(2.dp, shape, clip = false).background(c.surface, shape) else Modifier)
            .semantics { selected = isSelected }
            .famClickable(role = Role.Tab, onClick = onClick, interactionSource = remember { MutableInteractionSource() }, indication = null)
            .padding(horizontal = Fam.space(2), vertical = Fam.space(2)),
        contentAlignment = Alignment.Center,
    ) {
        FamText(item.label, color = if (isSelected) c.text else c.muted, weight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center, size = barLabelSize())
    }
}

/** The bar at the bottom of the app: where a person is, and the other places they can go. */
@Composable
fun FamBottomBar(items: List<NavItem>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) = FamBars { FamBottomBarBody(items, selected, onSelect, modifier) }

@Composable
private fun FamBottomBarBody(items: List<NavItem>, selected: String, onSelect: (String) -> Unit, modifier: Modifier) {
    val c = Fam.colors
    Row(
        modifier
            .fillMaxWidth()
            .background(c.surface)
            .border(1.dp, c.line)
            .padding(horizontal = Fam.space(2), vertical = Fam.space(1))
            .semantics { contentDescription = "Main places" },
        horizontalArrangement = Arrangement.spacedBy(Fam.space(1)),
    ) {
        for (it in items) {
            val isSel = it.id == selected
            Column(
                Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = Fam.sizes.controlMin)
                    .semantics { this.selected = isSel; if (isSel) stateDescription = "Current place" }
                    .famClickable(role = Role.Tab, onClick = { onSelect(it.id) }, interactionSource = remember { MutableInteractionSource() }, indication = null)
                    .padding(vertical = Fam.space(1)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PlaceIcon(it, isSel, width = 64.dp)
                FamText(it.label, style = FamTextStyle.Hint, color = if (isSel) c.text else c.muted, weight = if (isSel) FontWeight.Bold else null, size = barLabelSize())
            }
        }
    }
}

/** An icon in a pill: the current place has the soft accent behind it; icons are in the second colour. */
@Composable
private fun PlaceIcon(item: NavItem, isSelected: Boolean, width: Dp) {
    val c = Fam.colors
    Box(
        Modifier.size(width = width, height = 32.dp).background(if (isSelected) c.accentSoft else Color.Transparent, RoundedCornerShape(999.dp)),
        contentAlignment = Alignment.Center,
    ) { FamIcon(item.icon, color = if (isSelected) c.text else c.secondary) }
}

/** The rail for tablets and wide screens: on the right on Android. One place per item, an icon pill over its label. */
@Composable
fun FamRail(items: List<NavItem>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) = FamBars { FamRailBody(items, selected, onSelect, modifier) }

@Composable
private fun FamRailBody(items: List<NavItem>, selected: String, onSelect: (String) -> Unit, modifier: Modifier) {
    val c = Fam.colors
    androidx.compose.foundation.layout.Column(
        modifier.width(92.dp).fillMaxHeight().padding(vertical = Fam.space(3)).semantics { contentDescription = "Main places" },
        verticalArrangement = Arrangement.spacedBy(Fam.space(2)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (it in items) {
            val isSel = it.id == selected
            Column(
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = Fam.sizes.controlMin)
                    .semantics { this.selected = isSel; if (isSel) stateDescription = "Current place" }
                    .famClickable(role = Role.Tab, onClick = { onSelect(it.id) }, interactionSource = remember { MutableInteractionSource() }, indication = null)
                    .padding(vertical = Fam.space(1)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PlaceIcon(it, isSel, width = 52.dp)
                FamText(it.label, style = FamTextStyle.Hint, color = if (isSel) c.text else c.muted, weight = FontWeight.Bold, size = barLabelSize())
            }
        }
    }
}

/** A square tick box with the check drawn in, at least the control size to tap. Shows done with a tick, never colour alone. */
@Composable
fun FamCheckbox(checked: Boolean, onChange: (Boolean) -> Unit, label: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Fam.colors
    Box(
        modifier
            .defaultMinSize(Fam.sizes.controlMin, Fam.sizes.controlMin)
            .semantics { contentDescription = label; stateDescription = if (checked) "Done" else "Not done"; if (!enabled) disabled() }
            .famClickable(enabled = enabled, role = Role.Checkbox, onClick = { onChange(!checked) }, interactionSource = remember { MutableInteractionSource() }, indication = null),
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (enabled) c.accent else c.muted
        Canvas(Modifier.size(28.dp)) {
            val k = size.width / 24f
            withTransform({ scale(k, k, pivot = Offset.Zero) }) {
                drawRoundRect(tint, topLeft = Offset(3.5f, 3.5f), size = Size(17f, 17f), cornerRadius = CornerRadius(4f), style = Stroke(2f))
                if (checked) drawPath(PathParser().parsePathString("m8 12.5 3 3 5-6.5").toPath(), tint, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
