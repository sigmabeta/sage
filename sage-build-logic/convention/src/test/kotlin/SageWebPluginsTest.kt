import net.sigmabeta.sage.plugins.web.GenerateWebBuildInfo
import net.sigmabeta.sage.plugins.web.SageWebBundle
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.tasks.Copy
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SageWebPluginsTest {
    private class Builds(val root: Project, val js: Project, val server: Project)

    private fun builds(
        jsApplied: Boolean = true,
        taskNames: List<String> = emptyList(),
        projectProperties: Map<String, String> = emptyMap(),
        configureServer: SageServerWebExtension.() -> Unit = {},
    ): Builds {
        val dir = Files.createTempDirectory("web-plugins").toFile().also { it.deleteOnExit() }
        File(dir, "gradle.properties").writeText(projectProperties.entries.joinToString("\n") { "${it.key}=${it.value}" })
        val root = ProjectBuilder.builder().withProjectDir(dir).withName("app").build()
        root.gradle.startParameter.setTaskNames(taskNames)
        val apps = ProjectBuilder.builder().withParent(root).withName("apps").withProjectDir(File(dir, "apps")).build()
        val js = ProjectBuilder.builder().withParent(apps).withName("js").withProjectDir(File(dir, "apps/js")).build()
        val server = ProjectBuilder.builder().withParent(apps).withName("server").withProjectDir(File(dir, "apps/server")).build()
        if (jsApplied) {
            js.pluginManager.apply("sage.js.app")
            js.extensions.getByType(SageJsAppExtension::class.java).apply {
                outputFileName.set("app.js")
                buildInfoPackage.set("com.example.js")
            }
        }
        server.pluginManager.apply("java")
        server.pluginManager.apply("application")
        server.pluginManager.apply("sage.server.web")
        server.extensions.getByType(SageServerWebExtension::class.java).apply {
            jsEnabled.set(jsApplied)
            configureServer()
        }
        return Builds(root, js, server)
    }

    private fun Project.taskNamed(name: String): Task = tasks.getByName(name)

    private fun Task.dependencyPaths(): Set<String> = taskDependencies.getDependencies(this).map { it.path }.toSet()

    private fun Task.runFirstActions() {
        actions.first().execute(this)
    }

    // sage.js.app

    @Test
    fun `the browser app exposes each bundle as a consumable variant built by its distribution task`() {
        val js = builds().js

        listOf(SageWebBundle.PRODUCTION, SageWebBundle.DEVELOPMENT).forEach { flavour ->
            val elements = js.configurations.getByName(SageWebBundle.elementsName(flavour))
            assertTrue(elements.isCanBeConsumed)
            assertFalse(elements.isCanBeResolved)
            assertEquals(flavour, elements.attributes.getAttribute(SageWebBundle.FLAVOUR))
            val artifact = assertNotNull(elements.allArtifacts.singleOrNull())
            assertEquals(File(js.layout.buildDirectory.get().asFile, SageWebBundle.distributionDirectory(flavour)), artifact.file)
            assertEquals(setOf(SageWebBundle.distributionTask(flavour)), artifact.buildDependencies.getDependencies(null).map { it.name }.toSet())
        }
    }

    @Test
    fun `the bundle's names and directories are the ones the apps have always used`() {
        assertEquals("jsBrowserDistribution", SageWebBundle.distributionTask(SageWebBundle.PRODUCTION))
        assertEquals("jsBrowserDevelopmentExecutableDistribution", SageWebBundle.distributionTask(SageWebBundle.DEVELOPMENT))
        assertEquals("dist/js/productionExecutable", SageWebBundle.distributionDirectory(SageWebBundle.PRODUCTION))
        assertEquals("dist/js/developmentExecutable", SageWebBundle.distributionDirectory(SageWebBundle.DEVELOPMENT))
    }

    @Test
    fun `the build info task is wired to the extension and generates into the jsMain source set`() {
        val js = builds().js

        val task = js.tasks.getByName("generateWebBuildInfo") as GenerateWebBuildInfo
        assertEquals("com.example.js", task.packageName.get())
        assertEquals(":apps:js:generateWebBuildInfo", task.taskPath.get())
        assertEquals(File(js.layout.buildDirectory.get().asFile, "generated/webBuildInfo"), task.outputDirectory.get().asFile)
        assertEquals("0.0.0-web", task.fallbackVersionName.get())
        assertEquals(0, task.fallbackVersionCode.get())
        assertEquals("unknown", task.fallbackBranch.get())
        assertEquals("unknown", task.fallbackCommit.get())
    }

    @Test
    fun `the build info task writes the generated file`() {
        val js = builds().js
        val task = js.tasks.getByName("generateWebBuildInfo") as GenerateWebBuildInfo
        task.repositoryRoot.set(Files.createTempDirectory("no-git").toFile())

        task.generate()

        val generated = File(task.outputDirectory.get().asFile, "com/example/js/WebBuildInfo.kt").readText()
        assertTrue("package com.example.js\n" in generated, generated)
        assertTrue("/** Generated by :apps:js:generateWebBuildInfo — do not edit. */" in generated, generated)
        assertTrue("const val VERSION_NAME: String = \"0.0.0-web\"" in generated, generated)
        assertTrue("val BUILD_TIME_MS: Long? = null" in generated, generated)
    }

    @Test
    fun `build info overrides come from the environment or properties named by the prefixes`() {
        val js = builds().js
        js.extensions.getByType(SageJsAppExtension::class.java).apply {
            overrideEnvironmentPrefix.set("ZZ_NO_SUCH_ENV_BUILD")
            overridePropertyPrefix.set("zz.no.such.build")
        }
        val task = js.tasks.getByName("generateWebBuildInfo") as GenerateWebBuildInfo

        // Nothing is set in this JVM under those names, so every override is absent.
        assertFalse(task.versionNameOverride.isPresent)
        assertFalse(task.timeMsOverride.isPresent)
    }

    @Test
    fun `the browser app uses the system Node instead of downloading one`() {
        val js = builds().js

        assertFalse(js.extensions.getByType(NodeJsEnvSpec::class.java).download.get())
    }

    // sage.kmp.js

    private fun kmpJsLibrary(projectProperties: Map<String, String>): Project {
        val dir = Files.createTempDirectory("kmp-js").toFile().also { it.deleteOnExit() }
        File(dir, "gradle.properties").writeText(projectProperties.entries.joinToString("\n") { "${it.key}=${it.value}" })
        val root = ProjectBuilder.builder().withProjectDir(dir).withName("app").build()
        val library = ProjectBuilder.builder().withParent(root).withName("library").withProjectDir(File(dir, "library")).build()
        library.pluginManager.apply("org.jetbrains.kotlin.multiplatform")
        library.pluginManager.apply("sage.kmp.js")
        return library
    }

    @Test
    fun `with sage js set, a JS library uses the system Node instead of downloading one`() {
        val library = kmpJsLibrary(mapOf("sage.js" to "true"))

        assertFalse(library.extensions.getByType(NodeJsEnvSpec::class.java).download.get())
    }

    @Test
    fun `without sage js, a JS library gets no Kotlin JS environment`() {
        val library = kmpJsLibrary(emptyMap())

        assertNull(library.extensions.findByType(NodeJsEnvSpec::class.java))
    }

    // sage.server.web

    @Test
    fun `the shippable distributions depend on the production bundle copy, which resolves the app's production variant`() {
        val server = builds().server

        val install = server.taskNamed("installProductionJsBundle")
        listOf("installDist", "distZip", "distTar").forEach {
            assertTrue(install.path in server.taskNamed(it).dependencyPaths(), it)
        }
        assertEquals(setOf(":apps:js:jsBrowserDistribution"), install.dependencyPaths())
        assertEquals(File(server.layout.buildDirectory.get().asFile, "generated/static/static"), (install as Copy).destinationDir)
    }

    @Test
    fun `processResources includes the copy, runs after the production copy and reads generated static`() {
        val server = builds().server
        val processResources = server.taskNamed("processResources")

        assertTrue(":apps:server:copyJsBundle" in processResources.dependencyPaths())
        assertTrue(server.taskNamed("installProductionJsBundle") in processResources.mustRunAfter.getDependencies(processResources))
        val resourceDirs = server.extensions.getByType(org.gradle.api.plugins.JavaPluginExtension::class.java)
            .sourceSets.getByName("main").resources.srcDirs
        assertTrue(File(server.layout.buildDirectory.get().asFile, "generated/static") in resourceDirs)
    }

    @Test
    fun `the development copy is empty unless run is requested`() {
        val copy = builds().server.taskNamed("copyJsBundle")

        assertEquals(emptySet(), copy.dependencyPaths())
    }

    @Test
    fun `when run is requested the development copy builds and copies the app's development bundle`() {
        val copy = builds(taskNames = listOf(":apps:server:run")).server.taskNamed("copyJsBundle")

        assertEquals(setOf(":apps:js:jsBrowserDevelopmentExecutableDistribution"), copy.dependencyPaths())
    }

    @Test
    fun `an opted-in copy stays empty until its property is set`() {
        val copy = builds { runBundleProperty.set("web.server.bundle") }.server.taskNamed("copyJsBundle")

        assertEquals(emptySet(), copy.dependencyPaths())
        assertTrue(copy.description!!.contains("-Pweb.server.bundle"), copy.description)
    }

    @Test
    fun `an opted-in copy builds the development bundle, or the production one when asked`() {
        val development = builds(projectProperties = mapOf("web.server.bundle" to "true")) {
            runBundleProperty.set("web.server.bundle")
            runProductionBundleProperty.set("web.server.production")
        }.server.taskNamed("copyJsBundle")
        val production = builds(projectProperties = mapOf("web.server.bundle" to "true", "web.server.production" to "true")) {
            runBundleProperty.set("web.server.bundle")
            runProductionBundleProperty.set("web.server.production")
        }.server.taskNamed("copyJsBundle")

        assertEquals(setOf(":apps:js:jsBrowserDevelopmentExecutableDistribution"), development.dependencyPaths())
        assertEquals(setOf(":apps:js:jsBrowserDistribution"), production.dependencyPaths())
    }

    @Test
    fun `without the browser app nothing refers to it, and the shippable copy keeps its error action`() {
        val server = builds(jsApplied = false, taskNames = listOf(":apps:server:run")).server

        assertEquals(emptySet(), server.taskNamed("copyJsBundle").dependencyPaths())
        val install = server.taskNamed("installProductionJsBundle")
        assertEquals(emptySet(), install.dependencyPaths())
        val error = assertFailsWith<IllegalStateException> { install.runFirstActions() }
        assertTrue("-Psage.js=true" in error.message!!, error.message)
    }
}
