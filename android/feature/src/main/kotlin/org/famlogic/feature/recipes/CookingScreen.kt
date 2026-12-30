package org.famlogic.feature.recipes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import org.famlogic.core.recipes.CookingModel
import org.famlogic.core.recipes.CookingWords
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCheckLine
import org.famlogic.core.ui.FamPageHead
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** Cooking Mode: one step at a time in large type, the ingredients as a checklist, a timer for any time a step mentions, and the screen kept awake. */
@Composable
fun CookingScreen(model: CookingModel) {
    val s by model.state.collectAsState()
    val view = LocalView.current
    DisposableEffect(Unit) {
        val before = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = before }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
        FamPageHead(CookingWords.title(s.title), onBack = { model.close(false) }, backLabel = "Close")
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        if (s.steps.isEmpty()) FamText(CookingWords.NO_STEPS, style = FamTextStyle.Title)
        else {
            FamText(CookingWords.count(s.step, s.steps.size), style = FamTextStyle.Hint, color = Fam.colors.muted, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            FamText(s.steps[s.step], style = FamTextStyle.Title)
            for (secs in s.times) FamButton(CookingWords.timerButton(secs), { model.startTimer(secs) }, kind = ButtonKind.Secondary)
            if (s.started.isNotEmpty()) FamText(s.started, style = FamTextStyle.Hint, color = Fam.colors.muted, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        FamText(CookingWords.ingredients(s.done.size, s.ingredients.size), style = FamTextStyle.Card)
        for ((i, line) in s.ingredients.withIndex()) FamCheckLine(i in s.done, { model.tick(i) }, label = line)
        FamButton(CookingWords.PREVIOUS, { model.go(s.step - 1) }, kind = ButtonKind.Secondary, enabled = s.step > 0)
        if (s.step < s.steps.size - 1) FamButton(CookingWords.NEXT, { model.go(s.step + 1) })
        else FamButton(CookingWords.FINISHED, { model.close(true) })
    }
}
