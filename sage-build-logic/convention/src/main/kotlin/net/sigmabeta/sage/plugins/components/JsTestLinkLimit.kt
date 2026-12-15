package net.sigmabeta.sage.plugins.components

import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.kotlin.dsl.registerIfAbsent

/** The Gradle property that overrides how many Kotlin/JS test executables link at once. */
const val JS_TEST_LINK_PARALLELISM_PROPERTY = "sage.js.testLinkParallelism"

/** How many Kotlin/JS test executables link at once when the property is not set. */
const val DEFAULT_JS_TEST_LINK_PARALLELISM = 2

/** The name the [JsTestLinkLimit] service is registered under, once per build. */
const val JS_TEST_LINK_LIMIT_SERVICE = "sageJsTestLinkLimit"

/**
 * A build service that holds no state: its only job is its `maxParallelUsages`, which caps how many
 * Kotlin/JS test-executable link tasks run at once across every project in the build.
 *
 * Each link runs the whole-program IR backend and takes hundreds of megabytes to a few gigabytes of
 * the Kotlin daemon's heap, so a build with many JS modules and many Gradle workers can link enough
 * of them together to exhaust that heap, whatever `--max-workers` allows for everything else.
 */
abstract class JsTestLinkLimit : BuildService<BuildServiceParameters.None>

/**
 * Registers [JsTestLinkLimit] for this build, if no project has yet, with the limit from
 * [JS_TEST_LINK_PARALLELISM_PROPERTY], and returns it for the link tasks to declare with `usesService`.
 *
 * A blank property counts as unset. Anything other than a positive whole number fails the build at
 * configuration, rather than silently linking with no limit or the default.
 */
internal fun Project.jsTestLinkLimit(): Provider<JsTestLinkLimit> {
    val limit = jsTestLinkParallelism(providers.gradleProperty(JS_TEST_LINK_PARALLELISM_PROPERTY).orNull)
    return gradle.sharedServices.registerIfAbsent(JS_TEST_LINK_LIMIT_SERVICE, JsTestLinkLimit::class) {
        maxParallelUsages.set(limit)
    }
}

/** Parses the [JS_TEST_LINK_PARALLELISM_PROPERTY] value; `null` or blank means the default. */
internal fun jsTestLinkParallelism(value: String?): Int {
    if (value.isNullOrBlank()) return DEFAULT_JS_TEST_LINK_PARALLELISM
    val limit = value.trim().toIntOrNull()
    require(limit != null && limit > 0) {
        "$JS_TEST_LINK_PARALLELISM_PROPERTY must be a positive whole number of concurrent Kotlin/JS test links, " +
            "but was '$value'. Leave it unset for the default of $DEFAULT_JS_TEST_LINK_PARALLELISM."
    }
    return limit
}
