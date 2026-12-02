import org.gradle.api.tasks.bundling.Jar
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SageComposeResourcesModulePluginTest {
    private val resourcePackage = "com.example.strings.generated.resources"

    @Test
    fun `the jar packs the prepared resources under composeResources and the resource package`() {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("base"); project.pluginManager.apply("sage.compose.resources")
        project.extensions.getByType(SageComposeResourcesExtension::class.java).resourcePackage(resourcePackage)

        val prepared = File(
            project.layout.buildDirectory.get().asFile,
            "generated/compose/resourceGenerator/preparedResources/commonMain/composeResources",
        )
        File(prepared, "values/strings.commonMain.cvr").apply {
            parentFile.mkdirs()
            writeText("title=Hello")
        }
        File(prepared, "font/face.otf").apply {
            parentFile.mkdirs()
            writeText("glyphs")
        }

        val jar = project.tasks.getByName("composeResourcesElementsJar") as Jar
        jar.destinationDirectory.get().asFile.mkdirs()
        jar.actions.forEach { it.execute(jar) }

        val entries = ZipFile(jar.archiveFile.get().asFile).use { zip ->
            zip.entries().asSequence().map { it.name }.filterNot { it.endsWith("/") || it.startsWith("META-INF") }.toSortedSet()
        }
        assertEquals(
            sortedSetOf(
                "composeResources/$resourcePackage/font/face.otf",
                "composeResources/$resourcePackage/values/strings.commonMain.cvr",
            ),
            entries,
        )
    }

    @Test
    fun `the jar is the only artifact of the consumable composeResourcesElements configuration`() {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("base"); project.pluginManager.apply("sage.compose.resources")

        val elements = project.configurations.getByName("composeResourcesElements")
        assertTrue(elements.isCanBeConsumed)
        assertTrue(!elements.isCanBeResolved)
        val consumable = project.configurations.filter { it.isCanBeConsumed && it.allArtifacts.files.any { f -> f.name.endsWith("-compose-resources.jar") } }
        assertEquals(listOf("composeResourcesElements"), consumable.map { it.name })
        val artifact = assertNotNull(elements.allArtifacts.files.singleOrNull())
        assertTrue(artifact.name.endsWith("-compose-resources.jar"), artifact.name)
    }
}
