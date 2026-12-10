import net.sigmabeta.sage.plugins.components.dexSafeName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class DexSafeTestNamesTest {
    @Test
    fun `a name DEX 035 already allows is returned as it is`() {
        val name = "PageStripTest\$lambda-1_é"
        assertSame(name, dexSafeName(name))
    }

    @Test
    fun `spaces, commas and apostrophes become underscores`() {
        assertEquals("the_app_s_names__in_order", dexSafeName("the app's names, in order"))
    }

    @Test
    fun `characters only DEX 040 allows are replaced too`() {
        assertEquals("a_b_c_d", dexSafeName("a b c d"))
    }

    @Test
    fun `a supplementary character is kept`() {
        val name = "note𝄞"
        assertSame(name, dexSafeName(name))
    }
}
