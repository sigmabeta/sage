package net.sigmabeta.sage.plugins.components

import com.google.devtools.ksp.gradle.KspAATask
import org.gradle.api.Project
import org.gradle.api.tasks.CompileClasspathNormalizer
import org.gradle.kotlin.dsl.withType

/**
 * Makes a KSP task's compile classpath part of its inputs, in a module that applies KSP.
 *
 * KSP keeps the classpath itself out of its inputs and tracks a summary of each class instead, which it borrows from
 * kapt. The summary leaves out `kotlin.Metadata`, the only place that says whether a suspend function's result or a
 * type argument is nullable. A processor sees that, so without this a change to it leaves the generated code as it was:
 * up to date, or served from the build cache of a checkout that has the other version.
 *
 * Gradle's compile classpath normalization keeps that annotation and drops what no processor sees, such as function
 * bodies, so a change there still reuses the generated code. KSP doesn't know the input, so a change to it processes
 * the module's sources in full, which is needed: KSP would find no class in its summaries to process again.
 *
 * This matters for the JVM and Android targets only. For the others (JS, common metadata), whose libraries are klibs,
 * KSP takes the libraries' full content as an input itself, and this normalization, which reads only class files, adds
 * nothing.
 */
internal fun Project.configureKspClasspathKey() {
    pluginManager.withPlugin("com.google.devtools.ksp") {
        tasks.withType<KspAATask>().configureEach {
            inputs.files(kspConfig.libraries)
                .withPropertyName("sageKspCompileClasspath")
                .withNormalizer(CompileClasspathNormalizer::class.java)
        }
    }
}
