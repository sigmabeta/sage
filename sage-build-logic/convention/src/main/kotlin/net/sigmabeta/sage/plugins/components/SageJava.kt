package net.sigmabeta.sage.plugins.components

import org.gradle.api.JavaVersion
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/**
 * The Java level every convention compiles to: JVM, multiplatform, Android library, application and benchmark
 * modules alike. One level for all of them, because an Android module compiles against the JVM ones and D8 reads
 * their classes. Gradle itself, and anything that runs a JVM module's classes, needs a Java at least this new.
 *
 * The build logic's own level is set in its two build scripts, which cannot read this.
 */
internal object SageJava {
    val VERSION = JavaVersion.VERSION_25
    val JVM_TARGET = JvmTarget.JVM_25
}
