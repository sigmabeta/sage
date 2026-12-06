import com.gradle.develocity.agent.gradle.DevelocityConfiguration
import com.gradle.develocity.agent.gradle.DevelocityPlugin
import org.gradle.api.initialization.Settings
import org.gradle.api.logging.Logging
import org.gradle.caching.http.HttpBuildCache
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.remote
import javax.inject.Inject

/**
 * `sageSettings { }` in an app's settings script. Everything here is off until the app calls it, except the
 * remote build cache, which `sage.settings` also turns on by itself when `GRADLE_CACHE_URL` or the
 * `sage.buildCache.url` property names one.
 */
abstract class SageSettingsExtension @Inject constructor(private val settings: Settings) {
    private val isCi: Boolean
        get() = settings.providers.environmentVariable("CI").isPresent

    /**
     * Accepts the terms of the free public Build Scan service (scans.gradle.com) and publishes every CI
     * build there. A published scan is readable by anyone who has its link and shows the build's tasks,
     * dependencies and console output, so a private repository should not call this.
     *
     * A local build publishes nothing unless it is run with `--scan`.
     */
    fun publishBuildScansOnCi() {
        val isCi = isCi
        settings.apply<DevelocityPlugin>()
        settings.configure<DevelocityConfiguration> {
            buildScan {
                termsOfUseUrl.set("https://gradle.com/help/legal-terms-of-use")
                termsOfUseAgree.set("yes")
                publishing.onlyIf { isCi }
                if (isCi) tag("CI")
            }
        }
    }

    /**
     * The remote cache URL the environment configures: `GRADLE_CACHE_URL`, else the `sage.buildCache.url`
     * Gradle property (for a developer's `~/.gradle/gradle.properties`). Blank counts as unset.
     */
    private val configuredUrl: String?
        get() = settings.providers.environmentVariable(CACHE_URL_VARIABLE).orNull?.takeIf(String::isNotBlank)
            ?: settings.providers.gradleProperty(CACHE_URL_PROPERTY).orNull?.takeIf(String::isNotBlank)

    /** What `sage.settings` does when applied: the remote cache, if the environment names one. */
    internal fun remoteBuildCacheFromConfiguration() {
        configuredUrl?.let(::useRemoteBuildCache)
    }

    /**
     * Reads the HTTP build cache at [url] anonymously. Only CI pushes, and only with a write password in
     * `GRADLE_CACHE_PASSWORD`; `GRADLE_CACHE_USER` is optional, and unset or blank means `ci`.
     *
     * Not needed when `GRADLE_CACHE_URL` or `sage.buildCache.url` is set: the plugin then sets the cache up
     * itself. When one of them is set, it wins over [url], so the URL can move without a code change.
     */
    fun remoteBuildCache(url: String) {
        val configured = configuredUrl
        if (configured != null) {
            logger.info("sageSettings.remoteBuildCache(url): using the configured cache URL instead of the argument.")
        }
        useRemoteBuildCache(configured ?: url)
    }

    private fun useRemoteBuildCache(url: String) {
        val password = settings.providers.environmentVariable("GRADLE_CACHE_PASSWORD")
        val user = settings.providers.environmentVariable("GRADLE_CACHE_USER")
        val pushes = isCi && password.isPresent
        settings.buildCache.remote<HttpBuildCache> {
            setUrl(url)
            isPush = pushes
            if (pushes) {
                credentials {
                    username = user.getOrElse("").ifBlank { "ci" }
                    this.password = password.get()
                }
            }
        }
    }

    internal companion object {
        const val CACHE_URL_VARIABLE = "GRADLE_CACHE_URL"
        const val CACHE_URL_PROPERTY = "sage.buildCache.url"
        private val logger = Logging.getLogger(SageSettingsExtension::class.java)
    }
}
