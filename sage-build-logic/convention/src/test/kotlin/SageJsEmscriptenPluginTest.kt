import net.sigmabeta.sage.plugins.emscripten.CheckEmsdk
import net.sigmabeta.sage.plugins.emscripten.ConfigureEmscriptenModule
import net.sigmabeta.sage.plugins.emscripten.EMSCRIPTEN_CMAKE_ARGUMENTS
import net.sigmabeta.sage.plugins.emscripten.EmscriptenModule
import net.sigmabeta.sage.plugins.emscripten.parseEmscriptenManifest
import org.gradle.api.Describable
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.internal.TaskInputsInternal
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.TaskOutputsInternal
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.internal.execution.model.InputNormalizer
import org.gradle.internal.fingerprint.DirectorySensitivity
import org.gradle.internal.fingerprint.FileNormalizer
import org.gradle.internal.fingerprint.LineEndingSensitivity
import org.gradle.internal.properties.InputBehavior
import org.gradle.internal.properties.InputFilePropertyType
import org.gradle.internal.properties.PropertyValue
import org.gradle.internal.properties.PropertyVisitor
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SageJsEmscriptenPluginTest {
    private class App(val root: File, val js: Project)

    /** A root with `native/<module>` CMake projects, `native/common`, a version pin and `apps/js` with both plugins. */
    private fun app(
        taskNames: List<String> = emptyList(),
        emsdk: String? = null,
        configure: SageJsEmscriptenExtension.(root: File, js: Project) -> Unit = { root, js ->
            modulesFrom(js.layout.projectDirectory.file("modules.txt"))
            nativeRoot.set(root.resolve("native"))
            sharedSources.from(root.resolve("native/common"))
            sdkVersionFile.set(root.resolve("emsdk-version"))
        },
    ): App {
        // Canonical: macOS reaches the temporary directory through a symlink, and file trees report the real path.
        val dir = Files.createTempDirectory("emscripten").toFile().canonicalFile.also { it.deleteOnExit() }
        listOf("gme", "2sf", "common").forEach { module ->
            dir.resolve("native/$module").apply { mkdirs() }.also {
                it.resolve("CMakeLists.txt").writeText("project($module)\n")
                it.resolve("src/$module.c").apply { parentFile.mkdirs() }.writeText("int $module;\n")
            }
        }
        dir.resolve("emsdk-version").writeText("4.0.7\n")
        dir.resolve("apps/js").mkdirs()
        dir.resolve("apps/js/modules.txt").writeText("# comment\n\ngme|app_gme|libgme\n2sf|app_twosf|vio2sf\n")
        val root = ProjectBuilder.builder().withProjectDir(dir).withName("app").build()
        root.gradle.startParameter.setTaskNames(taskNames)
        val apps = ProjectBuilder.builder().withParent(root).withName("apps").withProjectDir(File(dir, "apps")).build()
        val js = ProjectBuilder.builder().withParent(apps).withName("js").withProjectDir(File(dir, "apps/js")).build()
        js.pluginManager.apply("sage.js.app")
        js.extensions.getByType(SageJsAppExtension::class.java).apply {
            outputFileName.set("app.js")
            buildInfoPackage.set("com.example.js")
        }
        js.pluginManager.apply("sage.js.emscripten")
        js.extensions.getByType(SageJsEmscriptenExtension::class.java).apply {
            // Whatever this JVM's environment holds, the test decides whether an SDK is configured.
            this.emsdk.unsetConvention()
            if (emsdk != null) this.emsdk.set(emsdk)
            configure(dir, js)
        }
        return App(dir, js)
    }

    private fun Project.taskNamed(name: String): Task = tasks.getByName(name)

    private fun Task.dependencyPaths(): Set<String> = taskDependencies.getDependencies(this).map { it.path }.toSet()

    private class FileInput(val files: Set<File>, val normalizer: FileNormalizer?)

    private fun Task.fileInputs(): Map<String, FileInput> {
        val found = mutableMapOf<String, FileInput>()
        (inputs as TaskInputsInternal).visitRegisteredProperties(object : PropertyVisitor {
            override fun visitInputFileProperty(
                propertyName: String,
                optional: Boolean,
                behavior: InputBehavior,
                directorySensitivity: DirectorySensitivity,
                lineEndingSensitivity: LineEndingSensitivity,
                normalizer: FileNormalizer?,
                value: PropertyValue,
                filePropertyType: InputFilePropertyType,
            ) {
                found[propertyName] = FileInput(project.files(value.call()).files, normalizer)
            }
        })
        return found
    }

    @Test
    fun `the manifest gives one module per line and rejects a malformed one`() {
        assertEquals(
            listOf(EmscriptenModule("gme", "app_gme", "libgme"), EmscriptenModule("2sf", "app_twosf", "vio2sf")),
            parseEmscriptenManifest("# c\n gme | app_gme | libgme \n\n2sf|app_twosf|vio2sf\n", "m.txt"),
        )
        assertFailsWith<IllegalArgumentException> { parseEmscriptenManifest("gme|app_gme\n", "m.txt") }
        assertFailsWith<IllegalArgumentException> { parseEmscriptenManifest("# only a comment\n", "m.txt") }
    }

    @Test
    fun `a module directory outside letters, digits and underscores is rejected, since it names tasks`() {
        listOf("nested/gme", "gme-web", "g me", "../gme").forEach { directory ->
            val fromManifest = assertFailsWith<IllegalArgumentException>(directory) {
                parseEmscriptenManifest("$directory|app_gme|libgme\n", "m.txt")
            }
            assertTrue("must be one path segment of letters, digits and '_'" in fromManifest.message!!, fromManifest.message)
        }
        val js = app().js
        val extension = js.extensions.getByType(SageJsEmscriptenExtension::class.java)
        val fromModule = assertFailsWith<IllegalArgumentException> { extension.module("gme-web", "app_gme") }
        assertTrue("'gme-web'" in fromModule.message!!, fromModule.message)
        extension.module("vgm_stream2", "app_vgmstream")
        assertTrue(js.tasks.findByName("buildVgm_stream2Wasm") != null)
    }

    @Test
    fun `every module gets configure and build tasks, named after its directory`() {
        val js = app().js

        listOf("configureGmeWasm", "buildGmeWasm", "configure2sfWasm", "build2sfWasm", "checkEmsdk", "copyEmulatorWasm")
            .forEach { assertTrue(js.tasks.findByName(it) != null, it) }
        assertEquals(listOf("gme", "2sf"), js.extensions.getByType(SageJsEmscriptenExtension::class.java).modules.map { it.directory })
    }

    @Test
    fun `the build task is Gradle's Exec with only Exec's own action`() {
        val build = app(emsdk = "/sdk").js.taskNamed("buildGmeWasm")

        assertTrue(build is Exec)
        assertEquals<Class<*>>(Exec::class.java, build.javaClass.superclass, "a generated subclass of Exec, not a SAGE task type")
        assertEquals(listOf("Execute exec"), build.actions.map { (it as Describable).displayName })
    }

    @Test
    fun `the build task is cacheable`() {
        val build = app().js.taskNamed("buildGmeWasm") as TaskInternal
        val outputs = build.outputs as TaskOutputsInternal

        assertTrue(outputs.cacheIfSpecs.isNotEmpty())
        assertTrue(outputs.cacheIfSpecs.all { it.isSatisfiedBy(build) })
        assertTrue(outputs.doNotCacheIfSpecs.isEmpty())
    }

    @Test
    fun `the build task's inputs are relative sources, the version pin and a command line without absolute paths`() {
        val app = app(emsdk = "/sdk")
        val build = app.js.taskNamed("buildGmeWasm") as Exec
        val inputs = build.fileInputs()

        assertEquals(setOf("moduleSources", "sharedSources", "sdkVersion"), inputs.keys)
        inputs.values.forEach { assertEquals<Any?>(InputNormalizer.RELATIVE_PATH, it.normalizer) }
        assertTrue(app.root.resolve("native/gme/src/gme.c") in build.inputs.files.files)
        // A directory root: the fingerprint walks it.
        assertEquals(setOf(app.root.resolve("native/common")), inputs.getValue("sharedSources").files)
        assertFalse(app.root.resolve("native/2sf/src/2sf.c") in build.inputs.files.files)
        assertEquals(setOf(app.root.resolve("emsdk-version")), inputs.getValue("sdkVersion").files)
        // The configure task's arguments shape the build, so they are in the build task's key too.
        assertEquals(EMSCRIPTEN_CMAKE_ARGUMENTS, build.inputs.properties["cmakeArguments"])
        assertEquals(listOf("-DCMAKE_BUILD_TYPE=Release"), EMSCRIPTEN_CMAKE_ARGUMENTS)

        assertEquals(
            listOf("bash", "-c", "source \"\$EMSDK/emsdk_env.sh\" >/dev/null 2>&1 && emmake make -C 'build/wasm/gme' -j"),
            build.commandLine,
        )
        assertEquals(app.js.projectDir, build.workingDir)
        assertEquals("/sdk", build.environment["EMSDK"])
        val outputs = build.outputs.files.files
        assertEquals(setOf("app_gme.wasm", "app_gme.js"), outputs.map { it.name }.toSet())
        assertTrue(outputs.all { it.parentFile == app.js.layout.buildDirectory.dir("wasm/gme").get().asFile })
    }

    @Test
    fun `the build depends on its configure task, which depends on checkEmsdk`() {
        val js = app().js
        val configure = js.taskNamed("configureGmeWasm") as ConfigureEmscriptenModule

        assertEquals(setOf(":apps:js:configureGmeWasm"), js.taskNamed("buildGmeWasm").dependencyPaths())
        assertTrue(":apps:js:checkEmsdk" in configure.dependencyPaths())
        assertEquals(File(js.layout.buildDirectory.get().asFile, "wasm/gme/CMakeCache.txt"), configure.cmakeCache.get().asFile)
    }

    @Test
    fun `the configure task reads the whole module and shared sources, the arguments and the version pin, by relative path`() {
        val js = app().js
        val configure = js.taskNamed("configureGmeWasm") as ConfigureEmscriptenModule
        fun sensitivity(getter: String): PathSensitivity? =
            ConfigureEmscriptenModule::class.java.getMethod(getter).getAnnotation(PathSensitive::class.java)?.value

        // Whole directories, not only CMake files: adding a source to a project that globs must configure again.
        assertEquals(setOf(File(js.rootDir, "native/gme"), File(js.rootDir, "native/common")), configure.sources.files)
        assertEquals(File(js.rootDir, "emsdk-version"), configure.sdkVersionFile.get().asFile)
        assertEquals(PathSensitivity.RELATIVE, sensitivity("getSources"))
        assertEquals(PathSensitivity.RELATIVE, sensitivity("getSdkVersionFile"))
        assertEquals(EMSCRIPTEN_CMAKE_ARGUMENTS, configure.cmakeArguments.get())
    }

    @Test
    fun `the copy builds every module and checks every pair arrived`() {
        val js = app().js
        val copy = js.taskNamed("copyEmulatorWasm") as Copy

        assertTrue(setOf(":apps:js:checkEmsdk", ":apps:js:buildGmeWasm", ":apps:js:build2sfWasm").all { it in copy.dependencyPaths() })
        assertEquals(File(js.projectDir, "src/jsMain/resources/wasm"), copy.destinationDir)

        copy.destinationDir.mkdirs()
        val failure = assertFailsWith<IllegalStateException> { copy.actions.last().execute(copy) }
        assertTrue("app_twosf.js, app_twosf.wasm" in failure.message!!, failure.message)
    }

    @Test
    fun `without an SDK configuration succeeds, and checkEmsdk and configure fail when they run`() {
        val js = app(emsdk = null).js

        // Configuring every task must not fail.
        js.tasks.forEach { it.description }
        assertEquals("emsdk-not-found", (js.taskNamed("buildGmeWasm") as Exec).environment["EMSDK"])
        val check = assertFailsWith<IllegalStateException> { (js.taskNamed("checkEmsdk") as CheckEmsdk).check() }
        assertTrue("Emscripten SDK not found" in check.message!!, check.message)
        val configure = assertFailsWith<IllegalStateException> { (js.taskNamed("configureGmeWasm") as ConfigureEmscriptenModule).configureModule() }
        assertTrue("Emscripten SDK not found" in configure.message!!, configure.message)
    }

    @Test
    fun `an SDK without an activated compiler fails checkEmsdk`() {
        val sdk = Files.createTempDirectory("emsdk").toFile().also { File(it, "emsdk_env.sh").writeText("") }
        val check = app(emsdk = sdk.absolutePath).js.taskNamed("checkEmsdk") as CheckEmsdk

        val failure = assertFailsWith<IllegalArgumentException> { check.check() }
        assertTrue("no activated compiler" in failure.message!!, failure.message)
        File(sdk, "upstream/emscripten").mkdirs()
        File(sdk, "upstream/emscripten/emcc").writeText("")
        check.check()
    }

    @Test
    fun `webpack depends on the copy and the executable syncs only run after it`() {
        val js = app().js
        val copy = js.taskNamed("copyEmulatorWasm")

        listOf("jsBrowserProductionWebpack", "jsBrowserDevelopmentWebpack").forEach {
            assertTrue(":apps:js:copyEmulatorWasm" in js.taskNamed(it).dependencyPaths(), it)
        }
        listOf("jsProductionExecutableCompileSync", "jsDevelopmentExecutableCompileSync").forEach {
            val sync = js.taskNamed(it)
            assertFalse(":apps:js:copyEmulatorWasm" in sync.dependencyPaths(), it)
            assertTrue(copy in sync.mustRunAfter.getDependencies(sync), it)
        }
    }

    /** Whether `jsProcessResources` waits for the copy when [taskNames] are requested and [parts] tunes the defaults. */
    private fun processResourcesDependsOnCopy(vararg taskNames: String, parts: SetProperty<String>.() -> Unit = {}): Boolean {
        val js = app(taskNames.toList()) { root, project ->
            modulesFrom(project.layout.projectDirectory.file("modules.txt"))
            nativeRoot.set(root.resolve("native"))
            bundleTaskNameParts.parts()
        }.js
        return ":apps:js:copyEmulatorWasm" in js.taskNamed("jsProcessResources").dependencyPaths()
    }

    @Test
    fun `jsProcessResources depends on the copy only when a bundle or the dev server is requested`() {
        listOf(
            ":apps:js:jsBrowserDistribution",
            ":apps:js:jsBrowserDevelopmentExecutableDistribution",
            "jsBrowserProductionWebpack",
            ":apps:js:jsBrowserDevelopmentRun",
            "jsBrowserProductionRun",
        ).forEach { assertTrue(processResourcesDependsOnCopy(it), it) }
        listOf(":apps:js:compileKotlinJs", ":apps:js:verifyBundle", ":apps:jvm:run", ":apps:android:connectedDevelopmentRunner", "runAll")
            .forEach { assertFalse(processResourcesDependsOnCopy(it), it) }
    }

    @Test
    fun `the run tasks the defaults name are Kotlin's own`() {
        val js = app().js

        listOf("jsBrowserDevelopmentRun", "jsBrowserProductionRun").forEach { assertTrue(js.tasks.findByName(it) != null, it) }
    }

    @Test
    fun `adding a part keeps the defaults`() {
        fun requested(taskName: String) = processResourcesDependsOnCopy(taskName) { add("verifyBundle") }

        assertTrue(requested(":apps:js:verifyBundle"))
        assertTrue(requested(":apps:js:jsBrowserDevelopmentExecutableDistribution"))
        assertTrue(requested(":apps:js:jsBrowserProductionWebpack"))
        assertTrue(requested(":apps:js:jsBrowserDevelopmentRun"))
        assertFalse(requested(":apps:js:compileKotlinJs"))
    }

    @Test
    fun `setting the parts replaces the defaults`() {
        fun requested(taskName: String) = processResourcesDependsOnCopy(taskName) { set(setOf("verifyBundle")) }

        assertTrue(requested(":apps:js:verifyBundle"))
        assertFalse(requested(":apps:js:jsBrowserDevelopmentExecutableDistribution"))
    }
}
