package net.sigmabeta.sage.ui.list

import kotlin.test.Test
import kotlin.test.assertEquals

class ReorderMathTest {
    private data class Move(val list: List<Char>, val from: Int, val to: Int, val expected: List<Char>)

    @Test
    fun `moveItem table`() {
        val abcd = listOf('a', 'b', 'c', 'd')
        listOf(
            Move(abcd, 0, 2, listOf('b', 'c', 'a', 'd')),
            Move(abcd, 3, 0, listOf('d', 'a', 'b', 'c')),
            Move(abcd, 1, 1, abcd),
            Move(abcd, 0, 3, listOf('b', 'c', 'd', 'a')),
            Move(abcd, 2, 99, listOf('a', 'b', 'd', 'c')),
            Move(abcd, 2, -5, listOf('c', 'a', 'b', 'd')),
            Move(abcd, 99, 0, listOf('d', 'a', 'b', 'c')),
            Move(listOf('a'), 0, 0, listOf('a')),
            Move(listOf('a'), 3, 7, listOf('a')),
            Move(emptyList(), 0, 1, emptyList()),
        ).forEach { case ->
            val list = case.list.toMutableList()
            list.moveItem(case.from, case.to)
            assertEquals(case.expected, list, "move ${case.from} -> ${case.to} in ${case.list}")
        }
    }

    @Test
    fun `itemIndexOf table`() {
        listOf(
            Triple(0, 0, 0),
            Triple(5, 0, 5),
            Triple(1, 1, 0),
            Triple(4, 1, 3),
            Triple(4, 2, 2),
        ).forEach { (lazy, leading, expected) ->
            assertEquals(expected, itemIndexOf(lazy, leading), "lazy $lazy with $leading leading")
        }
    }

    @Test
    fun `netMove table`() {
        listOf(
            Triple(0, 2, 0 to 2),
            Triple(3, 1, 3 to 1),
            Triple(2, 2, null),
            Triple(2, -1, null),
            Triple(0, 0, null),
        ).forEach { (start, final, expected) ->
            assertEquals(expected, netMove(start, final), "start $start final $final")
        }
    }
}
