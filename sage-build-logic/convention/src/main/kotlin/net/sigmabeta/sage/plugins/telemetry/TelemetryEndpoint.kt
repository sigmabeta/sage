package net.sigmabeta.sage.plugins.telemetry

import org.gradle.api.DefaultTask
import org.gradle.api.Task
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ProviderFactory
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.security.MessageDigest

/** The environment variable that gives a build the collector's logs URL. */
const val TELEMETRY_URL_VARIABLE = "SAGE_TELEMETRY_BUILD_URL"

/** The environment variable that gives a build the collector's write token. */
const val TELEMETRY_TOKEN_VARIABLE = "SAGE_TELEMETRY_BUILD_TOKEN"

/**
 * The part of an app convention's extension (`sageAndroidApp`, `sageJsApp`, `sageDesktopApp`) that lets a build carry
 * a Telemetry endpoint.
 */
interface TelemetryEndpointSettings {
    /**
     * Whether the app carries the Telemetry endpoint and write token its build was given, in [TELEMETRY_URL_VARIABLE]
     * and [TELEMETRY_TOKEN_VARIABLE]. Off by default: the app then gets no task and no generated file. A build given
     * neither carries a blank endpoint, which sends nothing. There is no Gradle property for either value on purpose:
     * one line in a user-level `gradle.properties` would make every local build report.
     */
    val telemetryEndpoint: Property<Boolean>
}

/** Where a build reports its Telemetry: both values, or both blank. [toString] leaves the values out. */
class TelemetryEndpoint(val url: String, val token: String) {
    override fun toString(): String = "TelemetryEndpoint(${if (url.isEmpty()) "blank" else "set"})"
}

/** The endpoint of [url] and [token], failing when only one is set. The message names the variables, never a value. */
fun telemetryEndpoint(url: String, token: String): TelemetryEndpoint {
    check(url.isEmpty() || token.isNotEmpty()) { halfSet(set = TELEMETRY_URL_VARIABLE, missing = TELEMETRY_TOKEN_VARIABLE) }
    check(token.isEmpty() || url.isNotEmpty()) { halfSet(set = TELEMETRY_TOKEN_VARIABLE, missing = TELEMETRY_URL_VARIABLE) }
    return TelemetryEndpoint(url, token)
}

private fun halfSet(set: String, missing: String): String =
    "$set is set but $missing is not (or is blank). Set both to build an app that sends Telemetry, or neither."

/**
 * [variable] from the environment, trimmed, or blank when unset. GitHub Actions maps an undefined variable or secret
 * to an empty string, so blank and unset mean the same. Read when a task needs it, so a new value keeps the
 * configuration cache, whose entry holds only the variable's name.
 */
internal fun ProviderFactory.telemetryVariable(variable: String): Provider<String> =
    environmentVariable(variable).map { it.trim() }.orElse("")

/**
 * Writes the Telemetry endpoint and write token into one generated file, for the app to read at runtime.
 *
 * Not build-cached: the output holds the write token, and a remote cache would hand it to every reader of the cache,
 * when writing one small file is cheaper than a lookup anyway.
 */
@DisableCachingByDefault(because = "The output holds the write token, and writing it is cheaper than a cache lookup.")
abstract class GenerateTelemetryConfig : DefaultTask() {
    @get:Input
    abstract val url: Property<String>

    /** Not an input itself: Gradle keeps the text of a String input in its execution history. See [tokenFingerprint]. */
    @get:Internal
    abstract val token: Property<String>

    /** Stands in for [token] as the input, so the task reruns when the token changes and Gradle records only a hash. */
    @get:Input
    val tokenFingerprint: Provider<String>
        get() = token.map(::sha256)

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    /** The generated file's path under [outputDirectory]. */
    @Internal
    protected abstract fun getFilePath(): String

    /** The generated file's text. */
    protected abstract fun render(endpoint: TelemetryEndpoint): String

    @TaskAction
    fun generate() {
        val endpoint = telemetryEndpoint(url.get(), token.get())
        val directory = outputDirectory.get().asFile
        directory.deleteRecursively()
        val file = File(directory, getFilePath())
        file.parentFile.mkdirs()
        file.writeText(render(endpoint))
    }

    /** Takes both values from the environment. */
    internal fun fromEnvironment(providers: ProviderFactory) {
        url.set(providers.telemetryVariable(TELEMETRY_URL_VARIABLE))
        token.set(providers.telemetryVariable(TELEMETRY_TOKEN_VARIABLE))
    }

    /** Takes neither value, whatever the environment holds. */
    internal fun blank() {
        url.set("")
        token.set("")
    }
}

/**
 * Keeps this task's outputs out of the build cache while the build has a write token. For a cacheable task that copies
 * the generated file, or compiles it, into its own output.
 */
internal fun Task.doNotCacheTelemetryToken(providers: ProviderFactory) {
    val token = providers.telemetryVariable(TELEMETRY_TOKEN_VARIABLE)
    outputs.doNotCacheIf("the output holds the Telemetry write token") { token.get().isNotEmpty() }
}

private fun sha256(value: String): String =
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
