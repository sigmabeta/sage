package net.sigmabeta.sage.plugins.versioning

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import io.github.reactivecircus.appversioning.AppVersioningExtension
import io.github.reactivecircus.appversioning.GitTag
import io.github.reactivecircus.appversioning.VariantInfo
import io.github.reactivecircus.appversioning.tasks.GenerateAppVersionInfo
import org.gradle.api.Project
import org.gradle.api.provider.ProviderFactory
import org.gradle.kotlin.dsl.configure
import java.io.Serializable

/** The app-versioning plugin's id; `sage.android.app` applies it. */
const val APP_VERSIONING_PLUGIN_ID = "io.github.reactivecircus.app-versioning"

/**
 * The synthetic version: what every Android variant is versioned as in [VersioningMode.Dev], and what non-release
 * variants always are. One constant means "not a release". Desktop and web dev builds take it too ([AppVersion.DEV]).
 */
const val SYNTHETIC_VERSION_CODE = 1
const val SYNTHETIC_VERSION_NAME = "0.0.0-dev"

/**
 * The standard version code of [platform] for the app-versioning plugin's `overrideVersionCode`. Fails, as every
 * platform's release does, unless HEAD is exactly on a strict `X.Y.Z` tag ([checkReleaseTag]) that the layout can
 * pack. A class rather than a lambda so the configuration cache stores it without capturing a build script.
 */
class StandardVersionCode(private val platform: AppPlatform) :
    (GitTag, ProviderFactory, VariantInfo) -> Int, Serializable {
    override fun invoke(gitTag: GitTag, providers: ProviderFactory, variant: VariantInfo): Int {
        checkReleaseTag(gitTag.rawTagName, gitTag.commitsSinceLatestTag)
        return packReleaseTag(gitTag.rawTagName) {
            AppVersioning.versionCode(
                AppVersioning.standardLayout(platform),
                gitTag.rawTagName,
                gitTag.commitsSinceLatestTag,
                providers,
            )
        }
    }

    private companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * The standard release version name for the plugin's `overrideVersionName`: the tag itself, `3.1.0`. Fails like
 * [StandardVersionCode] unless HEAD is exactly on a strict `X.Y.Z` tag.
 */
class StandardVersionName : (GitTag, ProviderFactory, VariantInfo) -> String, Serializable {
    override fun invoke(gitTag: GitTag, providers: ProviderFactory, variant: VariantInfo): String =
        checkReleaseTag(gitTag.rawTagName, gitTag.commitsSinceLatestTag)

    private companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * The versioning every SAGE Android app gets from `sage.android.app`: applies the app-versioning plugin and
 * sets, as conventions the module's own script can override, per [VersioningMode]:
 * - [VersioningMode.Dev]: every variant gets the synthetic version, [SYNTHETIC_VERSION_CODE] and
 *   [SYNTHETIC_VERSION_NAME] from `defaultConfig`: a per-commit version would make R8 and lint-vital miss the build
 *   cache on every commit. The plugin's task still exists (`printAppVersionInfoForRelease` works) but nothing
 *   depends on it, so nothing reads git and a build with no tag, or no `.git`, succeeds. A release variant built on a
 *   tag (`GITHUB_REF_TYPE=tag`) fails ([GuardReleaseVersion]);
 * - [VersioningMode.Nightly]: nothing reads git either. Release-build-type variants take the nightly name (`YYMMDD`)
 *   and code (`YYMMDD * 10 + 1`), and `.nightly` appended to their applicationId, so a nightly installs beside the
 *   release app. Other variants keep the synthetic version and their id;
 * - [VersioningMode.Release]: the plugin reads only [RELEASE_TAG_GLOB] tags (`tagFilter`), and release variants take
 *   the standard layout's code (Android platform digit) and the bare tag as name; other variants keep the synthetic
 *   version. A release variant fails unless HEAD is exactly on a strict `X.Y.Z` tag ([checkReleaseTag]), and where no
 *   tag is reachable (no tags, or a shallow clone) it fails with a clear message instead of shipping the plugin's
 *   silent fallback of code 0 and an empty name;
 * - in a checkout whose `.git` is a file (a linked worktree), where the plugin would fail, its task is pointed at
 *   the checkout's git files ([gitCheckout], [useCheckout]); without git at all it fails with a message that says so.
 *
 * An app that applies the plugin itself, by id or by catalog alias, gets the same plugin instance (Gradle applies
 * a plugin once). An app with its own `appVersioning { }` block overrides these settings property by property,
 * because its block runs after the convention; outside a release, whatever the block says, every variant keeps
 * `defaultConfig`'s version (or the nightly one).
 */
internal fun Project.configureStandardAppVersioning() {
    val mode = versioningMode()
    val release = mode == VersioningMode.Release
    val nightly = (mode as? VersioningMode.Nightly)?.let { nightlyAppVersion(it.date, AppPlatform.Android) }
    val project = this

    // Outside a release, every variant keeps the version AGP gave it from the DSL (defaultConfig, or a flavour's
    // own). Read here, in a callback registered before the plugin's, so the plugin's override can be undone below.
    val dslVersions = mutableMapOf<String, List<Pair<Int?, String?>>>()
    if (!release) {
        extensions.configure<ApplicationAndroidComponentsExtension> {
            onVariants(selector().all()) { variant ->
                dslVersions[variant.name] = variant.outputs.map { it.versionCode.orNull to it.versionName.orNull }
            }
        }
    }

    pluginManager.apply(APP_VERSIONING_PLUGIN_ID)

    extensions.configure<ApplicationExtension> {
        defaultConfig.versionCode = SYNTHETIC_VERSION_CODE
        defaultConfig.versionName = SYNTHETIC_VERSION_NAME
    }

    extensions.configure<AppVersioningExtension> {
        releaseBuildOnly.set(true)
        tagFilter.set(RELEASE_TAG_GLOB)
        overrideVersionCode(StandardVersionCode(AppPlatform.Android))
        overrideVersionName(StandardVersionName())
    }

    // The plugin's task is cacheable but reads the branch variables without declaring them, so a build of the
    // same commit on another branch would reuse a code with the wrong branch digit, from the build cache or as
    // up to date. Declaring them makes the branch part of the task's inputs.
    tasks.withType(GenerateAppVersionInfo::class.java).configureEach {
        AppVersioning.STANDARD_BRANCH_VARIABLES.forEach { name ->
            inputs.property("branchVariable.$name", providers.environmentVariable(name).orElse(""))
        }
    }

    val checkout = gitCheckout(isolated.rootProject.projectDirectory.asFile)

    // Registered after the plugin's own onVariants (it hooks the application plugin as soon as it is applied), so
    // this sees the generate task the plugin registered for each variant it versions, and its configure action
    // runs after the plugin's own.
    extensions.configure<ApplicationAndroidComponentsExtension> {
        onVariants(selector().all()) { variant ->
            val releaseBuildType = variant.buildType == RELEASE_BUILD_TYPE
            if (mode == VersioningMode.Dev && releaseBuildType) project.guardReleaseVersion(variant.name)
            // A nightly is a separate app: it installs beside the release instead of over it.
            if (nightly != null && releaseBuildType) {
                variant.applicationId.set(variant.applicationId.get() + NIGHTLY_APPLICATION_ID_SUFFIX)
            }

            val taskName = generateTaskName(variant.name)
            val generate = if (taskName in project.tasks.names) {
                val versioning = project.extensions.getByType(AppVersioningExtension::class.java)
                project.tasks.named(taskName, GenerateAppVersionInfo::class.java).also { task ->
                    task.configure { useCheckout(checkout, versioning) }
                }
            } else {
                null
            }

            if (!release) {
                // Undo the plugin's git version: the variant builds as the DSL versioned it, or as the nightly.
                variant.outputs.zip(dslVersions.getValue(variant.name)).forEach { (output, version) ->
                    if (nightly != null && releaseBuildType) {
                        output.versionCode.set(nightly.code)
                        output.versionName.set(nightly.name)
                    } else {
                        output.versionCode.set(version.first)
                        output.versionName.set(version.second)
                    }
                }
                return@onVariants
            }

            if (generate == null || !releaseBuildType) return@onVariants
            val variantName = variant.name
            val code = generate.flatMap { it.versionCodeFile }.map { file ->
                checkReleaseVersionCode(file.asFile.readText().trim().toInt(), variantName)
            }
            variant.outputs.forEach { it.versionCode.set(code) }
        }
    }
}

/**
 * Registers [GuardReleaseVersion] for the release [variantName] and makes the variant's `pre<Variant>Build` depend on
 * it, so it runs only when something builds that variant.
 */
private fun Project.guardReleaseVersion(variantName: String) {
    val guard = tasks.register(guardReleaseVersionTaskName(variantName), GuardReleaseVersion::class.java) {
        group = "verification"
        description = "Fails the $variantName build on a tag without $RELEASE_VERSIONING_ENV=true."
        this.variantName.set(variantName)
        refType.set(providers.environmentVariable(GITHUB_REF_TYPE_ENV))
    }
    val preBuild = "pre" + variantName.replaceFirstChar(Char::uppercaseChar) + "Build"
    tasks.named { it == preBuild }.configureEach { dependsOn(guard) }
}

internal fun generateTaskName(variantName: String): String =
    GenerateAppVersionInfo.TASK_NAME_PREFIX + "For" + variantName.replaceFirstChar(Char::uppercaseChar)

/** [code] for the release [variantName], unless it is the plugin's no-tag fallback of 0. */
fun checkReleaseVersionCode(code: Int, variantName: String): Int {
    check(code != GenerateAppVersionInfo.VERSION_CODE_FALLBACK) {
        "The $variantName build has no version: no git tag is reachable from HEAD. A release is versioned from " +
            "its latest tag, so build it from a clone with its tags (in CI, check out with full history and " +
            "tags, e.g. actions/checkout with fetch-depth: 0), or tag the commit."
    }
    return code
}

/** What a nightly appends to a release variant's applicationId. */
const val NIGHTLY_APPLICATION_ID_SUFFIX = ".nightly"

private const val RELEASE_BUILD_TYPE = "release"
