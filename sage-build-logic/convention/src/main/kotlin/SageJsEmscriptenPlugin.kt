import net.sigmabeta.sage.plugins.emscripten.CheckEmsdk
import net.sigmabeta.sage.plugins.emscripten.ConfigureEmscriptenModule
import net.sigmabeta.sage.plugins.emscripten.EMSCRIPTEN_CMAKE_ARGUMENTS
import net.sigmabeta.sage.plugins.emscripten.EMSDK_ENVIRONMENT
import net.sigmabeta.sage.plugins.emscripten.EMSDK_MISSING
import net.sigmabeta.sage.plugins.emscripten.EMSDK_PROPERTY
import net.sigmabeta.sage.plugins.emscripten.EmscriptenModule
import net.sigmabeta.sage.plugins.emscripten.parseEmscriptenManifest
import org.gradle.api.DomainObjectSet
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.api.provider.ProviderFactory
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.create
import java.io.File
import javax.inject.Inject

/**
 * What `sage.js.emscripten` builds. Set it in the `sageJsEmscripten` block: where the native modules live, the
 * sources every module shares, the SDK version pin, and the modules, listed with [module] or read from a manifest
 * with [modulesFrom].
 */
abstract class SageJsEmscriptenExtension @Inject constructor(objects: ObjectFactory, private val providers: ProviderFactory) {
    /** The directory each module's `directory` is relative to. */
    abstract val nativeRoot: DirectoryProperty

    /** Directories (or files) every module's build reads besides its own, e.g. a shared native library. */
    abstract val sharedSources: ConfigurableFileCollection

    /** A file that pins the SDK version (e.g. `4.0.7`). Optional; when set, changing it rebuilds every module. */
    abstract val sdkVersionFile: RegularFileProperty

    /** Where `copyEmulatorWasm` puts the `.js`/`.wasm` pairs. Default: `src/jsMain/resources/wasm`. */
    abstract val resourcesDirectory: DirectoryProperty

    /** The SDK directory. Default: the `sage.js.emsdk` Gradle property, else `$EMSDK`. */
    abstract val emsdk: Property<String>

    /**
     * Parts of a requested task name that mean a bundle is being built or served, so `jsProcessResources` must wait
     * for `copyEmulatorWasm`. It starts as `Webpack`, `Distribution`, `jsBrowserDevelopmentRun` and
     * `jsBrowserProductionRun`. `add` and `addAll` extend those, e.g. with the app's own bundle checks; `set` replaces
     * them.
     */
    abstract val bundleTaskNameParts: SetProperty<String>

    /** The modules, in the order they were added. Each one registers its tasks when it is added. */
    val modules: DomainObjectSet<EmscriptenModule> = objects.domainObjectSet(EmscriptenModule::class.java)

    /** Adds a module: its CMake project in [directory] under [nativeRoot], building the target [output]. */
    fun module(directory: String, output: String, displayName: String = directory) {
        modules.add(EmscriptenModule(directory, output, displayName))
    }

    /**
     * Adds every module [manifest] lists, one `directory|output|display name` line each (`#` comments and blank
     * lines are skipped). A script can read the same manifest, so the build and a bundle check cannot drift.
     */
    fun modulesFrom(manifest: RegularFile) {
        val text = providers.fileContents(manifest).asText.get()
        modules.addAll(parseEmscriptenManifest(text, manifest.asFile.name))
    }
}

/**
 * Builds native C/C++ modules to WebAssembly with Emscripten for a browser app (`sage.js.app`) and puts each
 * module's `.js` loader and `.wasm` into the app's resources, so the bundle serves them at `/wasm/`.
 *
 * Per module: `configure<Dir>Wasm` (`emcmake cmake`) and `build<Dir>Wasm` (`emmake make`); for the app:
 * `checkEmsdk` and `copyEmulatorWasm`. The webpack tasks depend on the copy; the executable sync tasks only run
 * after it, so a plain compile never needs the SDK; `jsProcessResources` depends on it when a bundle or the dev
 * server is requested.
 *
 * `build<Dir>Wasm` is Gradle's own `Exec`, cacheable, with no action added by any plugin or script. Gradle keys a
 * task's actions by the classloader that holds them, so an action from this plugin or from the app's build script
 * would change the cache key with every SAGE bump or script edit and rebuild every module. The key holds only the
 * relative command line, the module's and the shared sources (relative paths and contents) and the SDK version
 * pin: no absolute path, so every machine shares entries. The validation lives in `checkEmsdk` and the configure
 * tasks, which the build task depends on.
 */
class SageJsEmscriptenPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            val emscripten = extensions.create<SageJsEmscriptenExtension>("sageJsEmscripten")
            emscripten.emsdk.convention(
                providers.gradleProperty(EMSDK_PROPERTY).orElse(providers.environmentVariable(EMSDK_ENVIRONMENT)),
            )
            emscripten.resourcesDirectory.convention(layout.projectDirectory.dir("src/jsMain/resources/wasm"))
            // A value, not a convention: Gradle drops a convention on the first add() to the property.
            emscripten.bundleTaskNameParts.set(BUNDLE_TASK_NAME_PARTS)

            val checkEmsdk = tasks.register("checkEmsdk", CheckEmsdk::class.java) {
                group = WASM_GROUP
                description = "Fails when the Emscripten SDK the WASM modules need is missing. The web bundle " +
                    "cannot be assembled without it."
                emsdk.set(emscripten.emsdk)
            }
            val copy = tasks.register("copyEmulatorWasm", Copy::class.java) {
                group = WASM_GROUP
                description = "Copies every built WASM module's .js and .wasm into the app's resources, so the " +
                    "bundle serves them at /wasm/."
                dependsOn(checkEmsdk)
                into(emscripten.resourcesDirectory)
            }
            emscripten.modules.all { registerModule(emscripten, this, checkEmsdk, copy) }

            // Matched by name: the Kotlin/JS plugin registers these tasks after this plugin is applied. The executable
            // sync tasks are also in the plain compile graph, so they only order after the copy.
            tasks.named { it in WEBPACK_TASKS }.configureEach { dependsOn(copy) }
            tasks.named { it in EXECUTABLE_SYNC_TASKS }.configureEach { mustRunAfter(copy) }
            // jsProcessResources reads the resources the copy writes, which Gradle rejects without a dependency. Only
            // when a bundle or the dev server is requested, so a plain compileKotlinJs does not need the SDK.
            val requested = gradle.startParameter.taskNames.toList()
            val copyWhenBundling = emscripten.bundleTaskNameParts.map { parts ->
                if (requested.any { name -> parts.any(name::contains) }) listOf(copy) else emptyList()
            }
            tasks.named { it == "jsProcessResources" }.configureEach { dependsOn(copyWhenBundling) }
        }
    }

    private fun Project.registerModule(
        emscripten: SageJsEmscriptenExtension,
        module: EmscriptenModule,
        checkEmsdk: TaskProvider<CheckEmsdk>,
        copy: TaskProvider<Copy>,
    ) {
        val moduleBuildDirectory = layout.buildDirectory.dir("wasm/${module.directory}")
        val moduleSources = emscripten.nativeRoot.dir(module.directory)

        val configure = tasks.register("configure${module.taskSuffix}Wasm", ConfigureEmscriptenModule::class.java) {
            group = WASM_GROUP
            description = "Configures the Emscripten build of ${module.displayName}. Needs \$$EMSDK_ENVIRONMENT or " +
                "-P$EMSDK_PROPERTY."
            dependsOn(checkEmsdk)
            emsdk.set(emscripten.emsdk)
            sourceDirectory.set(moduleSources)
            sources.from(moduleSources, emscripten.sharedSources)
            cmakeArguments.set(EMSCRIPTEN_CMAKE_ARGUMENTS)
            sdkVersionFile.set(emscripten.sdkVersionFile)
            buildDirectory.set(moduleBuildDirectory)
            cmakeCache.set(moduleBuildDirectory.map { it.file("CMakeCache.txt") })
        }

        // Gradle's Exec with no added action: see the class documentation. Everything here is configuration.
        val build = tasks.register("build${module.taskSuffix}Wasm", Exec::class.java) {
            group = WASM_GROUP
            description = "Builds ${module.output}.wasm and ${module.output}.js (${module.displayName}) with Emscripten."
            dependsOn(configure)
            val buildDirectory = moduleBuildDirectory.get().asFile
            inputs.dir(moduleSources).withPropertyName("moduleSources").withPathSensitivity(PathSensitivity.RELATIVE)
            inputs.files(emscripten.sharedSources).withPropertyName("sharedSources").withPathSensitivity(PathSensitivity.RELATIVE)
            // The configure task's arguments shape what make builds, so they are part of this key too.
            inputs.property("cmakeArguments", EMSCRIPTEN_CMAKE_ARGUMENTS)
            inputs.file(emscripten.sdkVersionFile).withPropertyName("sdkVersion")
                .withPathSensitivity(PathSensitivity.RELATIVE).optional()
            outputs.file(File(buildDirectory, "${module.output}.wasm")).withPropertyName("wasm")
            outputs.file(File(buildDirectory, "${module.output}.js")).withPropertyName("loader")
            outputs.cacheIf("the .wasm and .js depend only on the declared inputs") { true }
            // The command runs from the project directory on a relative path and finds the SDK through $EMSDK, which
            // is not an input: the key holds no absolute path.
            workingDir(projectDir)
            environment(EMSDK_ENVIRONMENT, emscripten.emsdk.getOrElse(EMSDK_MISSING))
            commandLine(
                "bash",
                "-c",
                "source \"\$$EMSDK_ENVIRONMENT/emsdk_env.sh\" >/dev/null 2>&1 && " +
                    "emmake make -C '${buildDirectory.relativeTo(projectDir).invariantSeparatorsPath}' -j",
            )
        }

        copy.configure {
            dependsOn(build)
            from(moduleBuildDirectory) { include("${module.output}.js", "${module.output}.wasm") }
            // A copy that copied nothing would otherwise succeed. Captures only values: configuration-cache safe.
            val targetDirectory = destinationDir
            val expected = listOf("${module.output}.js", "${module.output}.wasm")
            doLast {
                val missing = expected.filterNot { File(targetDirectory, it).isFile }
                check(missing.isEmpty()) { "WASM copy incomplete in $targetDirectory; missing: ${missing.joinToString()}" }
            }
        }
    }
}

private const val WASM_GROUP = "wasm"

private val WEBPACK_TASKS = setOf("jsBrowserProductionWebpack", "jsBrowserDevelopmentWebpack")

/** The run tasks are named whole: a part like `Run` would match unrelated tasks. */
private val BUNDLE_TASK_NAME_PARTS =
    setOf("Webpack", "Distribution", "jsBrowserDevelopmentRun", "jsBrowserProductionRun")

private val EXECUTABLE_SYNC_TASKS = setOf("jsProductionExecutableCompileSync", "jsDevelopmentExecutableCompileSync")
