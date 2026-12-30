package org.famlogic.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import org.famlogic.core.home.HomeEditor
import org.famlogic.core.home.HomeState
import org.famlogic.core.home.TileCatalog
import org.famlogic.core.home.TileItem
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/**
 * Put one tile exactly where it should go by choosing its page, column, row and size: an alternative to dragging and the Alt
 * and arrow keys for people who cannot drag, the same as the web's Place button. A tile in the way moves down.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaceTilePanel(state: HomeState.Ready, editor: HomeEditor) {
    if (state.grid.items.isEmpty()) return
    var placing by rememberSaveable { mutableStateOf<String?>(null) }
    val item = state.grid.items.firstOrNull { it.id == placing }
    FamCard(title = if (item == null) "Place a tile" else "Place ${HomeEditor.labelOf(item.tile)}") {
        if (item == null) {
            FamText("Choose a tile to put exactly where you want it, by page, column, row and size. Dragging and the keyboard still work.", color = Fam.colors.muted, style = FamTextStyle.Hint)
            for (i in state.grid.items) {
                val same = state.grid.items.filter { it.tile == i.tile }
                val name = HomeEditor.labelOf(i.tile) + if (same.size > 1) " " + (same.indexOfFirst { it.id == i.id } + 1) else ""
                FamButton("Place $name", { placing = i.id }, kind = ButtonKind.Secondary)
            }
        } else PlaceForm(item, state, editor, onDone = { placing = null })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceForm(item: TileItem, state: HomeState.Ready, editor: HomeEditor, onDone: () -> Unit) {
    val rows = state.grid.pageRows
    val cols = state.grid.columns
    val pages = state.shown.pages
    var page by remember(item.id) { mutableStateOf((item.row / rows + 1).toString()) }
    var col by remember(item.id) { mutableStateOf((item.col + 1).toString()) }
    var row by remember(item.id) { mutableStateOf((item.row % rows + 1).toString()) }
    var size by remember(item.id) { mutableStateOf("${item.w}x${item.h}") }
    val offered = (TileCatalog.find(item.tile)?.sizes ?: emptyList()).let { if ("${item.w}x${item.h}" in it) it else listOf("${item.w}x${item.h}") + it }
    val whole = { s: String, lo: Int, hi: Int -> maxOf(lo, minOf(hi, s.trim().toIntOrNull() ?: lo)) }
    FamText("Choose where this tile goes. A tile in the way moves down.", color = Fam.colors.muted, style = FamTextStyle.Hint)
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamField("Page", page, { page = it.filter(Char::isDigit) }, keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
        FamField("Column (1 to $cols)", col, { col = it.filter(Char::isDigit) }, keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
        FamField("Row (1 to $rows)", row, { row = it.filter(Char::isDigit) }, keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
        FamText("Size", color = Fam.colors.muted, style = FamTextStyle.Hint, weight = FontWeight.SemiBold)
        for (s in offered) FamChoice(s.replace("x", " wide by ") + " high", size == s, { size = s })
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamButton("Cancel", onDone, kind = ButtonKind.Secondary)
        FamButton("Place tile", {
            val (w, h) = size.split("x").map { it.toInt() }
            editor.place(item.id, whole(page, 1, maxOf(pages, 1)), whole(col, 1, cols), whole(row, 1, rows), w, h)
            onDone()
        })
    }
}
