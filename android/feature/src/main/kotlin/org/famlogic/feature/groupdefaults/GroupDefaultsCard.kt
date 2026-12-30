package org.famlogic.feature.groupdefaults

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import org.famlogic.core.groupdefaults.GroupDefaultWords
import org.famlogic.core.groupdefaults.GroupDefaultsModel
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** The Group Admin's defaults for personal settings, shown under Appearance. Shows nothing when there is nothing to set. */
@Composable
fun GroupDefaultsSection(model: GroupDefaultsModel, groupName: String) {
    val s by model.state.collectAsState()
    if (s.loaded && s.settings.isEmpty() && s.error.isNotEmpty()) { FamBanner(BannerKind.Error, s.error); return }
    if (!s.loaded || s.settings.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamText(GroupDefaultWords.title(groupName), style = FamTextStyle.Card)
        FamText(GroupDefaultWords.NOTE, style = FamTextStyle.Hint, color = Fam.colors.muted)
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        for (d in s.settings) {
            FamText(d.label, color = Fam.colors.muted)
            FamChoice(GroupDefaultWords.none(d.key, d.standard), d.value == null, { model.pick(d.key, null) })
            for (c in d.choices) FamChoice(GroupDefaultWords.choice(d.key, c), d.value == c, { model.pick(d.key, c) })
        }
        if (s.saved.isNotEmpty()) FamText(s.saved, style = FamTextStyle.Hint, color = Fam.colors.muted)
    }
}
