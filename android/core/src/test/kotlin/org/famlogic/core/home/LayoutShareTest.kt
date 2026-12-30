package org.famlogic.core.home

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun grid() = HomeGrid(
    4, 4,
    listOf(
        TileItem("c1", "clock", 2, 1, 0, 0),
        TileItem("n1", "note", 2, 1, 2, 0, mapOf("text" to "Mira's own words", "notice" to "board-note-1", "color" to "blue")),
        TileItem("k1", "checklists", 2, 1, 0, 4, mapOf("list" to "private-list-id")),
        TileItem("t1", "tasks.mine", 2, 2, 2, 5),
    ),
    pageNames = listOf("Mornings", "", ""),
)

class FakeShare : LayoutShareBackend {
    val log = mutableListOf<String>()
    var templates = listOf(ShareRow("tpl1", "School week", 2, 5))
    var incoming = listOf(ShareRow("o1", "Cedar start", 1, 3, from = "m-2", fromName = "Joss Cedar"))
    var sent = listOf(ShareRow("o2", "Mira's Home", 2, 4, to = "m-2"))
    var pkg = LayoutPackage(4, 4, listOf(PackagePage("Fresh", listOf(PackageTile("clock", 2, 1, 0, 0), PackageTile("meals", 2, 1, 2, 0)))))
    override suspend fun templates(groupId: String) = templates
    override suspend fun offers(groupId: String, incoming: Boolean) = if (incoming) this.incoming else sent
    override suspend fun people(groupId: String) = listOf(SharePerson("m-me", "Mira Cedar"), SharePerson("m-2", "Joss Cedar"))
    override suspend fun template(groupId: String, id: String) = pkg
    override suspend fun offer(groupId: String, id: String) = pkg
    override suspend fun keepTemplate(groupId: String, name: String, pkg: LayoutPackage) { log += "keep $name ${pkg.pages.size}" }
    override suspend fun deleteTemplate(groupId: String, id: String) { log += "delete $id" }
    override suspend fun send(groupId: String, to: String, name: String, pkg: LayoutPackage) { log += "send $to $name ${pkg.pages.size}" }
    override suspend fun answer(groupId: String, id: String, action: String) { log += "$action $id" }
}

class LayoutFileTest {
    @Test fun aPackageLeavesOutAnythingPrivateAndMakesRowsRelativeToThePage() {
        val p = LayoutFile.toPackage(grid())
        assertEquals(2, p.pages.size)
        assertEquals("Mornings", p.pages[0].name)
        val note = p.pages[0].tiles.first { it.tile == "note" }
        assertEquals(mapOf("color" to "blue"), note.settings)
        assertTrue(p.pages[1].tiles.all { it.settings.isEmpty() })
        assertEquals(listOf(0, 1), p.pages[1].tiles.map { it.row })
    }

    @Test fun onePageIsAPackageOfItsOwn() {
        val p = LayoutFile.toPackage(grid(), page = 1)
        assertEquals(1, p.pages.size)
        assertEquals("checklists", p.pages[0].tiles.single { it.row == 0 }.tile)
        assertEquals(2, p.pages[0].tiles.size)
    }

    @Test fun addingPutsPagesAfterTheOwnAndChangesNothingExisting() {
        val own = grid()
        val pkg = LayoutPackage(4, 4, listOf(PackagePage("Fresh", listOf(PackageTile("clock", 2, 1, 0, 0), PackageTile("meals", 2, 1, 2, 0)))))
        val r = LayoutFile.place(own, pkg) { t, n -> "$t-new$n" }
        assertEquals(1, r.preview.pages)
        assertEquals(2, r.preview.tiles)
        assertEquals(own.items, r.grid.items.take(own.items.size))
        val added = r.grid.items.drop(own.items.size)
        assertTrue(added.all { it.row >= own.pages * own.pageRows })
        assertEquals("Fresh", r.grid.pageNames[own.pages])
        assertEquals(listOf("Mornings", "", "Fresh"), r.grid.pageNames)
    }

    @Test fun tilesThatDoNotFitOrAreUnknownAreLeftOutAndNamed() {
        val pkg = LayoutPackage(4, 4, listOf(PackagePage("", listOf(
            PackageTile("clock", 2, 1, 0, 0), PackageTile("not.a.tile", 1, 1, 0, 1), PackageTile("tasks.mine", 2, 2, 3, 0), PackageTile("meals", 4, 4, 0, 0),
        ))))
        val r = LayoutFile.place(grid(), pkg) { t, n -> "$t$n" }
        assertEquals(1, r.preview.tiles)
        assertEquals(3, r.preview.skipped.size)
        assertTrue(r.preview.skipped.contains("A tile this version does not have"))
        assertTrue(r.preview.skipped.any { it.contains("does not fit this screen") })
        assertTrue(r.preview.skipped.any { it.contains("is not offered at that size") })
    }

    @Test fun tilesThatNameSomethingPrivateAskToBeChosenAgain() {
        val pkg = LayoutPackage(4, 4, listOf(PackagePage("", listOf(PackageTile("checklists", 2, 1, 0, 0), PackageTile("note", 2, 1, 2, 0), PackageTile("clock", 2, 1, 0, 1)))))
        val r = LayoutFile.place(HomeGrid(4, 4, emptyList()), pkg) { t, n -> "$t$n" }
        assertEquals(2, r.preview.needChoosing)
        val lines = LayoutFile.previewLines(r.preview)
        assertEquals("This adds 1 page with 3 tiles after your own. Nothing you have is changed.", lines[0])
        assertEquals("2 tiles need you to choose what it shows.", lines[1])
    }

    @Test fun pagesPastTheLimitAreLeftOut() {
        val full = HomeGrid(4, 4, (0 until 20).map { TileItem("c$it", "clock", 1, 1, 0, it * 4) })
        val r = LayoutFile.place(full, LayoutPackage(4, 4, listOf(PackagePage("", listOf(PackageTile("clock", 1, 1, 0, 0))))) , { t, n -> "$t$n" })
        assertEquals(0, r.preview.pages)
        assertEquals(listOf("Pages past the limit of 20"), r.preview.skipped)
    }
}

class LayoutShareModelTest {
    private fun model(b: LayoutShareBackend = FakeShare()) = LayoutShareModel({ b }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1", "m-me") }

    @Test fun itListsTemplatesLayoutsSentToMeAndOnesIHaveSent() {
        val m = model()
        val s = m.state.value
        assertEquals("School week", s.templates.single().name)
        assertEquals("Joss Cedar", s.incoming.single().fromName)
        assertEquals("Mira's Home", s.sent.single().name)
        assertEquals(listOf("Joss Cedar"), m.others.map { it.name })
        assertEquals("Joss Cedar", m.nameOf("m-2"))
        assertEquals("Someone", m.nameOf("nobody"))
    }

    @Test fun aTemplateIsPreviewedFirstAndNothingChangesUntilAdded() {
        val m = model()
        var took: Pair<HomeGrid, String>? = null
        m.useTemplate(m.state.value.templates.single(), grid())
        val l = m.state.value.loaded!!
        assertEquals(2, l.placed.preview.tiles)
        assertNull(l.offerId)
        assertNull(took)
        m.add { g, said -> took = g to said }
        assertEquals("1 page added.", took!!.second)
        assertNull(m.state.value.loaded)
    }

    @Test fun addingAnOfferTellsTheServerItWasAccepted() {
        val b = FakeShare()
        val m = model(b)
        m.openOffer(m.state.value.incoming.single(), grid())
        assertEquals("o1", m.state.value.loaded!!.offerId)
        m.add { _, _ -> }
        assertEquals(listOf("accept o1"), b.log)
    }

    @Test fun cancelLeavesEverythingAlone() {
        val b = FakeShare()
        val m = model(b)
        m.openOffer(m.state.value.incoming.single(), grid())
        m.cancel()
        assertNull(m.state.value.loaded)
        assertTrue(b.log.isEmpty())
    }

    @Test fun nothingThatFitsIsAnError() {
        val b = FakeShare().apply { pkg = LayoutPackage(4, 4, listOf(PackagePage("", listOf(PackageTile("not.a.tile", 1, 1, 0, 0))))) }
        val m = model(b)
        m.useTemplate(m.state.value.templates.single(), grid())
        assertEquals("Nothing in this layout fits this screen.", m.state.value.problem)
        assertNull(m.state.value.loaded)
    }

    @Test fun decliningAndTakingBackGoToTheServer() {
        val b = FakeShare()
        val m = model(b)
        m.decline(m.state.value.incoming.single())
        m.withdraw(m.state.value.sent.single())
        assertEquals(listOf("decline o1", "withdraw o2"), b.log)
    }

    @Test fun keepingATemplateNeedsAName() {
        val b = FakeShare()
        val m = model(b)
        m.keep(grid())
        assertEquals(LayoutShareWords.NEED_NAME, m.state.value.problem)
        m.templateName("Mornings only")
        m.keep(grid())
        assertEquals(listOf("keep Mornings only 2"), b.log)
        assertEquals("", m.state.value.templateName)
        assertEquals("", m.state.value.problem)
    }

    @Test fun sendingNeedsAPersonAndAName() {
        val b = FakeShare()
        val m = model(b)
        m.send(grid())
        assertEquals(LayoutShareWords.NEED_PERSON, m.state.value.problem)
        m.sendTo("m-2")
        m.send(grid())
        assertEquals(LayoutShareWords.NEED_LAYOUT_NAME, m.state.value.problem)
        m.sendName("  Cedar start  ")
        m.send(grid())
        assertEquals(listOf("send m-2 Cedar start 2"), b.log)
        assertEquals("", m.state.value.sendTo)
        assertFalse(m.state.value.working)
    }

    @Test fun deletingATemplateGoesToTheServer() {
        val b = FakeShare()
        val m = model(b)
        m.deleteTemplate(m.state.value.templates.single())
        assertEquals(listOf("delete tpl1"), b.log)
    }

    @Test fun aServerRefusalIsShownNotLost() {
        val b = object : LayoutShareBackend by FakeShare() {
            override suspend fun send(groupId: String, to: String, name: String, pkg: LayoutPackage) = throw org.famlogic.core.session.ShellProblem("You may not send layouts here.")
        }
        val m = model(b)
        m.sendTo("m-2"); m.sendName("Cedar start")
        m.send(grid())
        assertEquals("You may not send layouts here.", m.state.value.problem)
        assertEquals("Cedar start", m.state.value.sendName)
    }
}
