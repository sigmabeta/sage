import kotlin.test.Test
import kotlin.test.assertEquals

class SageModuleNotationTest {
    @Test
    fun `inside SAGE's own build a module is its project path`() {
        assertEquals(
            SageModuleNotation.ProjectPath(":common:appcomm"),
            sageModuleNotation(insideSage = true, path = ":common:appcomm"),
        )
    }

    @Test
    fun `in a build that includes SAGE a module is its published coordinate`() {
        assertEquals(
            SageModuleNotation.Coordinate("net.sigmabeta.sage:appcomm"),
            sageModuleNotation(insideSage = false, path = ":common:appcomm"),
        )
    }

    @Test
    fun `the coordinate's artifact is the last path segment`() {
        assertEquals(
            SageModuleNotation.Coordinate("net.sigmabeta.sage:screenshot-harness"),
            sageModuleNotation(insideSage = false, path = ":testing:screenshot-harness"),
        )
    }
}
