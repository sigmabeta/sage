package net.sigmabeta.sage.appinfo

import kotlin.test.Test
import kotlin.test.assertEquals

/** The names rules mirror the build logic's `AppVersionTest`; anything malformed is `Other`, never a release. */
class VersionKindTest {
    @Test
    fun `every mode and malformed version maps to its kind`() {
        val cases = mapOf(
            "1.2.3" to AppVersionKind.Release,
            "0.2.0" to AppVersionKind.Release,
            "261210" to AppVersionKind.Nightly,
            "240229" to AppVersionKind.Nightly,
            "0.0.0-dev" to AppVersionKind.Dev,
            "" to AppVersionKind.Other,
            "dev" to AppVersionKind.Other,
            "1.2" to AppVersionKind.Other,
            "v1.2.3" to AppVersionKind.Other,
            "1.2.3.4" to AppVersionKind.Other,
            "1.02.3" to AppVersionKind.Other,
            "3.0.1-beta02" to AppVersionKind.Other,
            "261332" to AppVersionKind.Other,
            "261131" to AppVersionKind.Other,
            "260229" to AppVersionKind.Other,
            "26121" to AppVersionKind.Other,
            "2612100" to AppVersionKind.Other,
            "26-12-10" to AppVersionKind.Other,
            " 261210" to AppVersionKind.Other,
        )

        assertEquals(cases, cases.mapValues { (versionName, _) -> appVersionKind(versionName) })
    }
}
