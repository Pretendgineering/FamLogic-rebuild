package org.famlogic.feature.support

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import org.famlogic.core.support.SupportModel
import org.famlogic.core.support.SupportWords
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle

/** Report a problem: a short report made on the server and sent nowhere. The person reads it, then copies it or saves it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupportCard(model: SupportModel) {
    val s by model.state.collectAsState()
    val c = Fam.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val text = model.state.value.text
        if (uri != null) {
            val ok = runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: error("no stream") }.isSuccess
            if (ok) model.note(SupportWords.SAVED) else model.problem("Could not save the report.")
        }
    }
    FamCard(title = "Report a problem") {
        FamText(SupportWords.INTRO, style = FamTextStyle.Hint, color = c.muted)
        FamField(SupportWords.WORDS, s.words, model::edit, singleLine = false)
        if (s.error.isNotEmpty()) FamBanner(BannerKind.Error, s.error)
        FamButton("Make the report", model::make, enabled = !s.busy)
        if (s.text.isNotEmpty()) {
            FamText("The report", style = FamTextStyle.Card, modifier = Modifier.semantics { heading() })
            FamText(
                s.text, style = FamTextStyle.Hint,
                modifier = Modifier.fillMaxWidth().background(c.surface2, RoundedCornerShape(Fam.radius("field"))).padding(Fam.space(3)).semantics { contentDescription = "The report" },
            )
            if (s.note.isNotEmpty()) FamBanner(BannerKind.Info, s.note)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
                FamButton("Copy", {
                    runCatching { clipboard.setText(AnnotatedString(s.text)) }.onSuccess { model.note(SupportWords.COPIED) }.onFailure { model.problem(SupportWords.COULD_NOT_COPY) }
                }, kind = ButtonKind.Secondary)
                FamButton("Save as a file", { create.launch(SupportWords.FILE_NAME) }, kind = ButtonKind.Secondary)
            }
        }
    }
}
