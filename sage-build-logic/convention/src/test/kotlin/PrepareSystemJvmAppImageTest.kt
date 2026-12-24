import net.sigmabeta.sage.plugins.desktop.PrepareSystemJvmAppImage
import net.sigmabeta.sage.plugins.desktop.systemJvmLauncherScript
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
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

    private fun prepareImage(image: File, output: File, launcher: String = "demo"): PrepareSystemJvmAppImage {
        val project = ProjectBuilder.builder().withProjectDir(tempDir()).build()
        val task = project.tasks.register("prepareSystemJvmAppImage", PrepareSystemJvmAppImage::class.java) {
            appImageDir.set(image)
            launcherName.set(launcher)
            outputDirectory.set(output)
        }.get()
        task.prepare()
        return task
    }

    private fun fakeJavaHome(root: File): File {
        val home = File(root, "java home")
        val java = File(home, "bin/java")
        write(File(home, "release"), "IMPLEMENTOR=\"demo\"\nJAVA_VERSION=\"25.0.5\"\n")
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

    /**
     * A fake Java at [home] that prints its own [version] when it runs an app, and says it is that version in its
     * `release` file or, without [releaseFile], only when asked with `-version`.
     */
    private fun fakeJava(home: File, version: String, releaseFile: Boolean = true): File {
        val java = File(home, "bin/java")
        val answer = if (releaseFile) {
            write(File(home, "release"), "IMPLEMENTOR=\"demo\"\nJAVA_VERSION=\"$version\"\nOS_NAME=\"Linux\"\n")
            "echo 'the release file already says the version' >&2; exit 1"
        } else {
            """printf 'Picked up JAVA_TOOL_OPTIONS: -Ddemo=1\nopenjdk version "$version" 2026-01-20\n' >&2; exit 0"""
        }
        write(
            java,
            """
            #!/bin/sh
            if [ "${'$'}1" = -version ]; then $answer; fi
            echo 'ran $version'
            """.trimIndent() + "\n",
        )
        makeExecutable(java)
        return java
    }

    /**
     * Runs the launcher where the only Javas are the given ones: [javaHome], [system] as `/usr/bin/java`, [onPath]
     * and the folders of [jvmDirectory] as `/usr/lib/jvm`.
     */
    private fun launch(root: File, javaHome: File? = null, system: File? = null, onPath: File? = null, jvmDirectory: File? = null): RunResult {
        val cfg = """
            [Application]
            app.classpath=${'$'}APPDIR/app.jar
            app.mainclass=com.example.MainKt
        """.trimIndent()
        val missing = File(root, "missing")
        val script = File(root, "app/bin/demo")
        write(script, systemJvmLauncherScript("demo", cfg, (system ?: missing).absolutePath, (jvmDirectory ?: missing).absolutePath))

        val path = File(root, "path dir").also { it.mkdirs() }
        listOf("dirname", "readlink").forEach { Files.createSymbolicLink(File(path, it).toPath(), findExecutable(it).toPath()) }
        if (onPath != null) Files.createSymbolicLink(File(path, "java").toPath(), onPath.toPath())
        return run(
            listOf("/bin/sh", script.absolutePath),
            env = mapOf("JAVA_HOME" to javaHome?.absolutePath, "PATH" to path.absolutePath, "APPDIR" to null, "BINDIR" to null),
        )
    }

    private fun assertRan(version: String, run: RunResult) {
        assertEquals(0, run.exitCode, run.stderr)
        assertEquals(listOf("ran $version"), run.outputLines(), run.stderr)
        assertEquals("", run.stderr)
    }

    private fun assertNoJava(run: RunResult) {
        assertEquals(1, run.exitCode, run.stdout)
        assertEquals("demo: no Java runtime found; install Java 25 or newer or set JAVA_HOME.\n", run.stderr)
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

        val outputDirectory = File(root, "prepared image's")
        write(File(outputDirectory, "stale.txt"), "stale\n")
        write(File(outputDirectory, "old name/stale.txt"), "stale\n")
        prepareImage(image, outputDirectory)

        assertEquals(listOf("demo"), outputDirectory.list().orEmpty().toList())
        val output = File(outputDirectory, "demo")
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
        prepareImage(image, File(root, "prepared"))
        val output = File(root, "prepared/demo")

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

    @Test
    fun `the launcher takes the first new enough Java of JAVA_HOME, the system's and PATH`() {
        fun root() = tempDir()

        root().let { assertRan("25.0.5", launch(it, javaHome = home(fakeJava(File(it, "a b"), "25.0.5")), system = fakeJava(File(it, "s"), "26"))) }
        root().let { assertRan("26-ea", launch(it, javaHome = home(fakeJava(File(it, "h"), "26-ea")))) }
        root().let { assertRan("25", launch(it, javaHome = home(fakeJava(File(it, "h"), "21.0.9")), system = fakeJava(File(it, "s"), "25"))) }
        root().let {
            val old = fakeJava(File(it, "h"), "1.8.0_472")
            assertRan("26.0.1", launch(it, javaHome = home(old), system = old, onPath = fakeJava(File(it, "p's"), "26.0.1")))
        }
    }

    @Test
    fun `the launcher falls back to the distribution's Java folders`() {
        listOf(
            listOf("java-1.21.0-openjdk-amd64", "java-21-openjdk-amd64", "java-25-openjdk-amd64"),
            listOf("java-21-openjdk", "java-25-openjdk"),
            listOf("java 21 \"old\"", "java 25's \$HOME"),
        ).forEach { folders ->
            val root = tempDir()
            val jvm = File(root, "usr lib/jvm's")
            folders.dropLast(1).forEach { fakeJava(File(jvm, it), "21.0.9") }
            fakeJava(File(jvm, folders.last()), "25.0.5")
            // A folder a removed package left behind, as Fedora's do.
            File(jvm, "java-17-openjdk").mkdirs()

            val old = File(jvm, "${folders.first()}/bin/java")
            assertRan("25.0.5", launch(root, javaHome = home(old), system = old, onPath = old, jvmDirectory = jvm))
        }
    }

    @Test
    fun `the launcher asks a Java without a release file for its version`() {
        val root = tempDir()
        val old = fakeJava(File(root, "old"), "21.0.9", releaseFile = false)
        val broken = File(root, "broken/bin/java").also {
            write(it, "#!/bin/sh\necho 'version \"99\"'\nexit 1\n")
            makeExecutable(it)
        }
        val new = fakeJava(File(root, "new"), "25.0.5", releaseFile = false)

        assertRan("25.0.5", launch(root, javaHome = home(old), system = broken, onPath = new))
    }

    @Test
    fun `the launcher stops with its message when every Java is too old, or there is none`() {
        val root = tempDir()
        val jvm = File(root, "jvm")
        val old = fakeJava(File(jvm, "java-21-openjdk-amd64"), "21.0.9")
        assertNoJava(launch(root, javaHome = home(old), system = old, onPath = old, jvmDirectory = jvm))

        assertNoJava(launch(tempDir()))
        val empty = tempDir()
        assertNoJava(launch(empty, javaHome = File(empty, "gone"), jvmDirectory = File(empty, "jvm").also { it.mkdirs() }))
    }

    private fun home(java: File): File = java.parentFile.parentFile
}
