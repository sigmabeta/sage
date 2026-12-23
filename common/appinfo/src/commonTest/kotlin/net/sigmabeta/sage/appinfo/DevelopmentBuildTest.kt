package net.sigmabeta.sage.appinfo

import kotlin.test.Test
import kotlin.test.assertEquals

/** The names are what the build logic's `AppVersionTest` pins for each kind of build. */
class DevelopmentBuildTest {
    @Test
    fun `only the dev version is a development build`() {
        val cases = mapOf(
            "0.0.0-dev" to true,
            "1.2.3" to false, // a release
            "261210" to false, // a nightly
            "" to false,
        )

        assertEquals(cases, cases.mapValues { (versionName, _) -> isDevelopmentBuild(versionName) })
    }
}
