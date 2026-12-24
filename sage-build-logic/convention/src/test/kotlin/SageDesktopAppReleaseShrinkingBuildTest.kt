import net.sigmabeta.sage.plugins.desktop.JDK_CLASSES_TASK
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Real ProGuard runs over a small desktop app that declares nothing about shrinking, with the configuration cache on.
 * The app is Java without dependencies, so the builds fetch only ProGuard and compile no Kotlin.
 */
class SageDesktopAppReleaseShrinkingBuildTest {
    private val dir: File = Files.createTempDirectory("desktop-shrinking-build").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    private fun project() {
        write("settings.gradle.kts", """rootProject.name = "app"""")
        write("gradle.properties", "kotlin.stdlib.default.dependency=false")
        write(
            "build.gradle.kts",
            """
            plugins {
                id("org.jetbrains.kotlin.jvm")
                id("org.jetbrains.kotlin.plugin.compose")
                id("org.jetbrains.compose")
                id("sage.desktop.app")
            }

            repositories { mavenCentral() }

            // On the compile classpath only, so that ProGuard finds it missing, as it finds OkHttp's optional libraries.
            val absent = sourceSets.create("absent")

            dependencies {
                compileOnly(absent.output)
                implementation(files("library.jar"))
            }

            // Nothing here is Kotlin but the generated build info, which would need the standard library.
            tasks.compileKotlin { enabled = false }

            sageDesktopApp { buildInfoPackage.set("com.example.desktop") }

            compose.desktop.application {
                mainClass = "com.example.desktop.Main"
                providers.gradleProperty("jdk").orNull?.let { javaHome = it }
            }
            """,
        )
        write(
            "src/absent/java/org/conscrypt/Conscrypt.java",
            """
            package org.conscrypt;

            public class Conscrypt {
                public static void load() {}
            }
            """,
        )
        write(
            "src/main/java/com/example/desktop/Main.java",
            """
            package com.example.desktop;

            public class Main {
                public static void main(String[] args) {
                    try {
                        org.conscrypt.Conscrypt.load();
                    } catch (NoClassDefFoundError expected) {
                        Used.fail();
                    }
                }
            }
            """,
        )
        write(
            "src/main/java/com/example/desktop/Used.java",
            """
            package com.example.desktop;

            class Used {
                static void fail() {
                    throw new IllegalStateException("on purpose");
                }
            }
            """,
        )
        listOf("Unused", "KeptByApp", "KeptByLibrary").forEach {
            write("src/main/java/com/example/desktop/$it.java", "package com.example.desktop;\n\nclass $it {}")
        }
        write("proguard-rules.pro", "-keep class com.example.desktop.KeptByApp")
        ZipOutputStream(File(dir, "library.jar").outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("META-INF/proguard/library.pro"))
            // The options for the whole app would undo the shrinking or, being R8's, stop ProGuard.
            zip.write("-dontshrink\n-keep class com.example.desktop.KeptByLibrary\n-checkdiscard class A\n".toByteArray())
            zip.closeEntry()
            // The provider is in the app's jar. The app never loads the second service, whose providers are wrong.
            zip.putNextEntry(ZipEntry("META-INF/services/java.lang.Runnable"))
            zip.write("com.example.desktop.Providers\$NamedByLibrary\n".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("META-INF/services/com.example.Service"))
            zip.write("com.example.MissingProvider\ncom.example.desktop.Providers\$WithoutConstructor\n".toByteArray())
            zip.closeEntry()
        }
    }

    private fun shrink(jdk: File, vararg arguments: String): BuildResult = GradleRunner.create()
        .withProjectDir(dir)
        .withPluginClasspath()
        .withArguments("proguardReleaseJars", "-Pjdk=$jdk", "--configuration-cache", "--stacktrace", *arguments, *mavenMirrorArguments())
        .build()

    private val shrunkJars: File get() = File(dir, "build/compose/tmp/main-release/proguard")

    private fun shrunkClasses(): Set<String> = ZipFile(File(shrunkJars, "app.jar")).use { jar ->
        jar.entries().asSequence().filter { it.name.endsWith(".class") }
            .map { it.name.substringAfterLast('/').removeSuffix(".class") }.toSet()
    }

    /** What the shrunk app prints. */
    private fun run(): String {
        val process = ProcessBuilder("$JDK/bin/java", "-cp", "$shrunkJars/*", "com.example.desktop.Main").redirectErrorStream(true).start()
        return process.inputStream.bufferedReader().readText().also { process.waitFor() }
    }

    @Test
    fun `an app is shrunk by the shared rules, a library's and its own, and its stack traces stay readable`() {
        project()

        val result = shrink(JDK)

        assertTrue("library.jar: META-INF/proguard/library.pro: left out '-dontshrink'" in result.output, result.output)
        // Without the shared rule for Conscrypt, ProGuard would have failed on the missing class.
        assertEquals(setOf("Main", "Used", "KeptByApp", "KeptByLibrary"), shrunkClasses())
        val output = run()
        assertTrue("at com.example.desktop.Used.fail(Used.java:5)" in output, output)
        assertTrue("at com.example.desktop.Main.main(Main.java:8)" in output, output)
        assertEquals(File(JDK, "jmods").isDirectory, result.task(":$JDK_CLASSES_TASK") == null, result.output)
    }

    /** Loads its services, one provider named by the app's own service file and one by the library's. */
    private fun projectWithProviders() {
        project()
        write("src/main/resources/META-INF/services/java.lang.Runnable", "com.example.desktop.Providers\$NamedByApp")
        write(
            "src/main/java/com/example/desktop/Providers.java",
            """
            package com.example.desktop;

            class Providers {
                public static class NamedByApp implements Runnable {
                    public void run() { System.out.println("the app's provider"); }
                }

                public static class NamedByLibrary implements Runnable {
                    public void run() { System.out.println("the library's provider"); }
                }

                public static class WithoutConstructor {
                    WithoutConstructor(int number) {}
                }
            }
            """,
        )
        write(
            "src/main/java/com/example/desktop/Main.java",
            """
            package com.example.desktop;

            public class Main {
                public static void main(String[] args) {
                    java.util.ServiceLoader.load(Runnable.class).forEach(Runnable::run);
                }
            }
            """,
        )
    }

    @Test
    fun `a class that only a service file names is loaded in the shrunk app, from the app's jar or a library's`() {
        projectWithProviders()

        // Compose shows what ProGuard prints only when asked to, or when it fails.
        val output = shrink(JDK, "-Pcompose.desktop.verbose=true").output

        assertEquals(setOf("the app's provider", "the library's provider"), run().trim().lines().toSet())
        assertTrue("ProGuard, version" in output, output)
        listOf("MissingProvider", "WithoutConstructor", "org.apache.commons.logging", "log4j", "slf4j").forEach {
            assertFalse("'[^']*$it[^']*'".toRegex().containsMatchIn(output), output)
        }
    }

    @Test
    fun `rules and providers are found in jars that the app lists itself, with the tasks that build them`() {
        projectWithProviders()
        listOf("KeptByMainJar", "KeptByBuiltJar").forEach {
            write("src/main/java/com/example/desktop/$it.java", "package com.example.desktop;\n\nclass $it {}")
        }
        write("src/main/resources/META-INF/proguard/main.pro", "-keep class com.example.desktop.KeptByMainJar")
        write("built/META-INF/proguard/built.pro", "-keep class com.example.desktop.KeptByBuiltJar")
        File(dir, "build.gradle.kts").appendText(
            """

            tasks.register<Jar>("builtJar") {
                archiveFileName = "built.jar"
                from("built")
            }

            compose.desktop.application {
                disableDefaultConfiguration()
                fromFiles("library.jar", "build/libs/built.jar")
                mainJar.set(layout.buildDirectory.file("libs/app.jar"))
                dependsOn("jar", "builtJar")
            }
            """.trimIndent(),
        )

        shrink(JDK)

        assertEquals(setOf("the app's provider", "the library's provider"), run().trim().lines().toSet())
        val kept = shrunkClasses().filter { it.startsWith("KeptBy") }.toSet()
        assertEquals(setOf("KeptByApp", "KeptByLibrary", "KeptByMainJar", "KeptByBuiltJar"), kept)
    }

    /**
     * What the shrunk app prints for an error it logs with Commons Logging, in the version PDFBox brings, and [libraries],
     * with [rules] of its own.
     */
    private fun loggedWith(vararg libraries: String, rules: String = ""): String {
        project()
        val dependencies = (libraries.toList() + "commons-logging:commons-logging:1.4.0").joinToString("; ") { "implementation(\"$it\")" }
        File(dir, "build.gradle.kts").appendText("\ndependencies { $dependencies }\n")
        write(
            "src/main/java/com/example/desktop/Main.java",
            """
            package com.example.desktop;

            public class Main {
                public static void main(String[] args) {
                    org.apache.commons.logging.LogFactory.getLog(Main.class).error("a message");
                }
            }
            """,
        )
        File(dir, "proguard-rules.pro").appendText(rules)
        shrink(JDK)
        return run()
    }

    /** The factories of Commons Logging that the shrunk app still has. */
    private fun logFactories(): Set<String> = shrunkJars.listFiles().orEmpty().filter { it.name.endsWith(".jar") }.flatMap { jar ->
        ZipFile(jar).use { zip -> zip.entries().asSequence().map { it.name }.toList() }
    }.mapNotNull { Regex("org/apache/commons/logging/impl/(\\w*LogFactory\\w*)\\.class").matchEntire(it)?.groupValues?.get(1) }.toSet()

    @Test
    fun `Commons Logging logs to the JDK in a shrunk app without another logger`() {
        val output = loggedWith()

        assertTrue("SEVERE: a message" in output, output)
        assertEquals(setOf("LogFactoryImpl"), logFactories())
    }

    @Test
    fun `Commons Logging logs to SLF4J in a shrunk app that has it`() {
        val output = loggedWith("org.slf4j:slf4j-api:2.0.20", "org.slf4j:slf4j-simple:2.0.20")

        // Commons Logging's factory for SLF4J adds its marker.
        assertEquals("[main] ERROR com.example.desktop.Main -  COMMONS-LOGGING a message", output.trim())
        assertEquals(setOf("LogFactoryImpl", "Slf4jLogFactory"), logFactories())
    }

    @Test
    fun `Commons Logging logs to Log4j in a shrunk app that has its API`() {
        val output = loggedWith(
            "org.apache.logging.log4j:log4j-api:2.24.2",
            // Annotations and OSGi classes that Log4j's API mentions.
            rules = "-dontwarn org.osgi.**,aQute.**,edu.umd.**,org.jspecify.**,com.google.errorprone.**\n",
        )

        assertTrue("ERROR Main a message" in output, output)
        assertEquals(setOf("LogFactoryImpl", "Log4jApiLogFactory"), logFactories())
    }

    @Test
    fun `a JDK without jmods has its classes exported once, and again when it is updated`() {
        project()
        val jdk = File(dir, "jdk").apply { mkdirs() }
        val release = File(JDK, "release").copyTo(File(jdk, "release"))
        JDK.listFiles().orEmpty().filter { it.name != "jmods" && it.name != "release" }.forEach {
            Files.createSymbolicLink(File(jdk, it.name).toPath(), it.toPath())
        }

        assertEquals(TaskOutcome.SUCCESS, shrink(jdk).task(":$JDK_CLASSES_TASK")?.outcome)
        assertEquals(setOf("Main", "Used", "KeptByApp", "KeptByLibrary"), shrunkClasses())

        val second = shrink(jdk)
        assertTrue("Reusing configuration cache." in second.output, second.output)
        assertEquals(TaskOutcome.UP_TO_DATE, second.task(":$JDK_CLASSES_TASK")?.outcome)
        assertEquals(TaskOutcome.UP_TO_DATE, second.task(":proguardReleaseJars")?.outcome)

        // The JDK is updated in its folder, as a distribution's package does.
        release.appendText("BUILD_INFO=\"another build\"\n")
        val updated = shrink(jdk)
        assertEquals(TaskOutcome.SUCCESS, updated.task(":$JDK_CLASSES_TASK")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, updated.task(":proguardReleaseJars")?.outcome)
    }

    private companion object {
        val JDK = File(System.getProperty("java.home"))
    }
}
