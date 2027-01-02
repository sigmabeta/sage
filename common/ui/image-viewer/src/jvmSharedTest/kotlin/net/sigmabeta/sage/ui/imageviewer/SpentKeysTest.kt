package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpentKeysTest {
    @Test
    fun `a spent key stays swallowed through repeats and release, then a new press works`() {
        val spent = SpentKeys()
        spent.spend(Key.Enter)
        assertTrue(spent.isSpent(Key.Enter))
        assertTrue(spent.swallow(Key.Enter, isDown = true), "the repeat is swallowed")
        assertTrue(spent.swallow(Key.Enter, isDown = true), "another repeat is swallowed")
        assertTrue(spent.swallow(Key.Enter, isDown = false), "the release is swallowed")
        assertFalse(spent.isSpent(Key.Enter))
        assertFalse(spent.swallow(Key.Enter, isDown = true), "a new press goes through")
    }

    @Test
    fun `only the spent key is swallowed`() {
        val spent = SpentKeys()
        spent.spend(Key.Escape)
        assertFalse(spent.swallow(Key.Back, isDown = true))
        assertFalse(spent.swallow(Key.Enter, isDown = false))
        assertTrue(spent.isSpent(Key.Escape))
    }

    @Test
    fun `spending twice still clears on one release`() {
        val spent = SpentKeys()
        spent.spend(Key.Spacebar)
        spent.spend(Key.Spacebar)
        assertTrue(spent.swallow(Key.Spacebar, isDown = false))
        assertFalse(spent.isSpent(Key.Spacebar))
    }
}
