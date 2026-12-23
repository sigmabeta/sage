import net.sigmabeta.sage.plugins.desktop.GenerateDesktopBuildInfo
import net.sigmabeta.sage.plugins.desktop.PackageOs
import net.sigmabeta.sage.plugins.desktop.PrepareSystemJvmAppImage
import net.sigmabeta.sage.plugins.desktop.PrepareSystemJvmJpackage
import net.sigmabeta.sage.plugins.desktop.explicitPackageBuildVersion
import net.sigmabeta.sage.plugins.desktop.explicitPackageVersion
import net.sigmabeta.sage.plugins.desktop.hostPackageOs
import net.sigmabeta.sage.plugins.desktop.runtimeImageModules
import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.releaseAppVersion
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.tasks.JavaExec
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.compose.ComposeExtension
import org.jetbrains.compose.desktop.DesktopExtension
import org.jetbrains.compose.desktop.application.dsl.JvmApplication
import org.jetbrains.compose.desktop.application.dsl.JvmApplicationDistributions
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJLinkTask
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SageDesktopAppPluginTest {
    private fun tempDir(): File = Files.createTempDirectory("desktop-app").toFile().also { it.deleteOnExit() }

    private fun git(dir: File, vararg args: String) {
        val process = ProcessBuilder(listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false") + args)
            .directory(dir)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.toList()} failed: $output" }
    }

    /** A throwaway repository whose HEAD is tagged [tag], built as a release (`sage.versioning.release=true`). */
    private fun taggedRepository(tag: String): File = tempDir().also { dir ->
        git(dir, "init", "-q")
        File(dir, "gradle.properties").writeText("sage.versioning.release=true\n")
        commit(dir, "first")
        git(dir, "tag", tag)
    }

    private fun commit(dir: File, message: String) {
        File(dir, "file.txt").appendText(message)
        git(dir, "add", "file.txt")
        git(dir, "commit", "-q", "-m", message)
    }

    private fun desktopApp(dir: File = tempDir(), vararg plugins: String): Project =
        ProjectBuilder.builder().withProjectDir(dir).withName("app").build().also { project ->
            plugins.forEach { project.pluginManager.apply(it) }
            project.pluginManager.apply("sage.desktop.app")
            project.extensions.getByType(SageDesktopAppExtension::class.java).buildInfoPackage.set("com.example.desktop")
        }

    /**
     * A Compose desktop application in [dir], configured by [sageDesktopApp], [application] and [distributions], with
     * its afterEvaluate run.
     */
    private fun packagedApp(
        dir: File,
        sageDesktopApp: SageDesktopAppExtension.() -> Unit = {},
        application: JvmApplication.() -> Unit = {},
        distributions: JvmApplicationDistributions.() -> Unit = {},
    ): Project =
        desktopApp(dir, "org.jetbrains.kotlin.jvm", "org.jetbrains.kotlin.plugin.compose", "org.jetbrains.compose").also { project ->
            sageDesktopApp(project.extensions.getByType(SageDesktopAppExtension::class.java))
            project.extensions.getByType(ComposeExtension::class.java).extensions.getByType(DesktopExtension::class.java).application {
                mainClass = "com.example.desktop.MainKt"
                application(this)
                nativeDistributions {
                    targetFormats(TargetFormat.Deb, TargetFormat.Rpm, TargetFormat.Dmg, TargetFormat.Msi)
                    distributions()
                }
            }
            (project as ProjectInternal).evaluate()
        }

    private fun Project.jpackage(name: String): AbstractJPackageTask = tasks.getByName(name) as AbstractJPackageTask

    private fun assertOption(args: List<String>, name: String, value: String) {
        val index = args.indexOf(name)
        assertTrue(index >= 0, "missing $name in $args")
        assertEquals(value, args.getOrNull(index + 1), "the value after $name in $args")
    }

    /**
     * Whether Compose, by its own reading of the host, configures the macOS-only task settings, such as the build
     * version. It registers every format's tasks on every host, but sets those only on macOS.
     */
    private val composeOnMac: Boolean = composeCurrentOs() == "MacOS"

    /** Compose's own `currentOS` (`Linux`, `Windows` or `MacOS`), which is internal to it, so read reflectively. */
    private fun composeCurrentOs(): String =
        (Class.forName("org.jetbrains.compose.internal.utils.OsUtilsKt").getMethod("getCurrentOS").invoke(null) as Enum<*>).name

    @Test
    fun `the plugin applies the versioning plugin and sets the build info defaults`() {
        val project = desktopApp()

        assertTrue(project.pluginManager.hasPlugin("sage.app.versioning"))
        assertTrue(project.tasks.names.contains("printAppVersion"))
        val app = project.extensions.getByType(SageDesktopAppExtension::class.java)
        assertEquals("SAGE_DESKTOP_BUILD", app.overrideEnvironmentPrefix.get())
        assertEquals("sage.desktop.build", app.overridePropertyPrefix.get())
        assertEquals("0.0.0-dev", app.fallbackVersionName.get())
        assertEquals(1, app.fallbackVersionCode.get())
        assertEquals("unknown", app.fallbackBranch.get())
        assertEquals("unknown", app.fallbackCommit.get())
        assertEquals("openjdk-25-jre | java-runtime (>= 25)", app.linuxDebDepends.get())
        assertEquals("(java >= 1:25 or java-25-openjdk)", app.linuxRpmRequires.get())
    }

    @Test
    fun `Linux deb and rpm packages use one shared prepared system-JVM app image`() {
        val project = packagedApp(tempDir()) { packageName = "demo" }
        val create = project.jpackage("createDistributable")
        val deb = project.jpackage("packageDeb")
        val rpm = project.jpackage("packageRpm")
        val dmg = project.jpackage("packageDmg")
        val msi = project.jpackage("packageMsi")

        assertFalse(create.appImage.isPresent)
        if (hostPackageOs() == PackageOs.Linux) {
            assertFalse(dmg.appImage.isPresent)
            assertFalse(msi.appImage.isPresent)
            assertTrue("prepareSystemJvmAppImage" in project.tasks.names)
            assertTrue("prepareSystemJvmJpackage" in project.tasks.names)
            val prepare = project.tasks.getByName("prepareSystemJvmAppImage") as PrepareSystemJvmAppImage
            val wrapper = project.tasks.getByName("prepareSystemJvmJpackage") as PrepareSystemJvmJpackage
            assertEquals(File(create.destinationDir.get().asFile, "demo"), prepare.appImageDir.get().asFile)
            assertEquals("demo", prepare.launcherName.get())
            assertEquals("demo", wrapper.launcherName.get())
            assertEquals(create.iconFile.get().asFile, wrapper.iconFile.get().asFile)
            assertTrue(
                create in wrapper.taskDependencies.getDependencies(wrapper),
                "wrapper depends on ${wrapper.taskDependencies.getDependencies(wrapper)}",
            )
            assertEquals(prepare.outputDirectory.get().asFile, deb.appImage.get().asFile)
            assertEquals(prepare.outputDirectory.get().asFile, rpm.appImage.get().asFile)
            val wrapperDir = wrapper.wrapperDirectory.get().asFile.absolutePath
            listOf(deb, rpm).forEach { packageTask ->
                assertEquals(wrapperDir, packageTask.javaHome.get())
                assertTrue("--linux-shortcut" in packageTask.freeArgs.get(), packageTask.freeArgs.get().toString())
                assertFalse("--resource-dir" in packageTask.freeArgs.get(), packageTask.freeArgs.get().toString())
                assertFalse("--icon" in packageTask.freeArgs.get(), packageTask.freeArgs.get().toString())
            }
            assertOption(deb.freeArgs.get(), "--linux-package-deps", "\"openjdk-25-jre | java-runtime (>= 25)\"")
            assertOption(rpm.freeArgs.get(), "--linux-package-deps", "\"(java >= 1:25 or java-25-openjdk)\"")
            val composeTmp = File(project.layout.buildDirectory.get().asFile, "compose/tmp")
            assertFalse(prepare.outputDirectory.get().asFile.path.startsWith(composeTmp.path))
            assertFalse(wrapper.wrapperDirectory.get().asFile.path.startsWith(composeTmp.path))
        } else {
            assertFalse("prepareSystemJvmAppImage" in project.tasks.names)
            assertFalse("prepareSystemJvmJpackage" in project.tasks.names)
            // Compose itself sets appImage to createDistributable on macOS; elsewhere it leaves it unset. SAGE
            // must not change either.
            if (hostPackageOs() == PackageOs.MacOs) {
                assertEquals(create.destinationDir.get().asFile, deb.appImage.get().asFile)
                assertEquals(create.destinationDir.get().asFile, rpm.appImage.get().asFile)
            } else {
                assertFalse(deb.appImage.isPresent)
                assertFalse(rpm.appImage.isPresent)
            }
            assertEquals(emptyList(), deb.freeArgs.orNull.orEmpty())
            assertEquals(emptyList(), rpm.freeArgs.orNull.orEmpty())
        }
    }

    @Test
    fun `the default and release system-JVM app images use sibling output directories`() {
        if (hostPackageOs() != PackageOs.Linux) return
        val project = packagedApp(tempDir()) { packageName = "demo" }

        val defaultImage = project.tasks.getByName("prepareSystemJvmAppImage") as PrepareSystemJvmAppImage
        val releaseImage = project.tasks.getByName("prepareSystemJvmAppImageRelease") as PrepareSystemJvmAppImage
        val defaultWrapper = project.tasks.getByName("prepareSystemJvmJpackage") as PrepareSystemJvmJpackage
        val releaseWrapper = project.tasks.getByName("prepareSystemJvmJpackageRelease") as PrepareSystemJvmJpackage
        assertTrue(
            project.jpackage("createDistributable") in defaultWrapper.taskDependencies.getDependencies(defaultWrapper),
            "default wrapper depends on ${defaultWrapper.taskDependencies.getDependencies(defaultWrapper)}",
        )
        assertTrue(
            project.jpackage("createReleaseDistributable") in releaseWrapper.taskDependencies.getDependencies(releaseWrapper),
            "release wrapper depends on ${releaseWrapper.taskDependencies.getDependencies(releaseWrapper)}",
        )
        val dirs = listOf(
            "default output" to defaultImage.outputDirectory.get().asFile.canonicalFile,
            "release output" to releaseImage.outputDirectory.get().asFile.canonicalFile,
            "default wrapper" to defaultWrapper.wrapperDirectory.get().asFile.canonicalFile,
            "release wrapper" to releaseWrapper.wrapperDirectory.get().asFile.canonicalFile,
        )

        assertEquals(dirs.size, dirs.map { it.second }.toSet().size, dirs.toString())
        dirs.forEachIndexed { index, (name, path) ->
            dirs.forEachIndexed { otherIndex, (otherName, otherPath) ->
                if (index != otherIndex) {
                    assertFalse(
                        path.toPath().startsWith(otherPath.toPath()),
                        "$name $path is inside $otherName $otherPath",
                    )
                }
            }
        }
    }

    @Test
    fun `Linux package dependencies and desktop integration follow the extension and the linux icon`() {
        val icon = File(tempDir(), "icon.png")
        val project = packagedApp(
            tempDir(),
            sageDesktopApp = {
                linuxDebDepends.set("openjdk-26-jre")
                linuxRpmRequires.set("java-26-openjdk")
            },
        ) {
            packageName = "demo"
            linux.iconFile.set(icon)
        }
        val deb = project.jpackage("packageDeb")
        val rpm = project.jpackage("packageRpm")

        if (hostPackageOs() == PackageOs.Linux) {
            val wrapper = project.tasks.getByName("prepareSystemJvmJpackage") as PrepareSystemJvmJpackage
            assertEquals(icon, wrapper.iconFile.get().asFile)
            val wrapperDir = wrapper.wrapperDirectory.get().asFile.absolutePath
            assertEquals(wrapperDir, deb.javaHome.get())
            assertEquals(wrapperDir, rpm.javaHome.get())
            assertOption(deb.freeArgs.get(), "--linux-package-deps", "\"openjdk-26-jre\"")
            assertTrue("--linux-shortcut" in deb.freeArgs.get(), deb.freeArgs.get().toString())
            assertFalse("--resource-dir" in deb.freeArgs.get(), deb.freeArgs.get().toString())
            assertFalse("--icon" in deb.freeArgs.get(), deb.freeArgs.get().toString())
            assertOption(rpm.freeArgs.get(), "--linux-package-deps", "\"java-26-openjdk\"")
            assertTrue("--linux-shortcut" in rpm.freeArgs.get(), rpm.freeArgs.get().toString())
            assertFalse("--resource-dir" in rpm.freeArgs.get(), rpm.freeArgs.get().toString())
            assertFalse("--icon" in rpm.freeArgs.get(), rpm.freeArgs.get().toString())
        } else {
            assertEquals(emptyList(), deb.freeArgs.orNull.orEmpty())
            assertEquals(emptyList(), rpm.freeArgs.orNull.orEmpty())
        }
    }

    @Test
    fun `blank Linux package dependencies omit the jpackage dependency flags`() {
        val project = packagedApp(
            tempDir(),
            sageDesktopApp = {
                linuxDebDepends.set("  ")
                linuxRpmRequires.set("")
            },
        ) { packageName = "demo" }
        val deb = project.jpackage("packageDeb")
        val rpm = project.jpackage("packageRpm")

        if (hostPackageOs() == PackageOs.Linux) {
            val wrapper = project.tasks.getByName("prepareSystemJvmJpackage") as PrepareSystemJvmJpackage
            val wrapperDir = wrapper.wrapperDirectory.get().asFile.absolutePath
            listOf(deb, rpm).forEach { packageTask ->
                assertEquals(wrapperDir, packageTask.javaHome.get())
                assertFalse("--linux-package-deps" in packageTask.freeArgs.get(), packageTask.freeArgs.get().toString())
                assertTrue("--linux-shortcut" in packageTask.freeArgs.get(), packageTask.freeArgs.get().toString())
                assertFalse("--resource-dir" in packageTask.freeArgs.get(), packageTask.freeArgs.get().toString())
                assertFalse("--icon" in packageTask.freeArgs.get(), packageTask.freeArgs.get().toString())
            }
        }
    }

    private fun Project.jlink(): AbstractJLinkTask = tasks.getByName("createRuntimeImage") as AbstractJLinkTask

    @Test
    fun `the runtime image gets every module of a listing but the image tools and incubators`() {
        val listing = "java.base@25.0.5.1\njava.desktop@25.0.5.1\r\njdk.incubator.vector@25.0.5.1\njdk.jlink@25.0.5.1\n" +
            "jdk.jpackage@25.0.5.1\njdk.unsupported\n\n"

        assertEquals(listOf("java.base", "java.desktop", "jdk.unsupported"), runtimeImageModules(listing))
    }

    @Test
    fun `the runtime image holds the building JDK's modules by default and with includeAllModules`() {
        listOf<JvmApplicationDistributions.() -> Unit>(
            {},
            { includeAllModules = true },
            {
                includeAllModules = true
                modules("java.sql")
            },
        ).forEach { distributions ->
            val jlink = packagedApp(tempDir(), distributions = distributions).jlink()

            assertFalse(jlink.includeAllModules.get())
            val modules = jlink.modules.get()
            assertTrue(modules.containsAll(listOf("java.base", "java.desktop", "java.sql", "java.naming", "jdk.unsupported")), modules.toString())
            assertTrue(modules.none { it == "jdk.jlink" || it == "jdk.jpackage" || it.startsWith("jdk.incubator.") }, modules.toString())
        }
    }

    @Test
    fun `an app that lists modules gets those, as Compose adds them up`() {
        val added = packagedApp(tempDir()) { modules("java.sql") }.jlink()
        assertFalse(added.includeAllModules.get())
        assertEquals(listOf("java.base", "java.desktop", "java.logging", "jdk.crypto.ec", "java.sql"), added.modules.get())

        val replaced = packagedApp(tempDir()) { modules = arrayListOf("java.base", "java.desktop") }.jlink()
        assertEquals(listOf("java.base", "java.desktop"), replaced.modules.get())
    }

    @Test
    fun `the app's own run and its packaged launchers allow native access, once`() {
        val option = "--enable-native-access=ALL-UNNAMED"
        fun Project.assertAllowsNativeAccess(expected: List<String>) {
            listOf("createDistributable", "createReleaseDistributable").forEach { name ->
                assertEquals(expected, jpackage(name).launcherJvmArgs.get().filter { "native-access" in it }, name)
            }
            assertEquals(expected, (tasks.getByName("run") as JavaExec).jvmArgs.orEmpty().filter { "native-access" in it })
        }

        packagedApp(tempDir()).assertAllowsNativeAccess(listOf(option))
        packagedApp(tempDir(), application = { jvmArgs(option) }).assertAllowsNativeAccess(listOf(option))
        packagedApp(tempDir(), application = { jvmArgs("--enable-native-access=demo") })
            .assertAllowsNativeAccess(listOf("--enable-native-access=demo", option))
        packagedApp(tempDir(), application = { jvmArgs("--enable-native-access=demo,ALL-UNNAMED") })
            .assertAllowsNativeAccess(listOf("--enable-native-access=demo,ALL-UNNAMED"))
    }

    @Test
    fun `Compose without a desktop application gets none from the plugin`() {
        val project = desktopApp(tempDir(), "org.jetbrains.kotlin.jvm", "org.jetbrains.kotlin.plugin.compose", "org.jetbrains.compose")
        (project as ProjectInternal).evaluate()

        assertTrue(project.tasks.withType(AbstractJPackageTask::class.java).isEmpty())
    }

    @Test
    fun `the build info task is wired to the extension and generates into the JVM main source set`() {
        val project = desktopApp(tempDir(), "org.jetbrains.kotlin.jvm")

        val task = project.tasks.getByName("generateDesktopBuildInfo") as GenerateDesktopBuildInfo
        assertEquals("com.example.desktop", task.packageName.get())
        assertEquals(":generateDesktopBuildInfo", task.taskPath.get())
        val output = File(project.layout.buildDirectory.get().asFile, "generated/desktopBuildInfo")
        assertEquals(output, task.outputDirectory.get().asFile)
        val main = project.extensions.getByType(KotlinJvmProjectExtension::class.java).sourceSets.getByName("main")
        assertTrue(output in main.kotlin.srcDirs, main.kotlin.srcDirs.toString())
    }

    @Test
    fun `a multiplatform desktop app gets the build info in jvmMain`() {
        val project = desktopApp(tempDir(), "org.jetbrains.kotlin.multiplatform")
        val kotlin = project.extensions.getByType(org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension::class.java)

        kotlin.jvm()

        val output = File(project.layout.buildDirectory.get().asFile, "generated/desktopBuildInfo")
        assertTrue(output in kotlin.sourceSets.getByName("jvmMain").kotlin.srcDirs)
    }

    @Test
    fun `in a release the build info task writes DesktopBuildInfo from the tag, with platform digit 2`() {
        val dir = taggedRepository("1.2.0")
        val task = desktopApp(dir).tasks.getByName("generateDesktopBuildInfo") as GenerateDesktopBuildInfo

        task.generate()

        val generated = File(task.outputDirectory.get().asFile, "com/example/desktop/DesktopBuildInfo.kt").readText()
        assertTrue("package com.example.desktop\n" in generated, generated)
        assertTrue("internal object DesktopBuildInfo {" in generated, generated)
        assertTrue("    val VERSION_NAME: String = \"1.2.0\"\n" in generated, generated)
        val code = releaseAppVersion("1.2.0-0-g0000000", AppPlatform.Desktop, System::getenv).code
        assertEquals(2, code / 10 % 10, "the desktop platform digit")
        assertTrue("    val VERSION_CODE: Int = $code\n" in generated, generated)
        assertFalse("const val" in generated, generated)
    }

    @Test
    fun `a dev build's info states the dev version and a nightly's its date, without a tag or git`() {
        fun generated(gradleProperties: String): String {
            val dir = tempDir().also { File(it, "gradle.properties").writeText(gradleProperties) }
            val task = desktopApp(dir).tasks.getByName("generateDesktopBuildInfo") as GenerateDesktopBuildInfo
            task.generate()
            return File(task.outputDirectory.get().asFile, "com/example/desktop/DesktopBuildInfo.kt").readText()
        }

        val dev = generated("")
        assertTrue("    val VERSION_NAME: String = \"0.0.0-dev\"\n" in dev && "    val VERSION_CODE: Int = 1\n" in dev, dev)
        val nightly = generated("sage.versioning.nightly=260105\n")
        assertTrue("    val VERSION_NAME: String = \"260105\"\n" in nightly && "    val VERSION_CODE: Int = 2601052\n" in nightly, nightly)
    }

    @Test
    fun `a nightly packages as YY M D and says it is a nightly, a dev build as 1 0 0`() {
        val nightlyDir = tempDir().also { File(it, "gradle.properties").writeText("sage.versioning.nightly=260105\n") }
        val nightly = packagedApp(nightlyDir)
        assertEquals("26.1.5", nightly.jpackage("packageDeb").packageVersion.get())
        assertTrue(nightly.extensions.getByType(SageAppVersionExtension::class.java).nightly.get())

        val dev = packagedApp(tempDir())
        assertEquals("1.0.0", dev.jpackage("createDistributable").packageVersion.get())
        assertFalse(dev.extensions.getByType(SageAppVersionExtension::class.java).nightly.get())
    }

    @Test
    fun `a module without Compose gets no packaging tasks`() {
        val project = desktopApp(tempDir(), "org.jetbrains.kotlin.jvm")
        (project as ProjectInternal).evaluate()

        assertTrue(project.tasks.withType(AbstractJPackageTask::class.java).isEmpty())
    }

    @Test
    fun `without a version in the DSL every jpackage task is versioned from the desktop version, read when asked`() {
        val dir = taggedRepository("2.3.0-beta01")
        val project = packagedApp(dir)
        val deb = project.jpackage("packageDeb")

        commit(dir, "second")
        git(dir, "tag", "2.4.0")

        // Read after the new tag: the value comes from git when a task asks, not from when the build configured.
        assertEquals("2.4.0", deb.packageVersion.get())
        assertEquals("2.4.0", project.jpackage("packageMsi").packageVersion.get())
        assertEquals("2.4.0", project.jpackage("packageDmg").packageVersion.get())
        if (composeOnMac) {
            assertEquals("2.4.0", project.jpackage("packageDmg").packageBuildVersion.get())
            assertEquals("2.4.0", project.jpackage("packageDeb").packageBuildVersion.get())
        } else {
            // Compose leaves the macOS build version unset off macOS, and so does SAGE.
            assertFalse(project.jpackage("packageDmg").packageBuildVersion.isPresent)
            assertFalse(project.jpackage("packageDeb").packageBuildVersion.isPresent)
        }
        assertEquals("2.4.0", project.jpackage("createDistributable").packageVersion.get())
    }

    @Test
    fun `a version set in the DSL wins over the desktop version`() {
        val project = packagedApp(taggedRepository("2.3.0")) {
            packageVersion = "9.8.7"
        }

        listOf("packageDeb", "packageRpm", "packageDmg", "packageMsi", "createDistributable").forEach {
            assertEquals("9.8.7", project.jpackage(it).packageVersion.get(), it)
        }
    }

    @Test
    fun `a version set for one format or OS wins for that format only`() {
        val project = packagedApp(taggedRepository("2.3.0")) {
            linux.debPackageVersion = "4.0.0"
            windows.packageVersion = "5.0.0"
            macOS.dmgPackageBuildVersion = "77"
        }

        assertEquals("4.0.0", project.jpackage("packageDeb").packageVersion.get())
        assertEquals("2.3.0", project.jpackage("packageRpm").packageVersion.get())
        assertEquals("5.0.0", project.jpackage("packageMsi").packageVersion.get())
        assertEquals("2.3.0", project.jpackage("packageDmg").packageVersion.get())
        if (composeOnMac) {
            assertEquals("77", project.jpackage("packageDmg").packageBuildVersion.get())
        } else {
            // Compose doesn't apply macOS settings off macOS, and SAGE must not fill the gap with its own value.
            assertFalse(project.jpackage("packageDmg").packageBuildVersion.isPresent)
        }
    }

    @Test
    fun `the explicit version follows Compose's order, ignoring project version`() {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("org.jetbrains.compose")
        project.version = "3.0.0"
        val distributions = project.extensions.getByType(ComposeExtension::class.java)
            .extensions.getByType(DesktopExtension::class.java).application.nativeDistributions

        assertNull(explicitPackageVersion(distributions, TargetFormat.Deb, PackageOs.Linux))
        distributions.packageVersion = "1.0.1"
        assertEquals("1.0.1", explicitPackageVersion(distributions, TargetFormat.AppImage, PackageOs.Linux))
        distributions.linux.packageVersion = "1.0.2"
        assertEquals("1.0.2", explicitPackageVersion(distributions, TargetFormat.Rpm, PackageOs.MacOs))
        assertEquals("1.0.2", explicitPackageVersion(distributions, TargetFormat.AppImage, PackageOs.Linux))
        assertEquals("1.0.1", explicitPackageVersion(distributions, TargetFormat.AppImage, PackageOs.Windows))
        distributions.linux.rpmPackageVersion = "1.0.3"
        assertEquals("1.0.3", explicitPackageVersion(distributions, TargetFormat.Rpm, PackageOs.Linux))

        assertNull(explicitPackageBuildVersion(distributions, TargetFormat.Dmg, PackageOs.Linux))
        distributions.macOS.packageBuildVersion = "8"
        assertEquals("8", explicitPackageBuildVersion(distributions, TargetFormat.Pkg, PackageOs.Linux))
        assertNull(explicitPackageBuildVersion(distributions, TargetFormat.Msi, PackageOs.MacOs))
        assertEquals("8", explicitPackageBuildVersion(distributions, TargetFormat.AppImage, PackageOs.MacOs))
    }

    @Test
    fun `the host OS is read from the os name as Compose reads it`() {
        assertEquals(PackageOs.MacOs, hostPackageOs("Mac OS X"))
        assertEquals(PackageOs.MacOs, hostPackageOs("mac os x"))
        assertEquals(PackageOs.Windows, hostPackageOs("Windows 11"))
        assertEquals(PackageOs.Linux, hostPackageOs("Linux"))
        val compose = when (val os = composeCurrentOs()) {
            "Linux" -> PackageOs.Linux
            "Windows" -> PackageOs.Windows
            "MacOS" -> PackageOs.MacOs
            else -> error("Compose reads the host as $os")
        }
        assertEquals(compose, hostPackageOs(), "SAGE and Compose must agree on this host")
    }
}
