import net.sigmabeta.sage.plugins.components.DetektConfigLayer
import net.sigmabeta.sage.plugins.components.SageDetektRules
import net.sigmabeta.sage.plugins.components.detektSetup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SageDetektRulesTest {
    @Test
    fun `a build that has not opted in keeps detekt's old setup, the app's file alone and no defaults`() {
        val setup = detektSetup(sharedRules = null)

        assertEquals(listOf(DetektConfigLayer.App), setup.layers)
        assertFalse(setup.buildUponDefaultConfig)
    }

    @Test
    fun `a build that opts in layers detekt's defaults, then the shared rules, then the app's file last so it wins`() {
        val setup = detektSetup(sharedRules = "true")

        assertEquals(listOf(DetektConfigLayer.Shared, DetektConfigLayer.App), setup.layers)
        assertTrue(setup.buildUponDefaultConfig)
    }

    @Test
    fun `any value other than true is not an opt in`() {
        assertEquals(listOf(DetektConfigLayer.App), detektSetup(sharedRules = "false").layers)
        assertEquals(listOf(DetektConfigLayer.App), detektSetup(sharedRules = "yes").layers)
    }

    @Test
    fun `the shared rules guard platform APIs that compile on the JVM but crash on older Android`() {
        val text = SageDetektRules.text()
        val forbiddenImport = text.substringAfter("  ForbiddenImport:").substringBefore("\n  ForbiddenMethodCall:")

        assertTrue("active: true" in forbiddenImport, forbiddenImport)
        assertTrue("'java.util.HexFormat'" in forbiddenImport, forbiddenImport)
    }

    @Test
    fun `the shared rules fail the build on any finding`() {
        assertTrue("maxIssues: 0" in SageDetektRules.text())
    }

    @Test
    fun `the shared rules name no app`() {
        val text = SageDetektRules.text().lowercase()

        listOf("chipbox", "vgls", "vgleadsheets", "sage-sample", "sagefarm").forEach {
            assertFalse(it in text, "shared rules mention $it")
        }
    }
}
