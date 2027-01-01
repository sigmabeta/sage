package net.sigmabeta.sage.appinfo

import kotlin.test.Test
import kotlin.test.assertEquals

/** Parsing of the asset text; the texts are what `sage.android.app` writes, or broken variants of it. */
class BuildInfoAssetTest {
    private fun read(buildInfo: String?): AppInfo =
        appInfo(isDebug = false, versionName = "3.1.0", versionCode = 310_990_017, buildInfo = buildInfo)

    private fun identity(buildInfo: String?): Pair<String, Long?> =
        read(buildInfo).let { it.buildBranch to it.buildTimeMs }

    @Test
    fun `the version and debug flag are the caller's and the identity is the asset's`() {
        assertEquals(
            AppInfo(
                isDebug = true,
                versionName = "3.1.0",
                versionCode = 310_990_017,
                buildTimeMs = 1_700_000_000_000L,
                buildBranch = "feature/x=1",
            ),
            appInfo(true, "3.1.0", 310_990_017, "branch=feature/x=1\ncommitTimeMs=1700000000000\n"),
        )
    }

    @Test
    fun `an asset with the commit reads the same as one without it`() {
        val commit = "commit=0123456789abcdef0123456789abcdef01234567\n"

        assertEquals("main" to 5L, identity("branch=main\n${commit}commitTimeMs=5\n"))
        assertEquals("main" to 5L, identity("branch=main\ncommitTimeMs=5\n"))
        assertEquals("unknown" to null, identity("branch=unknown\ncommit=unknown\n"))
    }

    @Test
    fun `escaped characters in a branch are read back`() {
        assertEquals("""für\x""", read("""branch=f\u00fcr\\x""").buildBranch)
    }

    @Test
    fun `a missing or empty asset is an unknown branch and no time`() {
        listOf(null, "", "\n", "not a properties file").forEach { assertEquals("unknown" to null, identity(it), "$it") }
    }

    @Test
    fun `a missing or malformed value does not affect the other`() {
        assertEquals("main" to null, identity("branch=main\n"))
        assertEquals("main" to null, identity("branch=main\ncommitTimeMs=\n"))
        assertEquals("main" to null, identity("branch=main\ncommitTimeMs=yesterday\n"))
        assertEquals("unknown" to 5L, identity("commitTimeMs=5\n"))
        assertEquals("unknown" to 5L, identity("branch= \ncommitTimeMs=5\n"))
    }

    @Test
    fun `an asset with a broken escape is unreadable, not a crash`() {
        assertEquals("unknown" to null, identity("""branch=\u12"""))
    }
}
