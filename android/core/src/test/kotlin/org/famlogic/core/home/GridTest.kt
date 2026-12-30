package org.famlogic.core.home

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the cases every client must agree on (contracts/fixtures/home-grid.json) and the same properties the web checks. */
class GridTest {
    data class Op(val kind: String, val id: String? = null, val col: Int = 0, val row: Int = 0)
    data class Expect(val mode: String, val items: List<TileItem>)
    data class Case(
        val title: String, val columns: Int, val pageRows: Int, val policy: String,
        val sizes: Map<String, List<String>>? = null, val items: List<TileItem>, val op: Op, val expect: Expect,
    )
    data class Fixtures(val cases: List<Case>)

    private val fixtures: Fixtures = run {
        val file = listOf("../../contracts/fixtures/home-grid.json", "../contracts/fixtures/home-grid.json", "contracts/fixtures/home-grid.json")
            .map(::File).first { it.exists() }
        Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build().adapter(Fixtures::class.java).fromJson(file.readText())!!
    }

    @Test fun sharedCases() {
        assertTrue(fixtures.cases.size >= 10)
        for (c in fixtures.cases) {
            val layout = HomeGrid(c.columns, c.pageRows, c.items)
            val sizesOf: SizesOf = { tile -> (c.sizes?.get(tile) ?: emptyList()).map { s -> s.split("x").let { it[0].toInt() to it[1].toInt() } } }
            val policy = if (c.policy == "shrink") GridPolicy.Shrink else GridPolicy.Push
            val r = if (c.op.kind == "compact") HomeGridEngine.compact(layout) else HomeGridEngine.move(layout, c.op.id!!, c.op.col, c.op.row, policy, sizesOf)
            assertEquals(c.title, c.expect.mode, r.mode.name.lowercase())
            assertEquals(c.title, c.expect.items.sortedBy { it.id }, r.layout.items.sortedBy { it.id })
            assertNull(c.title, HomeGridEngine.invalid(r.layout))
            assertEquals("undo is exact: ${c.title}", layout, r.undo)
        }
    }

    private val base = HomeGrid(
        4, 4,
        listOf(TileItem("a", "clock", 2, 2, 0, 0), TileItem("b", "note", 2, 1, 2, 0), TileItem("c", "clock", 1, 1, 0, 3)),
    )

    @Test fun neverLeavesOverlapsWhateverIsDraggedWhere() {
        for (id in listOf("a", "b", "c")) for (col in -1..5) for (row in -1..8) {
            val r = HomeGridEngine.move(base, id, col, row)
            assertNull("$id to $col,$row", HomeGridEngine.invalid(r.layout))
            assertEquals(3, r.layout.items.size)
        }
    }

    @Test fun addsAtTheFirstFreePlace() {
        val r = HomeGridEngine.add(base, "d", "clock", 2, 2)
        assertEquals(TileItem("d", "clock", 2, 2, 2, 1), r.layout.items.last())
        assertNull(HomeGridEngine.invalid(r.layout))
    }

    @Test fun removeIsUndoneExactly() {
        val r = HomeGridEngine.remove(base, "b")
        assertEquals(2, r.layout.items.size)
        assertEquals(base, r.undo)
    }

    @Test fun lastUsedColumnAndEmpty() {
        assertEquals(3, HomeGridEngine.lastUsedColumn(base))
        assertEquals(-1, HomeGridEngine.lastUsedColumn(base.copy(items = emptyList())))
        assertTrue(HomeGridEngine.compact(base.copy(items = emptyList())).layout.items.isEmpty())
    }

    @Test fun placingATileByNumberKeepsItInsideThePageAndPushesWhatIsInTheWay() {
        val l = HomeGrid(4, 3, listOf(TileItem("a", "clock", 2, 1, 0, 0), TileItem("b", "note", 2, 1, 2, 0)))
        val r = HomeGridEngine.place(l, "b", 0, 0, 2, 2)
        assertEquals(MoveMode.Push, r.mode)
        assertEquals(listOf(0, 0, 2, 2), r.layout.items.first { it.id == "b" }.let { listOf(it.col, it.row, it.w, it.h) })
        assertEquals(2, r.layout.items.first { it.id == "a" }.row)
        assertNull(HomeGridEngine.invalid(r.layout))
        assertEquals(l, r.undo)
        // Too wide or too tall is cut to the grid; a tall tile at the bottom of a page stays on that page.
        val big = HomeGridEngine.place(l, "a", 3, 2, 9, 2).layout.items.first { it.id == "a" }
        assertEquals(listOf(0, 1, 4, 2), listOf(big.col, big.row, big.w, big.h))
        assertEquals(MoveMode.Unchanged, HomeGridEngine.place(l, "a", 0, 0).mode)
        assertEquals(MoveMode.Refused, HomeGridEngine.place(l, "zzz", 0, 0).mode)
    }
}
