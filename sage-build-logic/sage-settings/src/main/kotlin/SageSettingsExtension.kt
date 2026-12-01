import com.gradle.develocity.agent.gradle.DevelocityConfiguration
import com.gradle.develocity.agent.gradle.DevelocityPlugin
import org.gradle.api.initialization.Settings
import org.gradle.caching.http.HttpBuildCache
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.remote
import javax.inject.Inject

/** `sageSettings { }` in an app's settings script. Everything here is off until the app calls it. */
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
     * Reads the HTTP build cache at [url] anonymously. Only CI pushes, and only with a write password in
     * `GRADLE_CACHE_PASSWORD`; `GRADLE_CACHE_USER` is optional, and unset or blank means `ci`.
     */
    fun remoteBuildCache(url: String) {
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
}
