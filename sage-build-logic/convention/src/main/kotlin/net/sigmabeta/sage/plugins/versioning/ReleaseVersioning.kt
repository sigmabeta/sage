package net.sigmabeta.sage.plugins.versioning

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/** The environment variable that, set to `true`, versions Android release variants from git. */
const val RELEASE_VERSIONING_ENV = "SAGE_RELEASE"

/** The Gradle property that, set to `true`, versions Android release variants from git. */
const val RELEASE_VERSIONING_PROPERTY = "sage.versioning.release"

/** The environment variable GitHub Actions sets to `tag` in a run for a tag push. */
const val GITHUB_REF_TYPE_ENV = "GITHUB_REF_TYPE"

/**
 * Whether this build versions Android release variants from git: [RELEASE_VERSIONING_ENV] or
 * [RELEASE_VERSIONING_PROPERTY] is exactly `true`. Anything else, or neither set, is off, and every variant keeps the
 * synthetic version ([SYNTHETIC_VERSION_CODE], [SYNTHETIC_VERSION_NAME]).
 *
 * Off by default because a per-commit version makes R8 and lint-vital miss the build cache on every commit; only a
 * release workflow sets it. Both are read through [Project.getProviders], so the configuration cache tracks them.
 */
fun Project.releaseVersioning(): Boolean =
    providers.environmentVariable(RELEASE_VERSIONING_ENV).orNull == SWITCH_ON ||
        providers.gradleProperty(RELEASE_VERSIONING_PROPERTY).orNull == SWITCH_ON

/** `guardReleaseVersionForRelease` for the `release` variant. */
fun guardReleaseVersionTaskName(variantName: String): String =
    "guardReleaseVersionFor" + variantName.replaceFirstChar(Char::uppercaseChar)

/**
 * Fails a release variant's build on a tag (`GITHUB_REF_TYPE=tag`) when [releaseVersioning] is off, since it would
 * ship [SYNTHETIC_VERSION_NAME]. `sage.android.app` registers one per release variant, and the variant's
 * `pre<Variant>Build` depends on it, so only a build that builds the release variant runs it. The variable is read when
 * the task runs, never while configuring; the task has no outputs, so it runs every time.
 */
@DisableCachingByDefault(because = "A check with no outputs")
abstract class GuardReleaseVersion : DefaultTask() {
    @get:Input
    @get:Optional
    abstract val refType: Property<String>

    @get:Input
    abstract val variantName: Property<String>

    @TaskAction
    fun guard() {
        if (refType.orNull == "tag") {
            throw GradleException(releaseOnTagMessage(variantName.get()))
        }
    }
}

/** The tag guard's failure for [variantName]. */
fun releaseOnTagMessage(variantName: String): String =
    "SAGE: building the $variantName variant on a tag without $RELEASE_VERSIONING_ENV=true would ship version " +
        "$SYNTHETIC_VERSION_NAME. Set $RELEASE_VERSIONING_ENV=true in the release workflow."

private const val SWITCH_ON = "true"
