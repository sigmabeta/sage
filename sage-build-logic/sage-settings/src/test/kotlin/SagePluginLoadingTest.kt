import org.gradle.testkit.runner.GradleRunner
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * Where the Android and Kotlin plugins are loaded from. Gradle keys an artifact transform by the class loader of its
 * implementation and that loader's parents, so the plugins must not sit below the generated accessors.
 */
class SagePluginLoadingTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `the Android and Kotlin plugins load with the settings plugin, above the generated accessors`() {
        app()
        // The script declares no plugin, so whatever it finds comes from the settings.
        write(
            "build.gradle.kts",
            """
            val scripts = buildscript.classLoader
            fun sees(loader: ClassLoader, name: String) = runCatching { loader.loadClass(name) }.isSuccess
            val settingsLoader = scripts.loadClass("SageSettingsPlugin").classLoader
            listOf(
                "com.android.build.gradle.internal.dependency.AarToClassTransform",
                "org.jetbrains.kotlin.gradle.plugin.KotlinPluginWrapper",
            ).forEach { name ->
                val loader = scripts.loadClass(name).classLoader
                println(name.substringAfterLast('.') + " with settings=" + (loader === settingsLoader))
                println(name.substringAfterLast('.') + " sees accessors=" + sees(loader, "$ACCESSORS"))
            }
            println("script sees accessors=" + sees(scripts, "$ACCESSORS"))
            """,
        )

        val output = runner().build().output

        for (plugin in listOf("AarToClassTransform", "KotlinPluginWrapper")) {
            assertContains(output, "$plugin with settings=true")
            assertContains(output, "$plugin sees accessors=false")
        }
        // Without this, a renamed accessor class would make the two checks above pass for nothing.
        assertContains(output, "script sees accessors=true")
    }

    @Test
    fun `the catalog's Android and Kotlin aliases resolve to the plugins the settings load`() {
        app()
        write("build.gradle.kts", CARRIED.joinToString("\n", "plugins {\n", "\n}") { "alias(libs.plugins.$it) apply false" })

        runner().build()
    }

    @Test
    fun `an alias that names a version fails the build`() {
        for (alias in CARRIED) {
            app { catalog ->
                val entry = Regex("(?m)^(${alias.replace('.', '-')} = \\{ id = \"[^\"]+\") \\}$")
                assertEquals(1, entry.findAll(catalog).count(), "$alias is not in the catalog without a version")
                catalog.replace(entry, "\$1, version = \"1.0\" }")
            }
            write("build.gradle.kts", "plugins { alias(libs.plugins.$alias) apply false }")

            assertContains(runner().buildAndFail().output, "already on the classpath with an unknown version")
        }
    }

    /** A minimal app whose submodule directory holds SAGE's own catalog, changed by [edit]. */
    private fun app(edit: (String) -> String = { it }) {
        write("sage/gradle/libs.versions.toml", edit(File("../../gradle/libs.versions.toml").readText()))
        write(
            "settings.gradle.kts",
            """
            plugins {
                id("sage.settings")
            }
            rootProject.name = "app"
            include(":core")
            """,
        )
        write("core/build.gradle.kts", "")
    }

    private fun write(path: String, text: String) {
        File(folder.root, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent())
    }

    private fun runner(): GradleRunner =
        GradleRunner.create()
            .withProjectDir(folder.root)
            .withPluginClasspath()
            // The build that runs these tests may itself run on CI.
            .withEnvironment(System.getenv() - "CI" - "GRADLE_CACHE_URL")
            .withArguments("help", "--stacktrace")

    private companion object {
        /** The class Gradle generates for `projects`. */
        const val ACCESSORS = "org.gradle.accessors.dm.RootProjectAccessor"

        /** The catalog aliases of the plugins `sage-settings` brings. */
        val CARRIED = listOf("android.application", "android.library", "android.test", "kotlin.jvm", "kotlin.multiplatform")
    }
}
