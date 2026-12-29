import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Real KSP runs in `:real`, a `sage.jvm` module whose `ItemDao` inherits its one function from `:api`. The processor
 * does what Room does for a DAO: it writes an implementation whose return type, and whose answer when there is no row,
 * follow the inherited function's nullability.
 *
 * The function suspends, so both versions of it compile to the same method (it returns `Object`, marked `@Nullable`),
 * and only the Kotlin metadata of `:api`'s class tells them apart. KSP's own inputs leave that metadata out.
 */
class KspClasspathKeyBuildTest {
    private val dir: File = Files.createTempDirectory("ksp-classpath-key").toFile().also { it.deleteOnExit() }

    private val generated = File(dir, "real/build/generated/ksp/main/kotlin/com/example/real/ItemDao_Impl.kt")

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    /** A version from SAGE's catalog; the test runs in `sage-build-logic/convention`. */
    private fun catalogVersion(name: String): String {
        val line = File("../../gradle/libs.versions.toml").readLines().first { it.startsWith("$name = ") }
        return line.substringAfter('"').substringBefore('"')
    }

    private fun project() {
        write("gradle.properties", "org.gradle.jvmargs=-Xmx2g\norg.gradle.caching=true")
        write(
            "settings.gradle.kts",
            """
            pluginManagement {
                repositories {
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositories {
                    mavenCentral()
                }
                versionCatalogs {
                    create("libs") {
                        version("ktlintTool", "${catalogVersion("ktlintTool")}")
                        version("gummyBears", "${catalogVersion("gummyBears")}")
                        library("kotlin-stdlib", "org.jetbrains.kotlin", "kotlin-stdlib").version("${catalogVersion("kotlin")}")
                    }
                }
            }
            buildCache {
                local {
                    directory = File(rootDir, "build-cache")
                }
            }
            rootProject.name = "ksp-classpath-key"
            include(":api", ":processor", ":real")
            """,
        )
        write("build.gradle.kts", "")
        write("api/build.gradle.kts", """plugins { id("sage.jvm") }""")
        write(
            "processor/build.gradle.kts",
            """
            plugins {
                id("sage.jvm")
            }

            dependencies {
                implementation("com.google.devtools.ksp:symbol-processing-api:${catalogVersion("ksp")}")
            }
            """,
        )
        write(
            "processor/src/main/resources/META-INF/services/com.google.devtools.ksp.processing.SymbolProcessorProvider",
            "com.example.processor.DaoProcessorProvider",
        )
        write(
            "processor/src/main/kotlin/com/example/processor/DaoProcessor.kt",
            """
            package com.example.processor

            import com.google.devtools.ksp.getClassDeclarationByName
            import com.google.devtools.ksp.processing.Dependencies
            import com.google.devtools.ksp.processing.Resolver
            import com.google.devtools.ksp.processing.SymbolProcessor
            import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
            import com.google.devtools.ksp.processing.SymbolProcessorProvider
            import com.google.devtools.ksp.symbol.KSAnnotated

            class DaoProcessorProvider : SymbolProcessorProvider {
                override fun create(environment: SymbolProcessorEnvironment) = DaoProcessor(environment)
            }

            class DaoProcessor(private val environment: SymbolProcessorEnvironment) : SymbolProcessor {
                private var done = false

                override fun process(resolver: Resolver): List<KSAnnotated> {
                    if (done) return emptyList()
                    done = true
                    val dao = resolver.getClassDeclarationByName("com.example.real.ItemDao")!!
                    val find = dao.getAllFunctions().first { it.simpleName.asString() == "find" }
                    val nullable = find.returnType!!.resolve().isMarkedNullable
                    val type = if (nullable) "Item?" else "Item"
                    val noRow = if (nullable) "null" else "error(\"no row\")"
                    environment.codeGenerator
                        .createNewFile(Dependencies(false, dao.containingFile!!), "com.example.real", "ItemDao_Impl")
                        .writer()
                        .use {
                            it.write(
                                "package com.example.real\n\nimport com.example.api.Item\n\n" +
                                    "class ItemDao_Impl : ItemDao {\n" +
                                    "    override suspend fun find(id: Long): ${'$'}type = ${'$'}noRow\n}\n",
                            )
                        }
                    return emptyList()
                }
            }
            """,
        )
        write(
            "real/build.gradle.kts",
            """
            plugins {
                id("sage.jvm")
                id("com.google.devtools.ksp")
            }

            dependencies {
                implementation(project(":api"))
                ksp(project(":processor"))
            }
            """,
        )
        write(
            "real/src/main/kotlin/com/example/real/ItemDao.kt",
            "package com.example.real\n\nimport com.example.api.ItemSource\n\ninterface ItemDao : ItemSource",
        )
    }

    private fun api(returnType: String, privateBody: String = "1") = write(
        "api/src/main/kotlin/com/example/api/ItemSource.kt",
        """
        package com.example.api

        class Item {
            override fun hashCode(): Int = seed()

            private fun seed(): Int = $privateBody
        }

        interface ItemSource {
            suspend fun find(id: Long): $returnType
        }
        """,
    )

    private fun build(): BuildResult = GradleRunner.create()
        .withProjectDir(dir)
        .withPluginClasspath()
        .withArguments(":real:compileKotlin", "--configuration-cache", "--stacktrace", *mavenMirrorArguments())
        .build()

    private fun BuildResult.ksp(): TaskOutcome? = task(":real:kspKotlin")?.outcome

    /** What a fresh checkout has: the build cache, and nothing built. */
    private fun deleteOutputs() = listOf("api", "real").forEach { File(dir, "$it/build").deleteRecursively() }

    @Test
    fun `a function made nullable in another module is not served the code generated for the old one`() {
        project()
        api("Item")
        build()
        assertTrue("find(id: Long): Item = error" in generated.readText(), generated.readText())

        api("Item?")
        deleteOutputs()
        val result = build()

        assertEquals(TaskOutcome.SUCCESS, result.ksp(), result.output)
        assertTrue("find(id: Long): Item? = null" in generated.readText(), generated.readText())
    }

    @Test
    fun `a function made non-null in another module is not served the code generated for the old one`() {
        project()
        api("Item?")
        build()

        api("Item")
        deleteOutputs()
        val result = build()

        assertEquals(TaskOutcome.SUCCESS, result.ksp(), result.output)
        assertTrue("find(id: Long): Item = error" in generated.readText(), generated.readText())
    }

    @Test
    fun `the generated code follows a changed nullability in a checkout that is already built`() {
        project()
        api("Item")
        build()

        api("Item?")
        val result = build()

        assertEquals(TaskOutcome.SUCCESS, result.ksp(), result.output)
        assertTrue("find(id: Long): Item? = null" in generated.readText(), generated.readText())
    }

    @Test
    fun `a changed private body in another module still gets the generated code from the cache`() {
        project()
        api("Item")
        build()

        api("Item", privateBody = "2")
        deleteOutputs()
        val result = build()

        assertEquals(TaskOutcome.FROM_CACHE, result.ksp(), result.output)
    }
}
