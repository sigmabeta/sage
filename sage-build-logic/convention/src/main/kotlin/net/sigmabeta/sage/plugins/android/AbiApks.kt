package net.sigmabeta.sage.plugins.android

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Project
import org.gradle.api.provider.Property

/** The ABIs every app split by [configureAbiApks] produces, in upload order. */
val SAGE_ABI_APK_ABIS: List<String> = listOf("arm64-v8a", "x86_64")

/**
 * Splits every variant into one APK per ABI in [SAGE_ABI_APK_ABIS], with no universal APK, when [abiApks] is true.
 * The value is read once the module's script has run, because the script sets it after the plugin is applied. When off,
 * the module's own `splits` block is left alone.
 */
internal fun Project.configureAbiApks(abiApks: Property<Boolean>) {
    extensions.getByType(ApplicationAndroidComponentsExtension::class.java).finalizeDsl { android ->
        abiApks.finalizeValue()
        if (!abiApks.get()) return@finalizeDsl
        android.splits.abi.apply {
            isEnable = true
            reset()
            include(*SAGE_ABI_APK_ABIS.toTypedArray())
            isUniversalApk = false
        }
    }
}
