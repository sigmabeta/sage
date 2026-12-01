package net.sigmabeta.sage.testing.uitest

import kotlin.test.Test
import kotlin.test.assertEquals

/** Desktop only: an Android method name cannot hold the characters this is about. */
class ArtifactNamesTest {
    @Test
    fun `characters a file name should not hold, are replaced`() {
        val run = Run()
        run.failing(AssertionError("not there"))

        val name = "ArtifactNamesTest.characters_a_file_name_should_not_hold__are_replaced"
        assertEquals(setOf("$name.png", "$name-semantics.txt"), run.artifacts.list().orEmpty().toSet())
    }
}
