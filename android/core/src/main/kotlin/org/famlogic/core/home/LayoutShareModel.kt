package org.famlogic.core.home

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.famlogic.core.api.apis.GroupsApi
import org.famlogic.core.api.apis.HomeApi
import org.famlogic.core.api.infrastructure.ApiClient
import org.famlogic.core.api.infrastructure.ClientException
import org.famlogic.core.api.models.AnswerHomeOfferRequest
import org.famlogic.core.api.models.HomeLayoutPackage
import org.famlogic.core.api.models.HomeLayoutPackagePagesInner
import org.famlogic.core.api.models.HomeLayoutPackagePagesInnerItemsInner
import org.famlogic.core.api.models.HomeShareSummary
import org.famlogic.core.api.models.OfferHomeLayoutRequest
import org.famlogic.core.api.models.SaveHomeTemplateRequest
import org.famlogic.core.session.ApiProblem
import org.famlogic.core.session.ShellProblem

/** A template, a layout sent to this person, or one this person sent that is still waiting. */
data class ShareRow(val id: String, val name: String, val pages: Int, val tiles: Int, val from: String = "", val fromName: String = "", val to: String = "")

data class SharePerson(val id: String, val name: String)

/** What the server holds for layout sharing. Failures come back as [ShellProblem]. */
interface LayoutShareBackend {
    suspend fun templates(groupId: String): List<ShareRow>
    suspend fun offers(groupId: String, incoming: Boolean): List<ShareRow>
    suspend fun people(groupId: String): List<SharePerson>
    suspend fun template(groupId: String, id: String): LayoutPackage
    suspend fun offer(groupId: String, id: String): LayoutPackage
    suspend fun keepTemplate(groupId: String, name: String, pkg: LayoutPackage)
    suspend fun deleteTemplate(groupId: String, id: String)
    suspend fun send(groupId: String, to: String, name: String, pkg: LayoutPackage)
    suspend fun answer(groupId: String, id: String, action: String)
}

object NoLayoutShareBackend : LayoutShareBackend {
    override suspend fun templates(groupId: String): List<ShareRow> = emptyList()
    override suspend fun offers(groupId: String, incoming: Boolean): List<ShareRow> = emptyList()
    override suspend fun people(groupId: String): List<SharePerson> = emptyList()
    override suspend fun template(groupId: String, id: String): LayoutPackage = error("no server")
    override suspend fun offer(groupId: String, id: String): LayoutPackage = error("no server")
    override suspend fun keepTemplate(groupId: String, name: String, pkg: LayoutPackage) = error("no server")
    override suspend fun deleteTemplate(groupId: String, id: String) = error("no server")
    override suspend fun send(groupId: String, to: String, name: String, pkg: LayoutPackage) = error("no server")
    override suspend fun answer(groupId: String, id: String, action: String) = error("no server")
}

class ApiLayoutShareBackend(baseUrl: String, client: okhttp3.Call.Factory) : LayoutShareBackend {
    private val home = HomeApi(baseUrl, client)
    private val groups = GroupsApi(baseUrl, client)

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: ClientException) {
        throw if (e.statusCode == 401) ShellProblem("You were signed out. Sign in again.", signedOut = true) else ShellProblem(ApiProblem.message(e))
    } catch (e: IOException) {
        throw ShellProblem("Cannot reach the server. Check the connection and try again.", offline = true)
    }

    private fun row(s: HomeShareSummary) = ShareRow(s.id, s.name, s.pages, s.tiles, s.from.orEmpty(), s.fromName.orEmpty(), s.to.orEmpty())

    override suspend fun templates(groupId: String) = guarded { home.listHomeTemplates(groupId).items.map(::row) }
    override suspend fun offers(groupId: String, incoming: Boolean) = guarded {
        val box = if (incoming) HomeApi.BoxListHomeOffers.`in` else HomeApi.BoxListHomeOffers.out
        home.listHomeOffers(groupId, box).items.filter { incoming || it.state == HomeShareSummary.State.pending }.map(::row)
    }
    override suspend fun people(groupId: String) = guarded { groups.listMembers(groupId).members.filter { !it.suspended }.map { SharePerson(it.membershipId, it.displayName) } }
    override suspend fun template(groupId: String, id: String) = guarded { read(home.getHomeTemplate(groupId, id).`package`) }
    override suspend fun offer(groupId: String, id: String) = guarded { read(home.getHomeOffer(groupId, id).`package`) }
    override suspend fun keepTemplate(groupId: String, name: String, pkg: LayoutPackage) = guarded { home.saveHomeTemplate(groupId, SaveHomeTemplateRequest(name, write(pkg))); Unit }
    override suspend fun deleteTemplate(groupId: String, id: String) = guarded { home.deleteHomeTemplate(groupId, id) }
    override suspend fun send(groupId: String, to: String, name: String, pkg: LayoutPackage) = guarded { home.offerHomeLayout(groupId, OfferHomeLayoutRequest(to, name, write(pkg))); Unit }
    override suspend fun answer(groupId: String, id: String, action: String) = guarded {
        home.answerHomeOffer(groupId, id, AnswerHomeOfferRequest(AnswerHomeOfferRequest.Action.entries.first { it.value == action })); Unit
    }

    private fun write(p: LayoutPackage) = HomeLayoutPackage(
        LayoutFile.FORMAT, LayoutFile.VERSION, p.columns, p.pageRows,
        p.pages.map { pg -> HomeLayoutPackagePagesInner(pg.tiles.map { HomeLayoutPackagePagesInnerItemsInner(it.tile, it.w, it.h, it.col, it.row, it.settings.ifEmpty { null }) }, pg.name.ifEmpty { null }) },
    )

    private fun read(p: HomeLayoutPackage) = LayoutPackage(
        p.columns, p.pageRows,
        p.pages.map { pg -> PackagePage(pg.name.orEmpty(), pg.items.map { PackageTile(it.tile, it.w, it.h, it.col, it.row, it.settings.orEmpty()) }) },
    )
}

object LayoutShareWords {
    const val NO_FIT = LayoutFile.NO_FIT
    const val NO_TEMPLATES = "None kept yet."
    const val NEED_NAME = "Give the template a name first."
    const val NEED_PERSON = "Choose who to send it to."
    const val NEED_LAYOUT_NAME = "Give the layout a name first."
    const val SEND_NOTE = "They see a preview first and choose whether to add it. Nothing of theirs changes unless they say so, and nothing private goes with it."
    fun pages(n: Int) = "$n ${if (n == 1) "page" else "pages"}"
}

/** Where a preview came from, so answering it can be told to the server. */
data class ShareLoaded(val placed: Placed, val offerId: String? = null)

data class ShareState(
    val templates: List<ShareRow> = emptyList(),
    val incoming: List<ShareRow> = emptyList(),
    val sent: List<ShareRow> = emptyList(),
    val people: List<SharePerson> = emptyList(),
    val loaded: ShareLoaded? = null,
    val templateName: String = "",
    val sendName: String = "",
    val sendTo: String = "",
    val working: Boolean = false,
    val problem: String = "",
)

/**
 * Layouts kept as templates, sent between members and added from either: the same as web/src/home/LayoutFiles.svelte.
 * Whatever comes in is previewed first, added after the person's own pages, and never replaces anything.
 */
class LayoutShareModel(
    private val backend: () -> LayoutShareBackend?,
    private val scope: CoroutineScope,
    private val onSignedOut: () -> Unit = {},
) {
    private val _state = MutableStateFlow(ShareState())
    val state: StateFlow<ShareState> = _state
    private var groupId = ""
    private var me = ""

    fun clear() { groupId = ""; me = ""; _state.value = ShareState() }

    fun open(groupId: String, me: String) {
        if (groupId == this.groupId && me == this.me) return
        this.groupId = groupId
        this.me = me
        _state.value = ShareState()
        scope.launch { load() }
    }

    fun nameOf(id: String) = _state.value.people.firstOrNull { it.id == id }?.name ?: "Someone"
    val others: List<SharePerson> get() = _state.value.people.filter { it.id != me }

    private suspend fun load() {
        val b = backend() ?: return
        val g = groupId
        // Sharing is an extra; Home still works without it, so a failure here is quiet.
        try {
            val t = b.templates(g)
            val i = b.offers(g, true)
            val o = b.offers(g, false)
            val m = b.people(g)
            if (g == groupId) _state.update { it.copy(templates = t, incoming = i, sent = o, people = m) }
        } catch (e: ShellProblem) {
            if (e.signedOut) onSignedOut()
        }
    }

    private fun fail(e: ShellProblem, fallback: String) {
        if (e.signedOut) { onSignedOut(); return }
        _state.update { it.copy(problem = e.message?.takeIf { m -> m.isNotBlank() } ?: fallback, working = false) }
    }

    fun templateName(t: String) = _state.update { it.copy(templateName = t.take(60)) }
    fun sendName(t: String) = _state.update { it.copy(sendName = t.take(60)) }
    fun sendTo(id: String) = _state.update { it.copy(sendTo = id) }
    fun cancel() = _state.update { it.copy(loaded = null, problem = "") }

    private fun preview(pkg: LayoutPackage, grid: HomeGrid, offerId: String?) {
        val placed = LayoutFile.place(grid, pkg) { tile, n -> "$tile-${UUID.randomUUID().toString().take(6)}$n" }
        if (placed.preview.pages == 0 || placed.preview.tiles == 0) { _state.update { it.copy(problem = LayoutShareWords.NO_FIT) }; return }
        _state.update { it.copy(loaded = ShareLoaded(placed, offerId), problem = "") }
    }

    fun useTemplate(row: ShareRow, grid: HomeGrid) {
        _state.update { it.copy(problem = "", loaded = null) }
        scope.launch {
            val b = backend() ?: return@launch
            try { preview(b.template(groupId, row.id), grid, null) } catch (e: ShellProblem) { fail(e, "Could not open this template.") }
        }
    }

    fun openOffer(row: ShareRow, grid: HomeGrid) {
        _state.update { it.copy(problem = "", loaded = null) }
        scope.launch {
            val b = backend() ?: return@launch
            try { preview(b.offer(groupId, row.id), grid, row.id) } catch (e: ShellProblem) { fail(e, "Could not open this layout.") }
        }
    }

    /** Hands the new layout to [onAdd], then tells the server an offer was taken. The pages are added either way. */
    fun add(onAdd: (HomeGrid, String) -> Unit) {
        val l = _state.value.loaded ?: return
        _state.update { it.copy(loaded = null) }
        val pv = l.placed.preview
        onAdd(l.placed.grid, "${LayoutShareWords.pages(pv.pages)} added.")
        val offer = l.offerId ?: return
        scope.launch {
            try { backend()?.answer(groupId, offer, "accept") } catch (_: ShellProblem) { /* the pages are added either way */ }
            load()
        }
    }

    fun decline(row: ShareRow) = answer(row, "decline", "Could not decline this layout.")
    fun withdraw(row: ShareRow) = answer(row, "withdraw", "Could not take this layout back.")

    private fun answer(row: ShareRow, action: String, fallback: String) {
        _state.update { it.copy(problem = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.answer(groupId, row.id, action)
                if (_state.value.loaded?.offerId == row.id) _state.update { it.copy(loaded = null) }
                load()
            } catch (e: ShellProblem) { fail(e, fallback) }
        }
    }

    fun keep(grid: HomeGrid, page: Int? = null) {
        val name = _state.value.templateName.trim()
        if (name.isEmpty()) { _state.update { it.copy(problem = LayoutShareWords.NEED_NAME) }; return }
        _state.update { it.copy(problem = "", working = true) }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.keepTemplate(groupId, name, LayoutFile.toPackage(grid, page))
                _state.update { it.copy(templateName = "", working = false) }
                load()
            } catch (e: ShellProblem) { fail(e, "Could not keep this template.") }
        }
    }

    fun deleteTemplate(row: ShareRow) {
        _state.update { it.copy(problem = "") }
        scope.launch {
            val b = backend() ?: return@launch
            try { b.deleteTemplate(groupId, row.id); load() } catch (e: ShellProblem) { fail(e, "Could not delete this template.") }
        }
    }

    fun send(grid: HomeGrid) {
        val s = _state.value
        if (s.sendTo.isEmpty()) { _state.update { it.copy(problem = LayoutShareWords.NEED_PERSON) }; return }
        if (s.sendName.isBlank()) { _state.update { it.copy(problem = LayoutShareWords.NEED_LAYOUT_NAME) }; return }
        _state.update { it.copy(problem = "", working = true) }
        scope.launch {
            val b = backend() ?: return@launch
            try {
                b.send(groupId, s.sendTo, s.sendName.trim(), LayoutFile.toPackage(grid))
                _state.update { it.copy(sendName = "", sendTo = "", working = false) }
                load()
            } catch (e: ShellProblem) { fail(e, "Could not send this layout.") }
        }
    }
}
