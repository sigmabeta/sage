import net.sigmabeta.sage.plugins.desktop.JDK_CLASSES_TASK
import net.sigmabeta.sage.plugins.desktop.LIBRARY_PROGUARD_RULES_TASK
import net.sigmabeta.sage.plugins.desktop.SERVICE_PROVIDER_RULES_TASK
import net.sigmabeta.sage.plugins.desktop.SHARED_PROGUARD_RULES_TASK
import net.sigmabeta.sage.plugins.desktop.libraryProguardRules
import net.sigmabeta.sage.plugins.desktop.serviceProviderRules
import net.sigmabeta.sage.plugins.desktop.withoutGlobalOptions
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.compose.ComposeExtension
import org.jetbrains.compose.desktop.DesktopExtension
import org.jetbrains.compose.desktop.application.dsl.ProguardSettings
import org.jetbrains.compose.desktop.application.tasks.AbstractProguardTask
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What `sage.desktop.app` gives ProGuard for the release packages, and how a module opts out, in evaluated projects. */
class SageDesktopAppReleaseShrinkingTest {
    private val dir: File = Files.createTempDirectory("sage-desktop-shrinking").toFile().also { it.deleteOnExit() }

    /** An evaluated desktop app module that sets [optimize] and does [proguard] to its release build type. */
    private fun app(optimize: Boolean? = null, proguard: ProguardSettings.() -> Unit = {}): Project =
        ProjectBuilder.builder().withProjectDir(dir).withName("app").build().also { project ->
            listOf(
                "org.jetbrains.kotlin.jvm",
                "org.jetbrains.kotlin.plugin.compose",
                "org.jetbrains.compose",
                "sage.desktop.app",
            ).forEach { project.pluginManager.apply(it) }
            optimize?.let { project.extensions.getByType(SageDesktopAppExtension::class.java).optimizeRelease.set(it) }
            project.extensions.getByType(ComposeExtension::class.java).extensions.getByType(DesktopExtension::class.java).application {
                mainClass = "com.example.desktop.MainKt"
                proguard(buildTypes.release.proguard)
            }
            (project as ProjectInternal).evaluate()
        }

    private fun Project.proguard(): AbstractProguardTask = tasks.withType(AbstractProguardTask::class.java).single()

    /** The rules files ProGuard reads, but for the JDK's classes, which depend on the JDK that runs the test. */
    private fun Project.ruleFiles(): List<String> =
        proguard().configurationFiles.map { it.name }.filter { it != "jdk-classes.pro" }

    @Test
    fun `only the release build type is shrunk, with the shared rules, the libraries' and the service providers'`() {
        val project = app()

        assertEquals("proguardReleaseJars", project.proguard().name)
        assertEquals(listOf(SHARED, LIBRARIES, PROVIDERS), project.ruleFiles())
    }

    @Test
    fun `the optimizer runs only when the app asks for it and Compose's block doesn't refuse it`() {
        assertTrue(app().proguard().dontoptimize.get())
        assertFalse(app(optimize = true).proguard().dontoptimize.get())
        assertTrue(app(optimize = true) { optimize.set(false) }.proguard().dontoptimize.get())
    }

    @Test
    fun `the module's proguard-rules file is used when it exists`() {
        File(dir, "proguard-rules.pro").writeText("# the app's own rules\n")

        assertEquals(listOf(SHARED, LIBRARIES, PROVIDERS, "proguard-rules.pro"), app().ruleFiles())
    }

    @Test
    fun `what the app sets in Compose's block is kept`() {
        val project = app {
            obfuscate.set(true)
            version.set("7.7.0")
            configurationFiles.from("extra.pro")
        }

        assertFalse(project.proguard().dontobfuscate.get())
        assertEquals("7.7.0", project.proguard().proguardVersion.get())
        assertEquals(setOf(SHARED, LIBRARIES, PROVIDERS, "extra.pro"), project.ruleFiles().toSet())
    }

    @Test
    fun `turning ProGuard off in Compose's block is the whole opt-out`() {
        val project = app { isEnabled.set(false) }

        assertTrue(project.tasks.withType(AbstractProguardTask::class.java).isEmpty())
        assertTrue("createReleaseDistributable" in project.tasks.names)
        listOf(SHARED_PROGUARD_RULES_TASK, LIBRARY_PROGUARD_RULES_TASK, SERVICE_PROVIDER_RULES_TASK, JDK_CLASSES_TASK).forEach {
            assertFalse(it in project.tasks.names, it)
        }
    }

    @Test
    fun `every rules file a library ships is collected under its name, and nothing else is`() {
        val library = jar(
            "library.jar",
            "META-INF/proguard/b.pro" to "-keep class B",
            "META-INF/proguard/a.pro" to "-keep class A\n",
            "META-INF/com.android.tools/r8/r8.pro" to "-keep class ForR8",
            "b.pro" to "-keep class Elsewhere",
        )

        assertEquals(
            """
            # The ProGuard rules the app's libraries ship.

            # library.jar: META-INF/proguard/a.pro
            -keep class A

            # library.jar: META-INF/proguard/b.pro
            -keep class B

            """.trimIndent(),
            libraryProguardRules(listOf(jar("plain.jar", "readme.txt" to "none"), library, File(dir, "absent.jar"))) { source, option -> error("$source: $option") },
        )
    }

    /** [rules] as they reach ProGuard, and what was left out of them. */
    private fun filtered(rules: String): Pair<String, List<String>> {
        val leftOut = mutableListOf<String>()
        return withoutGlobalOptions(rules) { leftOut += it } to leftOut
    }

    @Test
    fun `options for the whole app are left out of a library's rules`() {
        listOf(
            "-dontshrink", "-dontoptimize", "-dontobfuscate", "-ignorewarnings", "-dontwarn", "-dontnote", "-dontwarn **",
            "-printmapping", "-printmapping out/mapping.txt", "-printconfiguration", "-applymapping 'a file.txt'",
            "-optimizations !code/*,!field/*", "-optimizationpasses 5", "-repackageclasses ''", "-allowaccessmodification",
            "-renamesourcefileattribute SourceFile", "-verbose", "-include other.pro", "-libraryjars x.jar", "-dontpreverify",
            // Shortened or quoted, as ProGuard accepts them; it takes the first option in its own order.
            "-dontshr", "-ignorew", "-dontw", "-i other.pro", "-al", "-dont", "'-dontshrink'",
        ).forEach { option ->
            assertEquals("# Left out by SAGE: $option\n-keep class A" to listOf(option), filtered("$option\n-keep class A"))
        }
    }

    @Test
    fun `options that only R8 knows are left out, with the condition that belongs to them`() {
        val (rules, leftOut) = filtered(
            """
            -if class A
            -checkdiscard class B {
              int value() return -1;
            }
            -convertchecknotnull class C { void check(java.lang.Object); }
            -keep,allowobfuscation,allowrepackage,allowshrinking class D
            """.trimIndent(),
        )

        assertEquals(
            """
            # Left out by SAGE: -if class A
            # Left out by SAGE: -checkdiscard class B { int value() return -1; }
            # Left out by SAGE: -convertchecknotnull class C { void check(java.lang.Object); }
            -keep,allowobfuscation,allowshrinking class D
            """.trimIndent(),
            rules,
        )
        assertEquals("the allowrepackage of -keep", leftOut.last())
        assertEquals(4, leftOut.size)
    }

    @Test
    fun `comments and options that share a line keep what is theirs`() {
        assertEquals(
            "# -dontshrink is only mentioned\n-keep class A # Left out by SAGE: -dontoptimize\n -keep class B # why, -dontshrink\n" +
                "# Left out by SAGE: -dontwarn\n # everything",
            filtered(
                "# -dontshrink is only mentioned\n-keep class A -dontoptimize -keep class B # why, -dontshrink\n-dontwarn # everything",
            ).first,
        )
    }

    @Test
    fun `rules about classes a library names are untouched`() {
        val rules = """
            -if @a.Serializable class ** { static **$* *; }
            -keepclassmembers class <2>$<3> {
                a.KSerializer serializer(...);
            }
            -keep , allowshrinking @interface a.Keep
            -assumevalues class a.B { int level() return -1..3; } # -1
            -assumenosideeffects @a.ComptimeOnly class *
            -keepattributes RuntimeVisibleAnnotations,AnnotationDefault
            -dontwarn !b.**, a.**, **.internal.*
            -dontnote 'a.**'
            -keepclassmember,allowshr class a.D { *; }
            -keep public @a.B @a.C class * extends @a.E a.F
            -keep @a.B @interface *
            -keepdirectories @a, @b
            -identifiernamestring class a.C { void name(java.lang.String); }
        """.trimIndent()

        assertEquals(rules to emptyList(), filtered(rules))
    }

    /** Which filters do was found by running them through ProGuard 7.8.0. */
    @Test
    fun `a filter that holds for every class is left out`() {
        listOf(
            "**", "'**'", "\"**\"", "***", "?**", "**.*", "**.**", "*.**", "a.**,**", "**, a.**", "!a.**", "'!a.**'", "!a.**,**", "a.**, !b.**",
        ).forEach { filter ->
            listOf("-dontwarn", "-dontnote").forEach { assertEquals(listOf("$it $filter"), filtered("$it $filter").second) }
        }
        listOf("*", "*.*", "a**", "**a**", "**$*", "%", "<1>", "!**", "!**,**", "!a.**,b.**").forEach { filter ->
            assertEquals(emptyList(), filtered("-dontwarn $filter").second, filter)
        }
    }

    @Test
    fun `other files are left out, wherever they are named`() {
        listOf("-keep class A", "-keep class A {\n  *;\n}", "-keep class A extends B", "-keepattributes X", "-dontwarn a.**").forEach { rule ->
            assertEquals("$rule # Left out by SAGE: @other.pro" to listOf("@other.pro"), filtered("$rule @other.pro"))
        }
        assertEquals(
            "# Left out by SAGE: @other.pro\n-keep @a.B class *\n# Left out by SAGE: @ 'my other.pro'",
            filtered("@other.pro\n-keep @a.B class *\n@ 'my other.pro'").first,
        )
    }

    @Test
    fun `every provider that a service file names is kept with its constructor`() {
        val first = jar(
            "first.jar",
            "META-INF/services/a.Service" to "# The providers\r\n\r\n  a.Second # the default\r\na.First\r\na.Outer\$Nested\r\n",
            "META-INF/services/java.sql.Driver" to "a.First",
            "a/First.class" to "",
            "a/Second.class" to "",
            "a/Outer\$Nested.class" to "",
        )
        val second = jar("second.jar", "META-INF/services/a.Service" to "a.First\nb.InAnotherJar")
        val third = jar("third.jar", "b/InAnotherJar.class" to "")

        assertEquals(
            """
            # The classes that service files name, which ServiceLoader creates.
            -dontnote a.First
            -keep class a.First { public <init>(); }
            -dontnote a.Outer${'$'}Nested
            -keep class a.Outer${'$'}Nested { public <init>(); }
            -dontnote a.Second
            -keep class a.Second { public <init>(); }
            -dontnote b.InAnotherJar
            -keep class b.InAnotherJar { public <init>(); }

            """.trimIndent(),
            serviceProviderRules(listOf(first, second, third, File(dir, "absent.jar"))),
        )
    }

    @Test
    fun `a character that ProGuard can't read in a name is a wildcard`() {
        val name = "a.\ud835\udc9cb"

        assertEquals(
            """
            # The classes that service files name, which ServiceLoader creates.
            -dontnote a.??b
            -keep class a.??b { public <init>(); }

            """.trimIndent(),
            serviceProviderRules(listOf(jar("library.jar", "META-INF/services/a.Service" to name, "${name.replace('.', '/')}.class" to ""))),
        )
    }

    @Test
    fun `what names no class in the jars gets no rule`() {
        val library = jar(
            "library.jar",
            "META-INF/services/a.Service" to "a.Missing\n-dontshrink\na.B { *; }\na.*\n**\n1a.B\na.B a.B\n@other.pro\n",
            "META-INF/services/nested/a.Service" to "a.B",
            "META-INF/other/a.Service" to "a.B",
            "services/a.Service" to "a.B",
            "a/B.class" to "",
            // Entries whose names would pass for the lines above.
            "-dontshrink.class" to "",
            "a/B { *; }.class" to "",
            "a/*.class" to "",
            "**.class" to "",
            "1a/B.class" to "",
        )

        assertEquals(
            "# The classes that service files name, which ServiceLoader creates.\n",
            serviceProviderRules(listOf(jar("plain.jar", "readme.txt" to "none"), library)),
        )
    }

    private fun jar(name: String, vararg entries: Pair<String, String>): File = File(dir, name).also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (path, text) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }

    private companion object {
        const val SHARED = "sage-desktop-app-rules.pro"
        const val LIBRARIES = "library-rules.pro"
        const val PROVIDERS = "service-provider-rules.pro"
    }
}
