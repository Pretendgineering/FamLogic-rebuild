package org.famlogic.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import org.famlogic.core.home.HomeEditor
import org.famlogic.core.home.HomeState
import org.famlogic.core.home.LayoutFile
import org.famlogic.core.home.LayoutShareModel
import org.famlogic.core.home.LayoutShareWords
import org.famlogic.core.home.ShareRow
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamChoice
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** The model behind the sharing panel; set once by the shell. */
val LocalLayoutShare = compositionLocalOf<LayoutShareModel?> { null }

/**
 * Layouts kept as templates and sent between members, shown while arranging Home. Whatever comes in is previewed first,
 * added after the person's own pages, and never replaces anything. Nothing private goes with a layout.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun LayoutSharePanel(state: HomeState.Ready, editor: HomeEditor, share: LayoutShareModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    FamButton(if (open) "Hide templates and sharing" else "Templates and sharing", { open = !open }, kind = ButtonKind.Secondary)
    if (!open) return
    val s by share.state.collectAsState()
    FamCard(title = "Templates and sharing") {
        FamText("Keep a layout as a template, or send it to someone. A layout carries structure only. Tiles that point at your own checklist, camera or board ask the person adding them to choose again.", style = FamTextStyle.Hint, color = Fam.colors.muted)
        if (s.incoming.isNotEmpty()) {
            FamText("Layouts sent to you", weight = FontWeight.SemiBold)
            for (o in s.incoming) {
                val from = o.fromName.ifEmpty { share.nameOf(o.from) }
                FamText("${o.name} from $from, ${LayoutShareWords.pages(o.pages)}")
                Buttons(
                    "Preview ${o.name}" to { share.openOffer(o, state.grid) },
                    "No thanks to ${o.name}" to { share.decline(o) },
                )
            }
        }
        FamText("Your templates", weight = FontWeight.SemiBold)
        if (s.templates.isEmpty()) FamText(LayoutShareWords.NO_TEMPLATES, color = Fam.colors.muted)
        for (t in s.templates) {
            FamText("${t.name}, ${LayoutShareWords.pages(t.pages)}")
            Buttons("Use ${t.name}" to { share.useTemplate(t, state.grid) }, "Delete ${t.name}" to { share.deleteTemplate(t) })
        }
        FamField("Template name", s.templateName, share::templateName)
        FamButton("Keep all pages as a template", { share.keep(state.grid) }, kind = ButtonKind.Secondary, enabled = !s.working)

        val others = share.others
        if (others.isNotEmpty()) {
            FamText("Send your layout to someone", weight = FontWeight.SemiBold)
            FamText("Send to", style = FamTextStyle.Hint, color = Fam.colors.muted)
            for (p in others) FamChoice(p.name, s.sendTo == p.id, { share.sendTo(p.id) })
            FamField("Layout name", s.sendName, share::sendName)
            FamText(LayoutShareWords.SEND_NOTE, style = FamTextStyle.Hint, color = Fam.colors.muted)
            FamButton("Send", { share.send(state.grid) }, kind = ButtonKind.Secondary, enabled = !s.working)
            for (o in s.sent) {
                FamText("${o.name} to ${share.nameOf(o.to)}, waiting")
                FamButton("Take back ${o.name}", { share.withdraw(o) }, kind = ButtonKind.Secondary)
            }
        }
        if (s.problem.isNotEmpty()) FamBanner(BannerKind.Error, s.problem)
        s.loaded?.let { l ->
            FamCard(title = "What this adds") {
                for (line in LayoutFile.previewLines(l.placed.preview)) FamText(line)
                Buttons("Add these pages" to { share.add(editor::addPages) }, "Cancel" to share::cancel)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Buttons(vararg b: Pair<String, () -> Unit>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(3)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        b.forEachIndexed { i, (label, act) -> FamButton(label, act, kind = if (i == 0 && label == "Add these pages") ButtonKind.Primary else ButtonKind.Secondary) }
    }
}
