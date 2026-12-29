package net.sigmabeta.sage.home

import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.components.LoadingType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeSectionsTest {
    @Test
    fun `toSections sorts stably by priority and carries module settings`() {
        val modules = listOf(
            TestModule(id = "late", priority = 20),
            TestModule(
                id = "first",
                priority = 10,
                showHeader = false,
                singleItemAsCard = true,
                keepHeaderWhenEmpty = true,
                loadingType = LoadingType.TEXT_CAPTION,
                loadingItemCount = 3,
            ),
            TestModule(id = "last", priority = 30),
            TestModule(id = "second", priority = 10),
            MinimalModule(id = "plain", priority = 0),
        )

        val sections = modules.toSections()

        assertEquals(listOf("plain", "first", "second", "late", "last"), sections.map { it.id })
        assertEquals(listOf(0, 10, 10, 20, 30), sections.map { it.priority })
        assertTrue(sections.all { it.lce == LCE.Uninitialized })
        assertTrue(sections.all { !it.hasEmitted })

        val first = sections.first { it.id == "first" }
        assertFalse(first.showHeader)
        assertTrue(first.singleItemAsCard)
        assertTrue(first.keepHeaderWhenEmpty)
        assertEquals(LoadingType.TEXT_CAPTION, first.loadingType)
        assertEquals(3, first.loadingItemCount)

        val plain = sections.first { it.id == "plain" }
        assertTrue(plain.showHeader)
        assertFalse(plain.singleItemAsCard)
        assertFalse(plain.keepHeaderWhenEmpty)
        assertEquals(LoadingType.COVER, plain.loadingType)
        assertEquals(6, plain.loadingItemCount)
    }

    @Test
    fun `toSections of no modules is empty`() {
        assertEquals(emptyList(), emptyList<HomeModule>().toSections())
    }

    @Test
    fun `withReport patches one slot and marks it emitted`() {
        val sections = listOf(
            TestModule(id = "a", priority = 0),
            TestModule(id = "b", priority = 1),
        ).toSections()
        val content = LCE.Content(HomeModuleSection("A", items("one")))

        val updated = sections.withReport("a", content)

        assertEquals(content, updated.first { it.id == "a" }.lce)
        assertTrue(updated.first { it.id == "a" }.hasEmitted)
        assertEquals(LCE.Uninitialized, updated.first { it.id == "b" }.lce)
        assertFalse(updated.first { it.id == "b" }.hasEmitted)
        assertEquals(LCE.Uninitialized, sections.first { it.id == "a" }.lce)
        assertFalse(sections.first { it.id == "a" }.hasEmitted)
    }

    @Test
    fun `withReport replaces an earlier report for the same slot`() {
        val modules = listOf(TestModule(id = "a", priority = 0))
        val loaded = LCE.Content(HomeModuleSection("A", items("one")))
        val failed = LCE.Error("a", IllegalStateException("boom"))

        val updated = modules.toSections()
            .withReport("a", loaded)
            .withReport("a", failed)

        assertEquals(failed, updated.single().lce)
        assertTrue(updated.single().hasEmitted)
    }

    @Test
    fun `withReport leaves sections unchanged for an unknown id`() {
        val sections = listOf(TestModule(id = "a", priority = 0)).toSections()

        val updated = sections.withReport("other", LCE.Content(HomeModuleSection("Other", items())))

        assertEquals(sections, updated)
    }

    @Test
    fun `withReport marks an uninitialized report as emitted`() {
        val sections = listOf(TestModule(id = "a", priority = 0)).toSections()

        val updated = sections.withReport("a", LCE.Uninitialized)

        assertEquals(LCE.Uninitialized, updated.single().lce)
        assertTrue(updated.single().hasEmitted)
    }
}
