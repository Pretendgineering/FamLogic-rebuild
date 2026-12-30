package org.famlogic.feature.stores

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.famlogic.core.stores.StoreWords
import org.famlogic.core.stores.StoresModel
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamChoiceRow
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** Stores and the aisles of each in walking order. Aisles move by press, hold and drag, or by the accessibility actions on each one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StoresCard(model: StoresModel, onClose: () -> Unit) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    FamCard(title = "Stores and aisles") {
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        FamText(StoreWords.INTRO, style = FamTextStyle.Hint, color = c.muted)
        FamField("New store", s.storeName, { model.edit(storeName = it.take(60)) })
        FamButton("Add the store", model::addStore, kind = ButtonKind.Secondary, enabled = s.storeName.isNotBlank() && !s.busy)
        if (s.stores.isNotEmpty()) {
            FamText("Store", weight = FontWeight.SemiBold)
            FamChoiceRow { for (st in s.stores) FamChoice(st.name, s.openId == st.id, { model.choose(st.id) }) }
        }
        val store = s.store
        if (store != null) {
            FamText("Aisles in walking order", weight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            if (store.aisles.isEmpty()) FamText("No aisles yet. Add the first one below.", style = FamTextStyle.Hint, color = c.muted)
            else AisleList(model, store.aisles, s.busy)
            FamField("New aisle", s.aisleName, { model.edit(aisleName = it.take(40)) })
            FamButton("Add the aisle", model::addAisle, kind = ButtonKind.Secondary, enabled = s.aisleName.isNotBlank() && !s.busy)
            FamText("Where things are", weight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            if (store.items.isEmpty()) FamText(StoreWords.NO_ITEMS, style = FamTextStyle.Hint, color = c.muted)
            for (k in store.items) {
                FamText("${k.name}: ${k.aisle}")
                FamButton("Forget", { model.forget(k.name) }, kind = ButtonKind.Secondary, enabled = !s.busy, modifier = Modifier.semantics { contentDescription = "Forget ${k.name}" })
            }
            if (store.aisles.isNotEmpty()) {
                FamField("Item", s.itemName, { model.edit(itemName = it.take(60)) })
                FamText("Aisle", weight = FontWeight.SemiBold)
                FamChoiceRow { for (a in store.aisles) FamChoice(a, s.itemAisle == a, { model.edit(itemAisle = a) }) }
                FamButton("Remember it", model::remember, kind = ButtonKind.Secondary, enabled = s.itemName.isNotBlank() && s.itemAisle.isNotEmpty() && !s.busy)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            if (store != null) FamButton("Remove this store", model::removeStore, kind = ButtonKind.Secondary, enabled = !s.busy)
            FamButton("Close", onClose)
        }
    }
}

/** The aisles, one row each. Hold a row and drag it up or down; a screen reader gets move actions instead. */
@Composable
private fun AisleList(model: StoresModel, aisles: List<String>, busy: Boolean) {
    val c = Fam.colors
    val shape = RoundedCornerShape(Fam.radius("field"))
    var lifted by remember { mutableIntStateOf(-1) }
    var drag by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(1) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Fam.space(1))) {
        aisles.forEachIndexed { i, a ->
            Row(
                Modifier.fillMaxWidth()
                    .onSizeChanged { rowHeight = it.height.coerceAtLeast(1) }
                    .graphicsLayer { if (lifted == i) { translationY = drag; alpha = 0.7f } }
                    .background(c.surface, shape)
                    .border(BorderStroke(if (lifted == i) 2.dp else 1.dp, if (lifted == i) c.accent else c.line), shape)
                    .pointerInput(aisles, busy) {
                        if (busy) return@pointerInput
                        detectDragGesturesAfterLongPress(
                            onDragStart = { lifted = i; drag = 0f },
                            onDrag = { change, delta -> change.consume(); drag += delta.y },
                            onDragEnd = {
                                val to = (i + (drag / (rowHeight + 4)).roundToInt()).coerceIn(0, aisles.size - 1)
                                lifted = -1; drag = 0f
                                // Moving down to slot [to] means sitting before the one after it.
                                if (to != i) model.moveAisle(i, if (to > i) to + 1 else to)
                            },
                            onDragCancel = { lifted = -1; drag = 0f },
                        )
                    }
                    .semantics(mergeDescendants = true) {
                        contentDescription = StoreWords.aisleLabel(a, i, aisles.size)
                        customActions = listOfNotNull(
                            if (i > 0) CustomAccessibilityAction("Move $a up") { model.nudgeAisle(i, true); true } else null,
                            if (i < aisles.size - 1) CustomAccessibilityAction("Move $a down") { model.nudgeAisle(i, false); true } else null,
                        )
                    }
                    .padding(horizontal = Fam.space(3), vertical = Fam.space(2)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FamText(a, modifier = Modifier.weight(1f))
                FamButton("Remove", { model.dropAisle(i) }, kind = ButtonKind.Secondary, enabled = !busy, modifier = Modifier.semantics { contentDescription = "Remove the $a aisle" })
            }
        }
    }
}
