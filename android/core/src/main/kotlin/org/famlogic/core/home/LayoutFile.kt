package org.famlogic.core.home

/**
 * Layout files, personal templates and layouts sent between members, the same rules as web/src/home/layoutfile.ts.
 * A package carries structure only. Anything that names a person's own thing (a checklist, a camera, a board or board note,
 * a note's own words, the apps in a folder, the groups a tile reads) is left out, so the tile asks the person who adds it to choose again.
 * Adding puts the pages after the existing ones and never replaces anything.
 */
data class PackageTile(val tile: String, val w: Int, val h: Int, val col: Int, val row: Int, val settings: Map<String, Any> = emptyMap())
data class PackagePage(val name: String, val tiles: List<PackageTile>)
data class LayoutPackage(val columns: Int, val pageRows: Int, val pages: List<PackagePage>)

/** What adding a package would do, shown before anything changes. */
data class LayoutPreview(val pages: Int, val tiles: Int, val needChoosing: Int, val skipped: List<String>)

data class Placed(val grid: HomeGrid, val preview: LayoutPreview)

object LayoutFile {
    const val FORMAT = "famlogic-home-layout"
    const val VERSION = 1
    const val MAX_TILES = 200
    const val NOT_A_LAYOUT = "This is not a FamLogic layout file."
    const val NO_FIT = "Nothing in this layout fits this screen."

    /** Settings that point at, or hold, something private; never put in a package. */
    val PRIVATE_SETTINGS = setOf("list", "camera", "board", "notice", "text", "apps", "source")

    /** Tiles whose own setting names something the person adding them must choose again. */
    private val CHOOSY = setOf("checklists", "camera.mine", "board", "note")

    private fun strip(s: Map<String, Any>) = s.filterKeys { it !in PRIVATE_SETTINGS }

    /** The package for one page (0-based) or, with no page, the whole layout. Rows are made relative to the page. */
    fun toPackage(grid: HomeGrid, page: Int? = null): LayoutPackage {
        val wanted = page?.let { listOf(it) } ?: (0 until grid.pages).toList()
        val pages = wanted.map { p ->
            val tiles = grid.items.filter { Math.floorDiv(it.row, grid.pageRows) == p }
                .map { PackageTile(it.tile, it.w, it.h, it.col, it.row - p * grid.pageRows, strip(it.settings)) }
            PackagePage(grid.pageNames.getOrNull(p)?.trim().orEmpty(), tiles)
        }
        return LayoutPackage(grid.columns, grid.pageRows, pages)
    }

    /** True when a tile is offered here at this size. */
    private fun offered(tile: String, w: Int, h: Int) = TileCatalog.find(tile)?.sizes?.contains("${w}x$h") == true

    /**
     * Adds the package's pages after the existing ones. Tiles this version does not know, that do not fit this screen,
     * or that are past the limits are left out and named in the preview. Nothing existing changes.
     */
    fun place(grid: HomeGrid, pkg: LayoutPackage, ids: (tile: String, n: Int) -> String): Placed {
        val existing = grid.pages
        val names = grid.pageNames.toMutableList()
        val items = grid.items.toMutableList()
        val skipped = linkedSetOf<String>()
        var added = 0
        var pagesAdded = 0
        var choosing = 0
        for (p in pkg.pages) {
            val page = existing + pagesAdded
            if (page >= HomeGrid.MAX_PAGE_NAMES) { skipped += "Pages past the limit of 20"; continue }
            val placed = mutableListOf<TileItem>()
            for (i in p.tiles) {
                val label = TileCatalog.find(i.tile)?.label
                when {
                    label == null -> skipped += "A tile this version does not have"
                    i.col + i.w > grid.columns || i.row + i.h > grid.pageRows -> skipped += "$label does not fit this screen"
                    !offered(i.tile, i.w, i.h) -> skipped += "$label is not offered at that size"
                    items.size + placed.size >= MAX_TILES -> skipped += "Tiles past the limit of 200"
                    else -> placed += TileItem(ids(i.tile, items.size + placed.size), i.tile, i.w, i.h, i.col, page * grid.pageRows + i.row, i.settings)
                }
            }
            items += placed
            added += placed.size
            choosing += placed.count { it.tile in CHOOSY }
            while (names.size < page) names += ""
            if (p.name.isNotEmpty()) { while (names.size <= page) names += ""; names[page] = p.name }
            pagesAdded++
        }
        while (names.isNotEmpty() && names.last().isEmpty()) names.removeAt(names.size - 1)
        return Placed(grid.copy(items = items, pageNames = names), LayoutPreview(pagesAdded, added, choosing, skipped.toList()))
    }

    /** The words under a preview, as on web. */
    fun previewLines(p: LayoutPreview): List<String> = buildList {
        add("This adds ${p.pages} ${if (p.pages == 1) "page" else "pages"} with ${p.tiles} ${if (p.tiles == 1) "tile" else "tiles"} after your own. Nothing you have is changed.")
        if (p.needChoosing > 0) add("${p.needChoosing} ${if (p.needChoosing == 1) "tile needs" else "tiles need"} you to choose what it shows.")
        if (p.skipped.isNotEmpty()) add("Left out: ${p.skipped.joinToString("; ")}.")
    }
}
