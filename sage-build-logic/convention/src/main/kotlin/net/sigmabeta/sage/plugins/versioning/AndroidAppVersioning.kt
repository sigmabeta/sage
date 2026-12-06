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

/** What a debug build (and any variant the plugin leaves alone) is versioned as. */
const val DEBUG_VERSION_CODE = 1
const val DEBUG_VERSION_NAME = "0.1.0"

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
 * - release variants take the standard layout's code (Android platform digit) and `<tag>.<commits>` name;
 * - other variants keep [DEBUG_VERSION_CODE] and [DEBUG_VERSION_NAME] from `defaultConfig`;
 * - a release variant built where no tag is reachable (no tags, or a shallow clone) fails with a clear message
 *   instead of shipping the plugin's silent fallback of code 0 and an empty name;
 * - in a checkout whose `.git` is a file (a linked worktree), where the plugin would fail, its task is pointed at
 *   the checkout's git files ([gitCheckout], [useCheckout]); without git at all it fails with a message that says so.
 *
 * An app that applies the plugin itself, by id or by catalog alias, gets the same plugin instance (Gradle applies
 * a plugin once). An app with its own `appVersioning { }` block overrides these settings property by property,
 * because its block runs after the convention.
 */
internal fun Project.configureStandardAppVersioning() {
    pluginManager.apply(APP_VERSIONING_PLUGIN_ID)

    extensions.configure<ApplicationExtension> {
        defaultConfig.versionCode = DEBUG_VERSION_CODE
        defaultConfig.versionName = DEBUG_VERSION_NAME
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
    val project = this

    // Registered after the plugin's own onVariants (it hooks the application plugin as soon as it is applied), so
    // this sees the generate task the plugin registered for each variant it versions, and its configure action
    // runs after the plugin's own.
    extensions.configure<ApplicationAndroidComponentsExtension> {
        onVariants(selector().all()) { variant ->
            val taskName = generateTaskName(variant.name)
            if (taskName !in project.tasks.names) return@onVariants
            val versioning = project.extensions.getByType(AppVersioningExtension::class.java)
            val generate = project.tasks.named(taskName, GenerateAppVersionInfo::class.java)
            generate.configure { useCheckout(checkout, versioning) }

            if (variant.buildType != RELEASE_BUILD_TYPE) return@onVariants
            val variantName = variant.name
            val code = generate.flatMap { it.versionCodeFile }.map { file ->
                checkReleaseVersionCode(file.asFile.readText().trim().toInt(), variantName)
            }
            variant.outputs.forEach { it.versionCode.set(code) }
        }
    }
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
