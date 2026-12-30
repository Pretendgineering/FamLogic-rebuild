package org.famlogic.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import org.famlogic.core.api.models.Task
import org.famlogic.core.tasks.Editing
import org.famlogic.core.tasks.TaskTab
import org.famlogic.core.tasks.TaskTime
import org.famlogic.core.tasks.TasksModel
import org.famlogic.core.tasks.TasksState
import org.famlogic.core.ui.BannerKind
import org.famlogic.core.ui.ButtonKind
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamBanner
import org.famlogic.core.ui.FamButton
import org.famlogic.core.ui.FamCard
import org.famlogic.core.ui.FamCheckbox
import org.famlogic.core.ui.FamField
import org.famlogic.core.ui.FamSkeleton
import org.famlogic.core.ui.FamTabs
import org.famlogic.core.ui.FamText
import org.famlogic.core.ui.FamTextStyle
import org.famlogic.core.ui.NavItem

/** The four tabs, in the order the spec fixes (06T), with the same plain icons as the web. */
val taskTabs = listOf(
    NavItem("tasks", "Tasks", listOf("M5 13l4 4L19 7")),
    NavItem("checklists", "Checklists", listOf("M4 6l2 2 3-3M12 7h8M4 14l2 2 3-3M12 15h8")),
    NavItem("chores", "Chores", listOf("M20 12a8 8 0 1 1-2.5-5.8M20 4v4h-4")),
    NavItem("routines", "Routines", listOf("M4 9h12l-3-3M20 15H8l3 3")),
)

/** Tasks, Checklists, Chores and Routines: four views of the same records. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TasksScreen(state: TasksState, model: TasksModel, groupName: String, chores: (@Composable () -> Unit)? = null, routines: (@Composable () -> Unit)? = null, templates: (@Composable () -> Unit)? = null, stores: org.famlogic.core.stores.StoresModel? = null, reset: org.famlogic.core.tasks.ChecklistResetModel? = null, startReset: (Task) -> Unit = {}) {
    val resetting = reset?.state?.collectAsState()?.value?.task
    if (reset != null && resetting != null) {
        ChecklistResetPanel(reset)
        return
    }
    val shop = stores?.let { ShopAt(it, it.state.collectAsState().value) }
    val converting = state.converting
    if (converting != null) {
        ConvertCard(converting, model)
        return
    }
    state.snoozing?.let { SnoozePanel(it, model); return }
    val editing = state.editing
    if (editing != null) {
        TaskEditor(state, model, editing)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
        org.famlogic.core.ui.FamPageHead("Tasks", groupName)
        FamTabs(taskTabs, state.tab.id, { id -> model.selectTab(TaskTab.entries.first { it.id == id }) })
        if (state.error.isNotEmpty()) FamBanner(BannerKind.Error, state.error)
        state.confirmDelete?.let { DeleteConfirm(it, model) }
        if (state.tab == TaskTab.Chores && chores != null) {
            chores()
            return@Column
        }
        if (state.tab == TaskTab.Routines && routines != null) {
            routines()
            return@Column
        }
        QuickAdd(state, model)
        if (state.tab == TaskTab.Tasks || state.tab == TaskTab.Checklists) for (title in state.waitingNew) {
            FamText(title, weight = androidx.compose.ui.text.font.FontWeight.Bold)
            FamText("Waiting to send", style = FamTextStyle.Hint, color = Fam.colors.muted)
        }
        when {
            state.loading -> FamSkeleton(lines = 3)
            state.shown.isEmpty() -> FamText(
                when (state.tab) {
                    TaskTab.Tasks -> "Nothing to do. Add a task above."
                    TaskTab.Checklists -> "No checklists yet."
                    TaskTab.Chores -> "No chores yet."
                    TaskTab.Routines -> "No routines yet."
                },
                color = Fam.colors.muted,
            )
            else -> Column(verticalArrangement = Arrangement.spacedBy(Fam.space(3))) {
                for (t in state.shown) TaskCard(t, state, model, shop, if (reset != null) startReset else null)
            }
        }
        if (state.tab == TaskTab.Checklists && templates != null) templates()
    }
}

@Composable
private fun QuickAdd(state: TasksState, model: TasksModel) {
    val tab = state.tab
    val locked = tab == TaskTab.Chores || tab == TaskTab.Routines
    var title by rememberSaveable(tab) { mutableStateOf("") }
    var first by rememberSaveable(tab) { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
        if (!locked) {
            FamField(if (tab == TaskTab.Checklists) "New checklist" else "Add a task", title, { title = it }, placeholder = if (tab == TaskTab.Checklists) "List name" else "What needs doing?")
            if (tab == TaskTab.Checklists) FamField("First item", first, { first = it })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(3)), verticalArrangement = Arrangement.spacedBy(Fam.space(2))) {
            if (!locked) {
                val ready = title.isNotBlank() && (tab != TaskTab.Checklists || first.isNotBlank())
                FamButton("Add", { model.addQuick(title, first); title = ""; first = "" }, enabled = ready, busy = state.adding)
            }
            FamButton("More options", { model.edit(Editing.New) }, kind = ButtonKind.Secondary)
        }
        if (locked) {
            FamText(
                "Repeats are saved with a task, but new occurrences do not appear on their own yet. That part is still being built. Convert a task to see how it will work.",
                style = FamTextStyle.Hint, color = Fam.colors.muted,
            )
        }
    }
}

@Composable
private fun DeleteConfirm(task: Task, model: TasksModel) {
    FamCard(title = "Delete this?") {
        FamText("\u201C${task.title}\u201D goes to the recycle bin, where it can be restored.")
        Row(horizontalArrangement = Arrangement.spacedBy(Fam.space(3))) {
            FamButton("Delete", { model.delete(task) }, kind = ButtonKind.Danger)
            FamButton("Keep", { model.askDelete(null) }, kind = ButtonKind.Secondary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskCard(t: Task, state: TasksState, model: TasksModel, shop: ShopAt? = null, startReset: ((Task) -> Unit)? = null) {
    val c = Fam.colors
    val shape = RoundedCornerShape(Fam.radius("card"))
    val done = t.status == Task.Status.done
    val who = state.who
    Row(
        Modifier.fillMaxWidth().background(c.surface, shape).border(1.dp, c.line, shape).padding(Fam.space(3)),
        horizontalArrangement = Arrangement.spacedBy(Fam.space(2)),
    ) {
        FamCheckbox(
            checked = done,
            onChange = { model.toggle(t) },
            label = if (done) "Reopen ${t.title}" else "Complete ${t.title}",
            enabled = !(t.waiting.blocked && !done),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Fam.space(1))) {
            FamText(t.title, weight = FontWeight.Bold, color = if (done) c.muted else c.text, modifier = Modifier.padding(top = Fam.space(2)).let { if (done) it else it })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Fam.space(2)), verticalArrangement = Arrangement.spacedBy(Fam.space(1))) {
                if (t.`private`) Meta("Only you")
                if (t.priority == Task.Priority.high || t.priority == Task.Priority.urgent) {
                    val label = if (t.priority == Task.Priority.urgent) "Urgent" else "High priority"
                    FamText(
                        label, style = FamTextStyle.Hint, weight = FontWeight.Bold,
                        modifier = Modifier.border(2.dp, c.accent, RoundedCornerShape(Fam.radius("badge"))).padding(horizontal = Fam.space(2), vertical = 2.dp),
                    )
                }
                if (t.due.isNotEmpty()) Meta("Due ${TaskTime.show(t.due)}")
                if (t.assignees.isNotEmpty()) Meta("For " + t.assignees.joinToString(", ") { who[it] ?: "Someone" })
                if (t.items.isNotEmpty()) Meta("${t.items.count { it.done }} of ${t.items.size} done")
                if (t.repeat != null) Meta("Repeats")
            }
            if (t.waiting.blocked && !done) {
                val parts = t.waiting.blockers.map { it.title } +
                    (if (t.waiting.hidden == 1) listOf("something you cannot see") else if (t.waiting.hidden > 1) listOf("${t.waiting.hidden} things you cannot see") else emptyList())
                FamText("Waiting on ${parts.joinToString(", ")}", style = FamTextStyle.Hint, color = c.secondary, weight = FontWeight.SemiBold)
            }
            val itemRow: @Composable (org.famlogic.core.api.models.TaskItem) -> Unit = { it ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FamCheckbox(it.done, { d -> model.tick(t, it.id, d) }, label = "${it.text}, item of ${t.title}")
                    FamText(it.text, color = if (it.done) c.muted else c.text, modifier = Modifier.weight(1f).let { m -> m }, style = FamTextStyle.Body)
                    if (it.done && it.by != null) FamText((who[it.by!!] ?: "Someone") + (it.via?.takeIf { v -> v.isNotEmpty() }?.let { v -> ", through $v" } ?: ""), style = FamTextStyle.Hint, color = c.muted)
                }
            }
            // A shopping checklist can be shown by a store's aisles, once the group has stores. Only the view changes, never the items or their order.
            val aisles = shop?.takeIf { t.kind == Task.Kind.checklist && it.state.stores.isNotEmpty() }
            if (aisles != null) {
                androidx.compose.runtime.LaunchedEffect(t.id, t.items.map { it.id }) { aisles.model.loadAisles(t.id) }
                val grouping = aisles.state.groupings[t.id]?.takeIf { it.groups.isNotEmpty() }
                FamText("Shop at", style = FamTextStyle.Hint, color = c.muted)
                org.famlogic.core.ui.FamChoiceRow {
                    org.famlogic.core.ui.FamChoice("No store", grouping == null, { aisles.model.link(t.id, "") })
                    for (st in aisles.state.stores) org.famlogic.core.ui.FamChoice(st.name, grouping?.storeId == st.id, { aisles.model.link(t.id, st.id) })
                }
                if (grouping != null) {
                    val byId = t.items.associateBy { it.id }
                    for (g in grouping.groups) {
                        FamText(g.aisle, weight = FontWeight.SemiBold, modifier = Modifier.semantics { heading(); contentDescription = "${g.aisle} in ${grouping.store}" })
                        for (id in g.itemIds) byId[id]?.let { itemRow(it) }
                    }
                } else for (it in t.items) itemRow(it)
            } else for (it in t.items) itemRow(it)
        }
        if (!done && t.kind == Task.Kind.single) FamButton("Snooze", { model.startSnooze(t) }, kind = ButtonKind.Secondary, modifier = Modifier.semantics { contentDescription = "Snooze ${t.title}" })
        if (startReset != null && t.kind == Task.Kind.checklist) FamButton("Starts again", { startReset(t) }, kind = ButtonKind.Secondary, modifier = Modifier.semantics { contentDescription = "Starts again: ${t.title}" })
        FamButton("Change", { model.edit(Editing.Existing(t)) }, kind = ButtonKind.Secondary, modifier = Modifier.semantics { contentDescription = "Change ${t.title}" })
    }
}

/** The group's stores and how each checklist falls into their aisles. Null where there are no stores to offer. */
private class ShopAt(val model: org.famlogic.core.stores.StoresModel, val state: org.famlogic.core.stores.StoresState)

@Composable
private fun Meta(text: String) = FamText(text, style = FamTextStyle.Hint, color = Fam.colors.muted)
