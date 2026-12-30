package org.famlogic.feature.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import org.famlogic.core.map.BatteryPlanModel
import org.famlogic.core.map.BatteryWords
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCheckLine
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** My battery plan: what the phone does when its charge is low. It shares nothing new, and a safety check or an SOS is never slowed by it. */
@Composable
fun BatteryPlanCard(model: BatteryPlanModel) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
        FamText("My battery plan", style = FamTextStyle.Card, modifier = Modifier.semantics { heading() })
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        if (s.note.isNotEmpty()) FamBanner(BannerKind.Info, s.note)
        FamText("When the charge is low", weight = FontWeight.SemiBold)
        for ((id, label) in BatteryWords.choices) FamChoice(label, s.saver == id, { model.saver(id) })
        FamField("Low at (percent)", s.low, model::low, keyboardType = KeyboardType.Number)
        FamField("Very low at (percent)", s.critical, model::critical, keyboardType = KeyboardType.Number)
        FamField("Least seconds between reports while saving, or 0 to leave it to the app", s.every, model::every, keyboardType = KeyboardType.Number)
        FamCheckLine(s.alert, model::alert, "Tell the people who already see my battery when it runs low")
        FamText(BatteryWords.ABOUT, style = FamTextStyle.Hint, color = c.muted)
        FamButton("Save battery plan", model::save, busy = s.busy, enabled = s.loaded && !s.busy)
    }
}
