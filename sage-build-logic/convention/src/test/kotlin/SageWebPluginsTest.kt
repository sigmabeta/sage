import net.sigmabeta.sage.plugins.components.DEFAULT_JS_TEST_LINK_PARALLELISM
import net.sigmabeta.sage.plugins.components.JS_TEST_LINK_LIMIT_SERVICE
import net.sigmabeta.sage.plugins.components.JS_TEST_LINK_PARALLELISM_PROPERTY
import net.sigmabeta.sage.plugins.components.jsTestLinkParallelism
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.js.testing.mocha.KotlinMocha
import net.sigmabeta.sage.plugins.web.CheckWebIndexHtml
import net.sigmabeta.sage.plugins.web.GenerateTelemetryScript
import net.sigmabeta.sage.plugins.web.GenerateWebBuildInfo
import net.sigmabeta.sage.plugins.web.SageWebBundle
import net.sigmabeta.sage.plugins.web.StageWebpackConfig
import net.sigmabeta.sage.plugins.web.WEBPACK_MINIFIER_FILE
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.services.internal.BuildServiceProvider
import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.Sync
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.targets.js.ir.KotlinJsIrLink
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpack
import org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpackConfig
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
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
        configureJs: SageJsAppExtension.() -> Unit = {},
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
                configureJs()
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
        assertEquals("0.0.0-dev", task.fallbackVersionName.get())
        assertEquals(1, task.fallbackVersionCode.get())
        assertEquals("unknown", task.fallbackBranch.get())
        assertEquals("unknown", task.fallbackCommit.get())
    }

    private fun GenerateWebBuildInfo.generated(): Pair<String, String> = Pair(
        File(outputDirectory.get().asFile, "com/example/js/WebBuildInfo.kt").readText(),
        File(scriptDirectory.get().asFile, "build-info.js").readText(),
    )

    @Test
    fun `the build info task writes the identity-free source and the script`() {
        val js = builds().js
        val task = js.tasks.getByName("generateWebBuildInfo") as GenerateWebBuildInfo
        task.repositoryRoot.set(Files.createTempDirectory("no-git").toFile())

        task.generate()

        val (source, script) = task.generated()
        assertTrue("package com.example.js\n" in source, source)
        assertTrue(" * Generated by :apps:js:generateWebBuildInfo — do not edit.\n" in source, source)
        assertTrue("    val VERSION_NAME: String get() = string(\"versionName\")" in source, source)
        assertTrue("\"versionName\": \"0.0.0-dev\", \"versionCode\": 1, \"buildTimeMs\": null" in script, script)
        assertEquals(File(js.layout.buildDirectory.get().asFile, "generated/webBuildInfoScript"), task.scriptDirectory.get().asFile)
    }

    @Test
    fun `the generated source is byte-identical for two identities, and only the script carries them`() {
        val js = builds().js
        val task = js.tasks.getByName("generateWebBuildInfo") as GenerateWebBuildInfo
        task.repositoryRoot.set(Files.createTempDirectory("no-git").toFile())

        fun identity(name: String, code: String, branch: String, commit: String, time: String): Pair<ByteArray, String> {
            task.versionNameOverride.set(name)
            task.versionCodeOverride.set(code)
            task.branchOverride.set(branch)
            task.commitOverride.set(commit)
            task.timeMsOverride.set(time)
            task.generate()
            return Pair(File(task.outputDirectory.get().asFile, "com/example/js/WebBuildInfo.kt").readBytes(), task.generated().second)
        }
        val (firstSource, firstScript) = identity("1.2.0.3", "120990337", "main", "abc1234", "1700000000000")
        val (secondSource, secondScript) = identity("1.2.0.4", "120990347", "feature/x", "def5678", "1700000099000")

        assertTrue(firstSource.contentEquals(secondSource), "WebBuildInfo.kt must not change with the identity")
        // The overrides win, and they land in the script.
        assertTrue(
            "{\"versionName\": \"1.2.0.3\", \"versionCode\": 120990337, \"buildTimeMs\": 1700000000000, " +
                "\"branch\": \"main\", \"commit\": \"abc1234\"}" in firstScript,
            firstScript,
        )
        assertTrue(
            "{\"versionName\": \"1.2.0.4\", \"versionCode\": 120990347, \"buildTimeMs\": 1700000099000, " +
                "\"branch\": \"feature/x\", \"commit\": \"def5678\"}" in secondScript,
            secondScript,
        )
    }

    @Test
    fun `the script is not a jsMain source or resource, but joins both distributions after the index check`() {
        val js = builds().js
        val task = js.tasks.getByName("generateWebBuildInfo") as GenerateWebBuildInfo
        val jsMain = js.extensions.getByType(KotlinMultiplatformExtension::class.java).sourceSets.getByName("jsMain")
        val scriptDirectory = task.scriptDirectory.get().asFile

        assertTrue(task.outputDirectory.get().asFile in jsMain.kotlin.srcDirs)
        assertFalse(scriptDirectory in jsMain.kotlin.srcDirs)
        assertFalse(scriptDirectory in jsMain.resources.srcDirs)
        task.repositoryRoot.set(Files.createTempDirectory("no-git").toFile())
        task.generate()
        SageWebBundle.FLAVOURS.map(SageWebBundle::distributionTask).forEach { name ->
            val distribution = js.tasks.getByName(name) as Sync
            assertTrue(File(scriptDirectory, "build-info.js") in distribution.source.files, "$name copies build-info.js")
            assertTrue(":apps:js:generateWebBuildInfo" in distribution.dependencyPaths(), name)
            assertTrue(":apps:js:checkWebIndexHtml" in distribution.dependencyPaths(), name)
        }
        assertTrue(":apps:js:checkWebIndexHtml" in js.taskNamed("check").dependencyPaths())
        val check = js.taskNamed("checkWebIndexHtml") as CheckWebIndexHtml
        val processed = File(js.layout.buildDirectory.get().asFile, "processedResources/js/main")
        assertEquals(setOf(File(processed, "index.html")), check.indexHtml.files)
        assertEquals(setOf(File(processed, "build-info.js")), check.appBuildInfoScript.files)
        assertEquals(setOf("jsProcessResources"), check.indexHtml.buildDependencies.getDependencies(null).map { it.name }.toSet())
    }

    @Test
    fun `the index check fails a page without build-info js, or an app that ships its own, and passes one with it`() {
        val js = builds().js
        val check = js.taskNamed("checkWebIndexHtml") as CheckWebIndexHtml
        val resources = Files.createTempDirectory("resources").toFile()
        val index = File(resources, "index.html")
        val appScript = File(resources, "build-info.js")
        check.indexHtml.setFrom(index)
        check.appBuildInfoScript.setFrom(appScript)

        val missing = assertFailsWith<IllegalStateException> { check.check() }
        assertTrue("has no index.html" in missing.message!!, missing.message)

        index.writeText("<script src=\"app.js\"></script>")
        val unloaded = assertFailsWith<IllegalStateException> { check.check() }
        assertTrue("Add <script src=\"build-info.js\"></script> before <script src=\"app.js\"></script>." in unloaded.message!!, unloaded.message)

        index.writeText("<script src=\"build-info.js\"></script><script src=\"app.js\"></script>")
        check.check()
        assertTrue(check.marker.get().asFile.isFile)

        appScript.writeText("globalThis.sageBuildInfo = {};")
        val collision = assertFailsWith<IllegalStateException> { check.check() }
        assertTrue("must not contain build-info.js" in collision.message!!, collision.message)
    }

    @Test
    fun `the webpack tasks run after the index check`() {
        val js = builds().js

        listOf("jsBrowserProductionWebpack", "jsBrowserDevelopmentWebpack").forEach { name ->
            assertTrue(":apps:js:checkWebIndexHtml" in js.taskNamed(name).dependencyPaths(), name)
        }
    }

    @Test
    fun `the production webpack config carries the minifier snippet, then the app's own webpack config files`() {
        val js = builds().js
        val appConfig = File(js.projectDir, "webpack.config.d/okio-node-polyfills.js").apply {
            parentFile.mkdirs()
            writeText("config.resolve = config.resolve || {};\n")
        }

        (js.taskNamed("stageWebpackConfig") as StageWebpackConfig).stage()
        val webpack = js.taskNamed("jsBrowserProductionWebpack") as KotlinWebpack
        webpack.generateConfigOnly = true
        webpack.configFile.get().parentFile.mkdirs()
        webpack.doExecute()

        val generated = webpack.configFile.get().readText()
        val snippetAt = generated.indexOf("// $WEBPACK_MINIFIER_FILE")
        val appConfigAt = generated.indexOf("// ${appConfig.name}")
        assertTrue(snippetAt >= 0, generated)
        assertTrue("collapse_vars: false" in generated, generated)
        assertTrue(appConfigAt > snippetAt, "the app's own $appConfig must still run, after the snippet:\n$generated")
        assertTrue("config.resolve = config.resolve || {};" in generated, generated)
    }

    @Test
    fun `the dev server tasks generate and check first, then serve the script's folder`() {
        val js = builds().js
        val scriptDirectory = (js.taskNamed("generateWebBuildInfo") as GenerateWebBuildInfo).scriptDirectory.get().asFile

        listOf("jsBrowserDevelopmentRun", "jsBrowserProductionRun").forEach { name ->
            val run = js.taskNamed(name) as KotlinWebpack
            assertTrue(":apps:js:generateWebBuildInfo" in run.dependencyPaths(), name)
            assertTrue(":apps:js:checkWebIndexHtml" in run.dependencyPaths(), name)

            run.devServerProperty.set(KotlinWebpackConfig.DevServer())
            run.runFirstActions()
            assertEquals(listOf(scriptDirectory.absolutePath), run.devServerProperty.get().statics.map { it.directory }, name)
        }
    }

    @Test
    fun `a dev server without a devServer configuration fails rather than not serving the script`() {
        val run = builds().js.taskNamed("jsBrowserDevelopmentRun") as KotlinWebpack
        // KGP sets a convention; without it and a value, the property is absent.
        run.devServerProperty.unsetConvention()
        run.devServerProperty.unset()

        val failure = assertFailsWith<IllegalStateException> { run.runFirstActions() }
        assertEquals("jsBrowserDevelopmentRun has no devServer configuration, so build-info.js would not be served.", failure.message)
    }

    private fun reportingJs(): Project = builds(configureJs = { telemetryEndpoint.set(true) }).js.evaluated()

    @Test
    fun `an app that does not turn on the Telemetry endpoint gets no task and no script`() {
        val js = builds().js.evaluated()

        assertEquals(emptyList(), js.tasks.names.filter { "Telemetry" in it })
        SageWebBundle.FLAVOURS.map(SageWebBundle::distributionTask).forEach { name ->
            assertFalse((js.taskNamed(name) as Sync).source.files.any { it.name == "telemetry-config.js" }, name)
        }
    }

    @Test
    fun `the Telemetry script joins both distributions, and nothing that is compiled or bundled reads it`() {
        val js = reportingJs()
        val generate = js.taskNamed("generateTelemetryConfig") as GenerateTelemetryScript
        val directory = generate.outputDirectory.get().asFile
        generate.url.set("https://collector.example.com/v1/logs")
        generate.token.set("abc")

        generate.generate()

        val script = File(directory, "telemetry-config.js")
        assertTrue("{\"url\": \"https://collector.example.com/v1/logs\", \"token\": \"abc\"}" in script.readText(), script.readText())
        SageWebBundle.FLAVOURS.map(SageWebBundle::distributionTask).forEach { name ->
            assertTrue(script in (js.taskNamed(name) as Sync).source.files, "$name copies telemetry-config.js")
            assertTrue(":apps:js:generateTelemetryConfig" in js.taskNamed(name).dependencyPaths(), name)
        }
        val jsMain = js.extensions.getByType(KotlinMultiplatformExtension::class.java).sourceSets.getByName("jsMain")
        assertFalse(directory in jsMain.kotlin.srcDirs || directory in jsMain.resources.srcDirs)
        listOf("jsBrowserProductionWebpack", "jsBrowserDevelopmentWebpack").forEach { name ->
            assertFalse(":apps:js:generateTelemetryConfig" in js.taskNamed(name).dependencyPaths(), name)
        }
    }

    @Test
    fun `the dev server tasks serve the Telemetry script too`() {
        val js = reportingJs()
        val directory = (js.taskNamed("generateTelemetryConfig") as GenerateTelemetryScript).outputDirectory.get().asFile

        listOf("jsBrowserDevelopmentRun", "jsBrowserProductionRun").forEach { name ->
            val run = js.taskNamed(name) as KotlinWebpack
            assertTrue(":apps:js:generateTelemetryConfig" in run.dependencyPaths(), name)

            run.devServerProperty.set(KotlinWebpackConfig.DevServer())
            // The two doFirst actions, build info's and Telemetry's, ahead of the one that starts webpack.
            run.actions.take(2).forEach { it.execute(run) }
            assertTrue(directory.absolutePath in run.devServerProperty.get().statics.map { it.directory }, name)
        }
    }

    @Test
    fun `with the Telemetry endpoint on, the index check wants its script too, and refuses an app's own`() {
        val resources = Files.createTempDirectory("resources").toFile()
        val index = File(resources, "index.html")
        fun Project.check(): CheckWebIndexHtml = (taskNamed("checkWebIndexHtml") as CheckWebIndexHtml).also {
            it.indexHtml.setFrom(index)
            it.appBuildInfoScript.setFrom(File(resources, "build-info.js"))
            it.appTelemetryScript.setFrom(File(resources, "telemetry-config.js"))
        }
        val reporting = reportingJs().check()

        index.writeText("<script src=\"build-info.js\"></script><script src=\"app.js\"></script>")
        builds().js.evaluated().check().check()
        val unloaded = assertFailsWith<IllegalStateException> { reporting.check() }
        assertTrue(
            "It does not load telemetry-config.js, which the app reads its Telemetry endpoint from. " +
                "Add <script src=\"telemetry-config.js\"></script> before <script src=\"app.js\"></script>." in unloaded.message!!,
            unloaded.message,
        )

        index.writeText("<script src=\"build-info.js\"></script><script src=\"telemetry-config.js\"></script><script src=\"app.js\"></script>")
        reporting.check()

        File(resources, "telemetry-config.js").writeText("")
        val collision = assertFailsWith<IllegalStateException> { reporting.check() }
        assertTrue("must not contain telemetry-config.js; generateTelemetryConfig writes it" in collision.message!!, collision.message)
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

    @Test
    fun `with sage js set, JS tests get the shared Mocha timeout`() {
        val library = kmpJsLibrary(mapOf("sage.js" to "true")).evaluated()
        val test = library.tasks.getByName("jsNodeTest") as KotlinJsTest

        assertEquals("30s", (test.testFramework as KotlinMocha).timeout)
    }

    @Test
    fun `a module's own Mocha timeout wins over the shared one`() {
        val library = kmpJsLibrary(mapOf("sage.js" to "true"))
        library.extensions.getByType(KotlinMultiplatformExtension::class.java).js {
            nodejs {
                testTask {
                    useMocha {
                        timeout = "5 minutes"
                    }
                }
            }
        }

        library.evaluated()
        val test = library.tasks.getByName("jsNodeTest") as KotlinJsTest

        assertEquals("5 minutes", (test.testFramework as KotlinMocha).timeout)
    }

    private fun Project.linkLimitRegistration() = gradle.sharedServices.registrations.findByName(JS_TEST_LINK_LIMIT_SERVICE)

    private fun Task.usesLinkLimit(): Boolean =
        (this as TaskInternal).requiredServices.elements.any { (it as BuildServiceProvider<*, *>).name == JS_TEST_LINK_LIMIT_SERVICE }

    private fun Project.evaluated(): Project = also { (it as ProjectInternal).evaluate() }

    @Test
    fun `with sage js set, the test executable links share one build-wide limit of two`() {
        val library = kmpJsLibrary(mapOf("sage.js" to "true")).evaluated()
        val links = library.tasks.withType(KotlinJsIrLink::class.java).filter { it.name.startsWith("compileTest") }

        assertEquals(2, library.linkLimitRegistration()?.maxParallelUsages?.get())
        assertTrue("compileTestDevelopmentExecutableKotlinJs" in links.map { it.name }, links.toString())
        links.forEach { assertTrue(it.usesLinkLimit(), it.name) }
    }

    @Test
    fun `the link limit is registered once for every JS library in the build`() {
        val library = kmpJsLibrary(mapOf("sage.js" to "true"))
        val other = ProjectBuilder.builder().withParent(library.rootProject).withName("other")
            .withProjectDir(File(library.rootProject.projectDir, "other")).build()
        other.pluginManager.apply("org.jetbrains.kotlin.multiplatform")
        other.pluginManager.apply("sage.kmp.js")

        assertEquals(1, library.gradle.sharedServices.registrations.count { it.name == JS_TEST_LINK_LIMIT_SERVICE })
        assertTrue(other.evaluated().tasks.getByName("compileTestDevelopmentExecutableKotlinJs").usesLinkLimit())
    }

    @Test
    fun `a library's own executable is not held to the test link limit`() {
        val library = kmpJsLibrary(mapOf("sage.js" to "true"))
        library.extensions.getByType(KotlinMultiplatformExtension::class.java).js { binaries.executable() }
        library.evaluated()

        assertTrue(library.tasks.getByName("compileTestDevelopmentExecutableKotlinJs").usesLinkLimit())
        assertFalse(library.tasks.getByName("compileDevelopmentExecutableKotlinJs").usesLinkLimit())
        assertFalse(library.tasks.getByName("compileProductionExecutableKotlinJs").usesLinkLimit())
    }

    @Test
    fun `the link limit property overrides the default`() {
        val library = kmpJsLibrary(mapOf("sage.js" to "true", JS_TEST_LINK_PARALLELISM_PROPERTY to "1"))

        assertEquals(1, library.linkLimitRegistration()?.maxParallelUsages?.get())
    }

    @Test
    fun `an invalid link limit fails the build, naming the property`() {
        val failure = assertFails { kmpJsLibrary(mapOf("sage.js" to "true", JS_TEST_LINK_PARALLELISM_PROPERTY to "0")) }

        val message = generateSequence(failure) { it.cause }.mapNotNull { it.message }.joinToString("\n")
        assertTrue("$JS_TEST_LINK_PARALLELISM_PROPERTY must be a positive whole number" in message, message)
    }

    @Test
    fun `without sage js, no link limit is registered`() {
        assertNull(kmpJsLibrary(emptyMap()).linkLimitRegistration())
    }

    @Test
    fun `the link limit is the default when unset or blank, the number when positive, and an error otherwise`() {
        assertEquals(DEFAULT_JS_TEST_LINK_PARALLELISM, jsTestLinkParallelism(null))
        assertEquals(DEFAULT_JS_TEST_LINK_PARALLELISM, jsTestLinkParallelism(" "))
        assertEquals(1, jsTestLinkParallelism("1"))
        assertEquals(6, jsTestLinkParallelism(" 6 "))
        listOf("0", "-1", "two", "1.5").forEach { value ->
            val failure = assertFailsWith<IllegalArgumentException>(value) { jsTestLinkParallelism(value) }
            assertTrue("'$value'" in failure.message!!, failure.message)
        }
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
