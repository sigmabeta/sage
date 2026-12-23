package net.sigmabeta.sage.ui.composables

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import kotlin.math.abs

/** Whether every channel of [actual], alpha included, is within [tolerance] of [expected] out of 255. */
internal fun channelsNearlyEqual(expected: Color, actual: Color, tolerance: Int = 4): Boolean {
    val expectedArgb = expected.toArgb()
    val actualArgb = actual.toArgb()
    return listOf(24, 16, 8, 0).all { shift ->
        abs(((expectedArgb shr shift) and 0xFF) - ((actualArgb shr shift) and 0xFF)) <= tolerance
    }
}

/**
 * Emulates saving instance state and rebuilding the UI from it, as Android's
 * `StateRestorationTester` does (its skiko actual is unimplemented): content saves into a
 * registry, is disposed, and recomposes against a fresh registry seeded with what was saved.
 */
@OptIn(ExperimentalTestApi::class)
internal class SaveAndRestoreHost {
    private var saved: Map<String, List<Any?>>? = null
    private var registry: SaveableStateRegistry? = null
    private var shown by mutableStateOf(true)

    @Composable
    fun Host(content: @Composable () -> Unit) {
        if (!shown) return
        val restored = remember { SaveableStateRegistry(saved) { true } }
        registry = restored
        CompositionLocalProvider(LocalSaveableStateRegistry provides restored, content)
    }

    fun saveAndRestore(test: ComposeUiTest) {
        test.runOnIdle { saved = checkNotNull(registry).performSave() }
        shown = false
        test.waitForIdle()
        shown = true
        test.waitForIdle()
    }
}
