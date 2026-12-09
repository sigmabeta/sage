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
 * The synthetic version: what every Android variant is versioned as unless [releaseVersioning] is on, and what
 * non-release variants always are. One constant means "not a release".
 */
const val SYNTHETIC_VERSION_CODE = 1
const val SYNTHETIC_VERSION_NAME = "0.0.0-dev"

/**
 * The standard version code of [platform] for the app-versioning plugin's `overrideVersionCode`. A class rather
 * than a lambda so the configuration cache stores it without capturing a build script.
 */
class StandardVersionCode(private val platform: AppPlatform) :
    (GitTag, ProviderFactory, VariantInfo) -> Int, Serializable {
    override fun invoke(gitTag: GitTag, providers: ProviderFactory, variant: VariantInfo): Int =
        AppVersioning.versionCode(
            AppVersioning.standardLayout(platform),
            gitTag.rawTagName,
            gitTag.commitsSinceLatestTag,
            providers,
        )

    private companion object {
        private const val serialVersionUID = 1L
    }
}

/** The standard version name, `<tag>.<commits since the tag>`, for the plugin's `overrideVersionName`. */
class StandardVersionName : (GitTag, ProviderFactory, VariantInfo) -> String, Serializable {
    override fun invoke(gitTag: GitTag, providers: ProviderFactory, variant: VariantInfo): String =
        AppVersioning.versionName(gitTag.rawTagName, gitTag.commitsSinceLatestTag)

    private companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * The versioning every SAGE Android app gets from `sage.android.app`: applies the app-versioning plugin and
 * sets, as conventions the module's own script can override:
 * - every variant gets the synthetic version, [SYNTHETIC_VERSION_CODE] and [SYNTHETIC_VERSION_NAME] from
 *   `defaultConfig`, unless [releaseVersioning] is on: a per-commit version would make R8 and lint-vital miss the
 *   build cache on every commit. The plugin's task still exists (`printAppVersionInfoForRelease` works) but nothing
 *   depends on it, so nothing reads git and a build with no tag, or no `.git`, succeeds;
 * - without the switch, a release variant built on a tag (`GITHUB_REF_TYPE=tag`) fails ([GuardReleaseVersion]);
 * - with [releaseVersioning] on, release variants take the standard layout's code (Android platform digit) and
 *   `<tag>.<commits>` name, and other variants keep the synthetic version;
 * - with it on, a release variant built where no tag is reachable (no tags, or a shallow clone) fails with a clear
 *   message instead of shipping the plugin's silent fallback of code 0 and an empty name;
 * - in a checkout whose `.git` is a file (a linked worktree), where the plugin would fail, its task is pointed at
 *   the checkout's git files ([gitCheckout], [useCheckout]); without git at all it fails with a message that says so.
 *
 * An app that applies the plugin itself, by id or by catalog alias, gets the same plugin instance (Gradle applies
 * a plugin once). An app with its own `appVersioning { }` block overrides these settings property by property,
 * because its block runs after the convention; without the switch, whatever the block says, every variant keeps
 * `defaultConfig`'s version.
 */
internal fun Project.configureStandardAppVersioning() {
    val release = releaseVersioning()
    val project = this

    // Without the switch, every variant keeps the version AGP gave it from the DSL (defaultConfig, or a flavour's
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
            if (!release && variant.buildType == RELEASE_BUILD_TYPE) project.guardReleaseVersion(variant.name)

            val taskName = generateTaskName(variant.name)
            if (taskName !in project.tasks.names) return@onVariants
            val versioning = project.extensions.getByType(AppVersioningExtension::class.java)
            val generate = project.tasks.named(taskName, GenerateAppVersionInfo::class.java)
            generate.configure { useCheckout(checkout, versioning) }

            if (!release) {
                // Undo the plugin's git version: the variant builds as the DSL versioned it.
                variant.outputs.zip(dslVersions.getValue(variant.name)).forEach { (output, version) ->
                    output.versionCode.set(version.first)
                    output.versionName.set(version.second)
                }
                return@onVariants
            }

            if (variant.buildType != RELEASE_BUILD_TYPE) return@onVariants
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

private const val RELEASE_BUILD_TYPE = "release"
