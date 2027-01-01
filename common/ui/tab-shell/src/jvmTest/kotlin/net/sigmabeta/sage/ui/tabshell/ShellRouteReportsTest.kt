package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a list shows once the item that was beside it is gone. */
class ShellRouteReportsTest {
    private val root = SidePage("root")
    private val tab = object : ShellTab(ShellNavItem(key = "list", label = "List", icon = {}), root) {}
    private val filtered = SideFilteredList("1")
    private val reports = ShellRouteReports()

    private fun ShellRouteReports.select(id: String) = record(tab, root.key, SideItem(id))

    private fun ShellRouteReports.afterSelection(): Screen? {
        dropSelection(tab.key, root)
        return routeFor(tab, root).screen
    }

    @Test
    fun `a list shows its last own report again, or itself`() {
        reports.select("a")
        assertEquals(null, reports.afterSelection())

        reports.record(tab, root.key, filtered)
        reports.select("a")
        reports.select("b")
        assertEquals(SideItem("b"), reports.routeFor(tab, root).screen)
        assertEquals(filtered, reports.afterSelection())
    }

    @Test
    fun `an item that reports another item keeps it`() {
        val item = SideItem("a")
        reports.record(tab, item.key, SideItem("b"))
        reports.dropSelection(tab.key, item)
        assertEquals(SideItem("b"), reports.routeFor(tab, item).screen)
    }

    @Test
    fun `a list's own report is saved with the item beside it`() {
        reports.record(tab, root.key, filtered)
        reports.select("a")

        val restored = restore(save(reports))

        assertEquals(SideItem("a"), restored.routeFor(tab, root).screen)
        assertEquals(filtered, restored.afterSelection())
    }

    @Suppress("UNCHECKED_CAST")
    private val saver = ShellRouteReports.Saver as Saver<ShellRouteReports, Any>

    private fun save(reports: ShellRouteReports): Any? = with(saver) { SaverScope { true }.save(reports) }

    /** No saved state is a fresh start, as in `rememberSaveable`. */
    private fun restore(saved: Any?): ShellRouteReports = saved?.let(saver::restore) ?: ShellRouteReports()

    private val pages = List(5) { SidePage("$it") }

    private fun ShellRouteReports.shown() = pages.map { routeFor(tab, it).screen }

    @Test
    fun `any number of reports is saved`() {
        for (count in 0..pages.size) {
            val some = ShellRouteReports()
            pages.take(count).forEach { some.record(tab, it.key, SideFilteredList(it.name)) }
            assertEquals(some.shown(), restore(save(some)).shown(), "$count reports")
        }
    }

    @Test
    fun `reports saved without the list's own are restored`() {
        for (count in 1..pages.size) {
            val old = pages.take(count).flatMap { listOf(tab.key, it.key, SideFilteredList(it.name)) }
            val restored = restore(ArrayList(old))

            val expected = pages.mapIndexed { i, page -> if (i < count) SideFilteredList(page.name) else page }
            assertEquals(expected, restored.shown(), "$count reports")
            pages.forEach { restored.dropSelection(tab.key, it) }
            assertEquals(expected, restored.shown(), "$count reports, a filter is the list's own")
        }
    }

    @Test
    fun `a selection saved without the list's own report gives way to the list`() {
        val restored = restore(arrayListOf<Any?>(tab.key, root.key, SideItem("a")))

        assertEquals(SideItem("a"), restored.routeFor(tab, root).screen)
        assertEquals(null, restored.afterSelection())
    }

    @Test
    fun `saved reports that make no sense are dropped`() {
        val good = listOf(tab.key, pages[0].key, filtered)
        val format = (save(ShellRouteReports().apply { select("a") }) as List<*>).first()
        listOf(
            listOf(tab.key),
            good + tab.key,
            listOf(tab.key, filtered, pages[0].key),
            listOf(null, null, null),
            listOf(format),
            listOf(format) + good,
            listOf(format) + good + "no screen",
            listOf(format, null, pages[0].key, filtered, null),
            listOf(-1) + good + filtered,
        ).forEach { saved ->
            assertEquals(pages, restore(ArrayList(saved)).shown(), "$saved")
        }
    }
}
