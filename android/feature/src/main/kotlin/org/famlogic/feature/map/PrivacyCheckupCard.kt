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
import org.famlogic.core.map.CheckupWords
import org.famlogic.core.map.PrivacyCheckupModel
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** The privacy check-up: each line says what is shared and where to change it. Nothing is changed from here. */
@Composable
fun PrivacyCheckupCard(model: PrivacyCheckupModel) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
        FamText("Privacy check-up", style = FamTextStyle.Card, modifier = Modifier.semantics { heading() })
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        if (s.note.isNotEmpty()) FamBanner(BannerKind.Info, s.note)
        val d = s.data
        if (d == null) { if (s.error.isEmpty()) FamSkeleton(lines = 3); return@Column }
        if (d.due) FamBanner(BannerKind.Info, CheckupWords.intro(d)) else FamText(CheckupWords.intro(d), style = FamTextStyle.Hint, color = c.muted)
        for (sec in d.sections) FamCard(title = sec.title) {
            Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
                for (it in sec.items) {
                    FamText(it.text, weight = FontWeight.Normal)
                    CheckupWords.where(it.where)?.let { w -> FamText(w, style = FamTextStyle.Hint, color = c.muted) }
                }
            }
        }
        FamText(CheckupWords.ABOUT, style = FamTextStyle.Hint, color = c.muted)
        FamButton("I have looked at this", model::finish, busy = s.busy, enabled = !s.busy)
    }
}
