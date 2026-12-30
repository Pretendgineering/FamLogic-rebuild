package org.famlogic.feature.notices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle
import org.famlogic.core.wrapup.WrapUpModel
import org.famlogic.core.wrapup.WrapUpWords

/**
 * The end-of-day wrap-up, under Notifications as on the web. Off until the person turns it on for themselves; at the hour
 * they pick they get one notice with no details, and the day's counts are read here. It changes nothing. A person who is not
 * offered it (a younger person) sees nothing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WrapUpBlock(model: WrapUpModel) {
    val s by model.state.collectAsState()
    val setting = s.setting
    if (setting == null && s.error.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamText(WrapUpWords.TITLE, style = FamTextStyle.Card, modifier = Modifier.semantics { heading() })
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        if (setting == null) return@Column
        FamChoice(WrapUpWords.ASK, setting.enabled, { if (!s.busy) model.change(enabled = !setting.enabled) })
        if (setting.enabled) {
            FamText("Each day at", weight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                for (h in WrapUpWords.hours) FamChoice(WrapUpWords.hourWords(h), setting.hour == h, { if (!s.busy) model.change(hour = h) })
            }
            FamText(WrapUpWords.NOTE, style = FamTextStyle.Hint, color = Fam.colors.muted)
        }
        s.today?.let { t ->
            FamText(WrapUpWords.counts(t))
            WrapUpWords.tomorrow(t)?.let { FamText(it) }
        }
    }
}
