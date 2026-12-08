package net.sigmabeta.sage.plugins.emscripten

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.File
import javax.inject.Inject

/**
 * One native module built to WebAssembly: its CMake project in [directory] (relative to the extension's
 * `nativeRoot`), whose `EMSCRIPTEN` branch builds an executable target named [output] (Emscripten emits
 * `<output>.js` and `<output>.wasm`), and a [displayName] for task descriptions.
 */
data class EmscriptenModule(val directory: String, val output: String, val displayName: String) {
    init {
        require(directory.matches(MODULE_DIRECTORY)) {
            "Emscripten module directory '$directory' must be one path segment of letters, digits and '_': it " +
                "names the module's tasks (configure<Dir>Wasm, build<Dir>Wasm)."
        }
    }

    /** The suffix of the module's task names: `configure<taskSuffix>Wasm`, `build<taskSuffix>Wasm`. */
    val taskSuffix: String get() = directory.replaceFirstChar { it.uppercaseChar() }
}

private val MODULE_DIRECTORY = Regex("[A-Za-z0-9_]+")

/**
 * The arguments `emcmake cmake` configures every module with. `build*Wasm` takes them as an input, so a change
 * rebuilds the modules instead of leaving outputs built with the old ones.
 */
val EMSCRIPTEN_CMAKE_ARGUMENTS: List<String> = listOf("-DCMAKE_BUILD_TYPE=Release")

/** The Gradle property that names the Emscripten SDK; `$EMSDK` is read when it is absent. */
const val EMSDK_PROPERTY = "sage.js.emsdk"

/** The environment variable that names the Emscripten SDK. */
const val EMSDK_ENVIRONMENT = "EMSDK"

/** What `build*Wasm` puts in `$EMSDK` when no SDK is configured; `checkEmsdk` fails first, so it never runs. */
const val EMSDK_MISSING = "emsdk-not-found"

/**
 * The modules a manifest lists, one `directory|output|display name` line each. Blank lines and lines starting with
 * `#` are skipped. [source] names the manifest in error messages.
 */
fun parseEmscriptenManifest(text: String, source: String): List<EmscriptenModule> {
    val modules = text.lineSequence()
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { line ->
            val fields = line.split('|').map(String::trim)
            require(fields.size == 3 && fields.none(String::isEmpty)) {
                "$source: expected directory|output|display name, got '$line'"
            }
            EmscriptenModule(fields[0], fields[1], fields[2])
        }
        .toList()
    require(modules.isNotEmpty()) { "$source lists no modules." }
    return modules
}

/** The SDK directory [emsdk] names, or a failure that says what is missing and how to fix it. */
fun requireEmsdk(emsdk: String?): File {
    val path = emsdk?.takeIf(String::isNotBlank) ?: error(
        "Emscripten SDK not found. The web bundle needs the WASM modules: install emsdk and set " +
            "\$$EMSDK_ENVIRONMENT, or pass -P$EMSDK_PROPERTY=/path/to/emsdk. (Kotlin/JS compile tasks work without it.)",
    )
    val sdk = File(path)
    require(File(sdk, "emsdk_env.sh").isFile) {
        "$EMSDK_ENVIRONMENT=$path does not look like an emsdk checkout (no emsdk_env.sh)."
    }
    require(File(sdk, "upstream/emscripten/emcc").isFile) {
        "emsdk at $path has no activated compiler (upstream/emscripten/emcc); run " +
            "`./emsdk install <version> && ./emsdk activate <version>`."
    }
    return sdk
}

/** Fails, when it runs, unless the configured Emscripten SDK exists and has an activated compiler. */
abstract class CheckEmsdk : DefaultTask() {
    /** The SDK directory, absent when none is configured. */
    @get:Internal
    abstract val emsdk: Property<String>

    @TaskAction
    fun check() {
        requireEmsdk(emsdk.orNull)
    }
}

/**
 * Runs `emcmake cmake` for one module into [buildDirectory]. Not cacheable: its declared output is only
 * `CMakeCache.txt`, and restoring that without the generated Makefiles would break `emmake make`.
 */
abstract class ConfigureEmscriptenModule @Inject constructor(private val execOperations: ExecOperations) : DefaultTask() {
    /** The SDK directory, absent when none is configured. An input, so a different SDK configures again. */
    @get:Input
    @get:Optional
    abstract val emsdk: Property<String>

    /** The module's CMake project. */
    @get:Internal
    abstract val sourceDirectory: DirectoryProperty

    /**
     * The module's directory and the shared sources. All of it, not only the CMake files: a CMake project that globs
     * its sources must configure again when a source file is added or removed.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    /** The arguments passed to `emcmake cmake`; [EMSCRIPTEN_CMAKE_ARGUMENTS] by default. */
    @get:Input
    abstract val cmakeArguments: ListProperty<String>

    /** The pinned SDK version, so a compiler bump configures again. */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sdkVersionFile: RegularFileProperty

    /** CMake's build directory for the module. */
    @get:Internal
    abstract val buildDirectory: DirectoryProperty

    @get:OutputFile
    abstract val cmakeCache: RegularFileProperty

    @TaskAction
    fun configureModule() {
        val sdk = requireEmsdk(emsdk.orNull)
        val build = buildDirectory.get().asFile.apply { mkdirs() }
        val source = sourceDirectory.get().asFile
        val arguments = cmakeArguments.get().joinToString(" ") { "'${it.replace("'", "'\\''")}'" }
        execOperations.exec {
            commandLine(
                "bash",
                "-c",
                "source '${File(sdk, "emsdk_env.sh").absolutePath}' >/dev/null 2>&1 && " +
                    "emcmake cmake -B '${build.absolutePath}' -S '${source.absolutePath}' $arguments",
            )
        }
    }
}
