import net.sigmabeta.sage.plugins.desktop.PrepareSystemJvmAppImage
import net.sigmabeta.sage.plugins.desktop.systemJvmLauncherScript
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrepareSystemJvmAppImageTest {
    private fun tempDir(): File = Files.createTempDirectory("prepare-system-jvm").toFile().also { it.deleteOnExit() }

    private fun write(file: File, text: String) {
        file.parentFile.mkdirs()
        file.writeText(text)
    }

    private fun makeExecutable(file: File) {
        try {
            Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rwxr-xr-x"))
        } catch (_: UnsupportedOperationException) {
            file.setExecutable(true, false)
        }
    }

    private fun writeImage(image: File, cfg: String, launcher: String = "demo") {
        write(File(image, ".jpackage.xml"), "<app-image><name>$launcher</name></app-image>\n")
        write(File(image, "bin/$launcher"), "old fake launcher binary\n")
        write(File(image, "lib/runtime/bin/java"), "old bundled java\n")
        write(File(image, "lib/runtime/marker.txt"), "bundled runtime marker\n")
        write(File(image, "lib/libapplauncher.so"), "old launcher helper\n")
        write(File(image, "lib/app/$launcher.cfg"), cfg)
        write(File(image, "lib/app/app.jar"), "app jar\n")
        write(File(image, "lib/app/lib.jar"), "lib jar\n")
        write(File(image, "lib/app/extra.jar"), "extra jar\n")
        write(File(image, "lib/app/resources/splash.png"), "splash\n")
        write(File(image, "lib/app/resources/default file"), "resource\n")
        write(File(image, "lib/app/other.txt"), "keep me\n")
    }

    private fun prepareImage(
        image: File,
        output: File,
        launcher: String = "demo",
        icon: File = File(output.parentFile, "${output.name}-icon.png").also { write(it, "icon bytes\n") },
        resourcesDirectory: File = File(output.parentFile, "${output.name}-resources"),
    ): PrepareSystemJvmAppImage {
        val project = ProjectBuilder.builder().withProjectDir(tempDir()).build()
        val task = project.tasks.register("prepareSystemJvmAppImage", PrepareSystemJvmAppImage::class.java) {
            appImageDir.set(image)
            iconFile.set(icon)
            launcherName.set(launcher)
            outputDirectory.set(output)
            this.resourcesDirectory.set(resourcesDirectory)
        }.get()
        task.prepare()
        return task
    }

    private fun fakeJavaHome(root: File): File {
        val home = File(root, "java home")
        val java = File(home, "bin/java")
        write(
            java,
            """
            #!/bin/sh
            for arg in "${'$'}@"; do
              printf '%s\n' "${'$'}arg"
            done
            """.trimIndent() + "\n",
        )
        makeExecutable(java)
        return home
    }

    private data class RunResult(val exitCode: Int, val stdout: String, val stderr: String) {
        fun outputLines(): List<String> =
            if (stdout.isEmpty()) emptyList() else stdout.removeSuffix("\n").split("\n")
    }

    private fun run(
        command: List<String>,
        env: Map<String, String?>,
        workingDir: File? = null,
    ): RunResult {
        val builder = ProcessBuilder(command)
        if (workingDir != null) builder.directory(workingDir)
        val environment = builder.environment()
        for ((key, value) in env) {
            if (value == null) environment.remove(key) else environment[key] = value
        }
        val process = builder.start()
        val stdout = process.inputStream.bufferedReader().readText()
        val stderr = process.errorStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        return RunResult(exitCode, stdout, stderr)
    }

    private fun findExecutable(name: String): File =
        System.getenv("PATH").orEmpty().split(File.pathSeparator)
            .map { File(it, name) }
            .firstOrNull { it.isFile && it.canExecute() }
            ?: error("No '$name' on PATH")

    @Test
    fun `prepares an image without a bundled JVM and runs the cfg on the system Java`() {
        val root = tempDir()
        val image = File(root, "source image")
        val cfg = """
            [Application]
            app.classpath=${'$'}APPDIR/app.jar
            app.classpath=${'$'}APPDIR/lib.jar
            app.classpath=extra.jar
            app.classpath=/opt/shared/absolute.jar
            app.mainclass=com.example.MainKt

            [JavaOptions]
            java-options=-Djpackage.app-version=1.0.0
            java-options=-Djava.library.path=${'$'}APPDIR/resources
            java-options=-splash:${'$'}APPDIR/resources/splash.png
            java-options=-Droot=${'$'}ROOTDIR
            java-options=-Dimages=${'$'}{ROOTDIR}/lib/app/resources
            java-options=-Dmessage=hello 'world'

            [ArgOptions]
            arguments=--default=two words
            arguments=${'$'}APPDIR/resources/default file
        """.trimIndent() + "\n"
        writeImage(image, cfg)

        val output = File(root, "prepared image's")
        write(File(output, "stale.txt"), "stale\n")
        prepareImage(image, output)

        assertFalse(File(output, "stale.txt").exists())
        assertTrue(File(output, ".jpackage.xml").isFile)
        assertTrue(File(output, "lib/app/demo.cfg").isFile)
        assertTrue(File(output, "lib/app/app.jar").isFile)
        assertTrue(File(output, "lib/app/resources/splash.png").isFile)
        assertTrue(File(output, "lib/app/resources/default file").isFile)
        assertTrue(File(output, "lib/app/other.txt").isFile)
        assertFalse(File(output, "lib/runtime").exists())
        assertFalse(File(output, "lib/libapplauncher.so").exists())
        assertTrue(output.walkTopDown().none { it.name == "java" }, "no JVM files in the output")

        val script = File(output, "bin/demo")
        assertTrue(script.isFile)
        assertTrue(script.canExecute())
        assertEquals("rwxr-xr-x", PosixFilePermissions.toString(Files.getPosixFilePermissions(script.toPath())))
        assertEquals("#!/bin/sh", script.readLines().first())
        assertFalse("old fake launcher" in script.readText())

        val fakeHome = fakeJavaHome(root)
        val appDir = File(output, "lib/app").canonicalFile.absolutePath
        val rootDir = output.canonicalFile.absolutePath
        val classpath = listOf(
            "$appDir/app.jar",
            "$appDir/lib.jar",
            "$appDir/extra.jar",
            "/opt/shared/absolute.jar",
        ).joinToString(":")
        val run = run(
            listOf("/bin/sh", script.absolutePath, "one two", "*", "quote's"),
            env = mapOf(
                "JAVA_HOME" to fakeHome.absolutePath,
                "APPDIR" to null,
                "BINDIR" to null,
            ),
        )

        assertEquals(0, run.exitCode, run.stderr)
        assertEquals(
            listOf(
                "-Djpackage.app-version=1.0.0",
                "-Djava.library.path=$appDir/resources",
                "-splash:$appDir/resources/splash.png",
                "-Droot=$rootDir",
                "-Dimages=$rootDir/lib/app/resources",
                "-Dmessage=hello 'world'",
                "-cp",
                classpath,
                "com.example.MainKt",
                "--default=two words",
                "$appDir/resources/default file",
                "one two",
                "*",
                "quote's",
            ),
            run.outputLines(),
        )
    }

    @Test
    fun `writes the launcher icon to a clean resource directory`() {
        val root = tempDir()
        val image = File(root, "source")
        val cfg = """
            [Application]
            app.classpath=${'$'}APPDIR/app.jar
            app.mainclass=com.example.MainKt
        """.trimIndent() + "\n"
        writeImage(image, cfg, launcher = "other")
        val output = File(root, "prepared")
        val resources = File(root, "resources")
        write(File(resources, "stale.png"), "stale\n")
        write(File(resources, "nested/stale.txt"), "stale\n")
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 1, 2)
        val icon = File(root, "custom icon.png").also { it.writeBytes(bytes) }

        prepareImage(image, output, launcher = "other", icon = icon, resourcesDirectory = resources)

        val files = resources.walkTopDown().filter { it.isFile }
            .map { it.relativeTo(resources).invariantSeparatorsPath }
            .sorted().toList()
        assertEquals(listOf("other.png"), files)
        assertContentEquals(bytes, File(resources, "other.png").readBytes())
    }

    @Test
    fun `runs an app mainjar and follows a relative symlink to the launcher`() {
        val root = tempDir()
        val image = File(root, "source")
        val cfg = """
            [Application]
            app.mainjar=${'$'}APPDIR/app.jar

            [JavaOptions]
            java-options=-Dhome=${'$'}APPDIR/resources
        """.trimIndent() + "\n"
        writeImage(image, cfg)
        val output = File(root, "prepared")
        prepareImage(image, output)

        val links = File(root, "links").also { it.mkdirs() }
        val script = File(output, "bin/demo")
        val link = File(links, "demo-link")
        Files.createSymbolicLink(link.toPath(), link.parentFile.toPath().relativize(script.toPath()))
        val fakeHome = fakeJavaHome(root)
        val appDir = File(output, "lib/app").canonicalFile.absolutePath

        val run = run(
            listOf("/bin/sh", link.absolutePath, "arg with space"),
            env = mapOf(
                "JAVA_HOME" to fakeHome.absolutePath,
                "APPDIR" to null,
                "BINDIR" to null,
            ),
        )

        assertEquals(0, run.exitCode, run.stderr)
        assertEquals(
            listOf(
                "-Dhome=$appDir/resources",
                "-jar",
                "$appDir/app.jar",
                "arg with space",
            ),
            run.outputLines(),
        )
    }

    @Test
    fun `fails clearly when no Java runtime is found`() {
        val root = tempDir()
        val image = File(root, "source")
        val cfg = """
            [Application]
            app.classpath=${'$'}APPDIR/app.jar
            app.mainclass=com.example.MainKt
        """.trimIndent() + "\n"
        writeImage(image, cfg)
        val output = File(root, "prepared")
        prepareImage(image, output)

        // Point the system-Java candidate somewhere that cannot exist, so the missing-Java branch is reachable even
        // on a host with /usr/bin/java.
        val script = File(output, "bin/demo")
        script.writeText(systemJvmLauncherScript("demo", cfg, systemJavaPath = File(root, "missing-java").absolutePath))
        makeExecutable(script)

        val fakePath = File(root, "path").also { it.mkdirs() }
        val dirname = findExecutable("dirname")
        val readlink = findExecutable("readlink")
        Files.createSymbolicLink(File(fakePath, "dirname").toPath(), dirname.toPath())
        Files.createSymbolicLink(File(fakePath, "readlink").toPath(), readlink.toPath())

        val run = run(
            listOf("/bin/sh", script.absolutePath),
            env = mapOf(
                "JAVA_HOME" to null,
                "PATH" to fakePath.absolutePath,
                "APPDIR" to null,
                "BINDIR" to null,
            ),
        )

        assertTrue(run.exitCode != 0, run.stdout)
        assertTrue("demo: no Java runtime found" in run.stderr, run.stderr)
        assertTrue("Java 17 or newer" in run.stderr && "JAVA_HOME" in run.stderr, run.stderr)
        assertTrue("default-jre" !in run.stderr && "java17-runtime" !in run.stderr, run.stderr)
    }

    @Test
    fun `rejects a missing launcher config and an unsupported config shape`() {
        val root = tempDir()
        val image = File(root, "source")
        write(File(image, "bin/demo"), "old fake launcher binary\n")

        val missing = assertFailsWith<GradleException> {
            prepareImage(image, File(root, "output"))
        }
        assertTrue("lib/app/demo.cfg" in missing.message.orEmpty(), missing.message)

        val unsupported = assertFailsWith<GradleException> {
            systemJvmLauncherScript(
                "demo",
                """
                [Application]
                app.classpath=${'$'}APPDIR/app.jar
                """.trimIndent(),
            )
        }
        assertTrue("no app.mainclass or app.mainjar" in unsupported.message.orEmpty(), unsupported.message)
    }
}
