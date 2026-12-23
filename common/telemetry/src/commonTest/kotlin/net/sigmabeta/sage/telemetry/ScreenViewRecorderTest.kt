@file:OptIn(ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.testing.FakeTelemetry
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenViewRecorderTest {
    private val telemetry = FakeTelemetry()
    private val shown = MutableStateFlow<Screen?>(null)

    @Test
    fun `a screen that stays is recorded once`() = runTest {
        follow()

        show(Screen.Home)
        advanceTimeBy(10_000)

        assertEquals(listOf<Any>(Screen.Home), telemetry.screenViews)
    }

    @Test
    fun `a screen counts after half a second`() = runTest {
        follow()

        show(Screen.Home)
        advanceTimeBy(500)
        assertEquals(emptyList(), telemetry.screenViews)

        runCurrent()
        assertEquals(listOf<Any>(Screen.Home), telemetry.screenViews)
    }

    @Test
    fun `screens passed through on the way to a deep link are not recorded`() = runTest {
        follow()

        show(Screen.Home)
        advanceTimeBy(16)
        show(Screen.Browse)
        advanceTimeBy(16)
        show(Screen.Detail(id = 42))
        advanceTimeBy(10_000)

        assertEquals(listOf<Any>(Screen.Detail(id = 42)), telemetry.screenViews)
    }

    @Test
    fun `a screen shown before the stored consent has loaded is not lost`() = runTest {
        val consent = FakeTelemetryConsent(loaded = false)
        follow(consent)

        show(Screen.Home)
        advanceTimeBy(10_000)
        assertEquals(emptyList(), telemetry.screenViews)

        consent.finishLoading()
        runCurrent()
        assertEquals(listOf<Any>(Screen.Home), telemetry.screenViews)
    }

    @Test
    fun `no screen is recorded while none is shown`() = runTest {
        follow()

        show(Screen.Home)
        advanceTimeBy(16)
        show(null)
        advanceTimeBy(10_000)

        assertEquals(emptyList(), telemetry.screenViews)
    }

    private fun TestScope.follow(consent: FakeTelemetryConsent = FakeTelemetryConsent()) {
        backgroundScope.launch { ScreenViewRecorder(telemetry, consent).follow(shown) }
        runCurrent()
    }

    private fun TestScope.show(screen: Screen?) {
        shown.value = screen
        runCurrent()
    }

    private sealed interface Screen {
        data object Home : Screen

        data object Browse : Screen

        data class Detail(val id: Long) : Screen
    }
}
