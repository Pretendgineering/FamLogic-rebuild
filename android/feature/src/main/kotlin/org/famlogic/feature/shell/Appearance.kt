package org.famlogic.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.famlogic.core.design.Tokens
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle
import org.famlogic.core.ui.SchemePref
import org.famlogic.core.ui.UiMode
import org.famlogic.core.ui.UiPrefs
import org.famlogic.core.ui.isDark

/** View, Theme and Colors: the same three choices as the web client, with the same names and order. */
@Composable
fun AppearanceCard(prefs: UiPrefs, systemDark: Boolean, clock: org.famlogic.core.clock.ClockModel? = null, defaults: Pair<org.famlogic.core.groupdefaults.GroupDefaultsModel, String>? = null, onChange: (UiPrefs) -> Unit) {
    FamCard(title = "Appearance") {
        FamText("Changes how things look on this device. It never changes what anyone is allowed to do.", color = Fam.colors.muted, style = FamTextStyle.Hint)
        Section("View") {
            FamChoice("Standard", prefs.mode == UiMode.Standard, { onChange(prefs.copy(mode = UiMode.Standard)) })
            FamChoice("Easy Viewing", prefs.mode == UiMode.Easy, { onChange(prefs.copy(mode = UiMode.Easy)) }, hint = "Larger text and bigger buttons")
        }
        Section("Colors") {
            for (s in SchemePref.entries) FamChoice(s.label, prefs.scheme == s, { onChange(prefs.copy(scheme = s)) })
        }
        if (clock != null) {
            val cs by clock.state.collectAsState()
            Section("Clock") {
                for (st in org.famlogic.core.clock.ClockStyle.entries) FamChoice(st.label, cs.style == st, { clock.choose(st) })
                if (cs.error.isNotEmpty()) org.famlogic.core.ui.FamBanner(org.famlogic.core.ui.BannerKind.Error, cs.error)
            }
        }
        Section("Theme") {
            val scheme = if (prefs.scheme.isDark(systemDark)) "dark" else "light"
            for ((id, name, _) in Tokens.themeNames) {
                val colours = Tokens.themes.getValue(id).getValue(scheme)
                FamChoice(name, prefs.theme == id, { onChange(prefs.copy(theme = id)) }, leading = { Swatch(colours) })
            }
        }
        ReadingSection(prefs, onChange)
        TouchSection(prefs, onChange)
        if (defaults != null) org.famlogic.feature.groupdefaults.GroupDefaultsSection(defaults.first, defaults.second)
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        FamText(title, style = FamTextStyle.Body, color = Fam.colors.muted)
        content()
    }
}

/** A theme's own background and accent, so the choice can be seen before it is made. */
@Composable
private fun Swatch(colours: Map<String, Long>) {
    Box(
        Modifier.size(32.dp).background(Color(colours.getValue("bg")), CircleShape).border(2.dp, Color(colours.getValue("line")), CircleShape),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) { Box(Modifier.size(14.dp).background(Color(colours.getValue("accent")), CircleShape)) }
}

/** How text is drawn: the same six choices as the web client, each shown at once and kept on this device. */
@Composable
fun ReadingSection(prefs: UiPrefs, onChange: (UiPrefs) -> Unit) {
    val r = prefs.reading
    Section("Reading") {
        FamText("Make text easier to read. Each choice shows at once, here and everywhere. This device only. Some people find the other letter shapes easier to read; try them and keep what helps.", color = Fam.colors.muted, style = FamTextStyle.Hint)
        ReadingGroup("Letters", org.famlogic.core.ui.ReadingFont.entries, r.font, { it.label }) { onChange(prefs.copy(reading = r.copy(font = it))) }
        ReadingGroup("Text size", org.famlogic.core.ui.ReadingSize.entries, r.size, { it.label }) { onChange(prefs.copy(reading = r.copy(size = it))) }
        ReadingGroup("Spacing", org.famlogic.core.ui.ReadingSpacing.entries, r.spacing, { it.label }) { onChange(prefs.copy(reading = r.copy(spacing = it))) }
        ReadingGroup("Weight", org.famlogic.core.ui.ReadingWeight.entries, r.weight, { it.label }) { onChange(prefs.copy(reading = r.copy(weight = it))) }
        ReadingGroup("Alignment", org.famlogic.core.ui.ReadingAlign.entries, r.align, { it.label }) { onChange(prefs.copy(reading = r.copy(align = it))) }
        ReadingGroup("Line length", org.famlogic.core.ui.ReadingWidth.entries, r.width, { it.label }) { onChange(prefs.copy(reading = r.copy(width = it))) }
        ReadingGroup("Colours for colour vision", org.famlogic.core.ui.Vision.entries, prefs.vision, { it.label }) { onChange(prefs.copy(vision = it)) }
        FamText(prefs.vision.note + if (prefs.theme == "contrast" && prefs.vision != org.famlogic.core.ui.Vision.Standard) " The High contrast theme keeps its own colours." else "", color = Fam.colors.muted, style = FamTextStyle.Hint)
        Column(
            Modifier.fillMaxWidth().background(Fam.colors.surface2, androidx.compose.foundation.shape.RoundedCornerShape(Fam.radius("card"))).padding(Fam.space(4)).semantics { contentDescription = "Preview" },
            verticalArrangement = Arrangement.spacedBy(Fam.space(1)),
        ) {
            FamText("Dinner on Thursday", style = FamTextStyle.Card)
            FamText("Sam is cooking pasta at six. Robin has swimming until half past five, so Jules will bring them home first. Bring the green bag.")
        }
        org.famlogic.core.ui.FamButton("Back to standard", { onChange(prefs.copy(reading = org.famlogic.core.ui.Reading(), vision = org.famlogic.core.ui.Vision.Standard)) }, kind = org.famlogic.core.ui.ButtonKind.Secondary, enabled = !r.isStandard || prefs.vision != org.famlogic.core.ui.Vision.Standard)
    }
}

@Composable
private fun <T> ReadingGroup(title: String, options: List<T>, chosen: T, label: (T) -> String, onPick: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(1))) {
        FamText(title, color = Fam.colors.muted, style = FamTextStyle.Hint)
        for (o in options) FamChoice(label(o), chosen == o, { onPick(o) })
    }
}

/** Touch and keyboard: how big controls are, a thick focus ring, ignoring repeat presses and no movement. Kept on this device. */
@Composable
fun TouchSection(prefs: UiPrefs, onChange: (UiPrefs) -> Unit) {
    val t = prefs.touch
    Section("Touch and keyboard") {
        FamText("Make controls easier to reach. This device only. These change how things are reached, never what anyone may do.", color = Fam.colors.muted, style = FamTextStyle.Hint)
        ReadingGroup("Size of buttons and fields", org.famlogic.core.ui.TouchSize.entries, t.size, { it.label }) { onChange(prefs.copy(touch = t.copy(size = it))) }
        org.famlogic.core.ui.FamSwitch(t.thickFocus, { onChange(prefs.copy(touch = t.copy(thickFocus = it))) }, "Thick focus ring for keyboard and switch users")
        org.famlogic.core.ui.FamSwitch(t.ignoreRepeat, { onChange(prefs.copy(touch = t.copy(ignoreRepeat = it))) }, "Ignore a second press of the same control within 0.7 seconds")
        org.famlogic.core.ui.FamSwitch(t.noMovement, { onChange(prefs.copy(touch = t.copy(noMovement = it))) }, "No movement: no animations or transitions")
        org.famlogic.core.ui.FamButton("Back to standard touch settings", { onChange(prefs.copy(touch = org.famlogic.core.ui.Touch())) }, kind = org.famlogic.core.ui.ButtonKind.Secondary, enabled = !t.isStandard)
    }
}
