package net.sigmabeta.sage.logging

import kotlin.test.Test
import kotlin.test.assertEquals

class SeverityTest {
    @Test
    fun everyLevelHasItsLetterAndAnythingElseIsA() {
        val expected = mapOf(2 to 'V', 3 to 'D', 4 to 'I', 5 to 'W', 6 to 'E', 7 to 'A', 0 to 'A', 1 to 'A', 8 to 'A')
        expected.forEach { (severity, letter) -> assertEquals(letter, Severity.letter(severity), "$severity") }
    }
}
