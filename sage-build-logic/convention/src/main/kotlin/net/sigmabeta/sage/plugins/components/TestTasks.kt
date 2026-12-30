package net.sigmabeta.sage.plugins.components

import org.gradle.api.Project
import org.gradle.api.tasks.testing.AbstractTestTask
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.kotlin.dsl.withType

/**
 * The defaults for every test task the library conventions set up: [Test] runs share the CPUs, and
 * every [AbstractTestTask] (JVM and Kotlin/JS tests) prints a failed test's full message, its causes
 * and its stack trace. Gradle's default `TRUNCATE` filter drops the runner frames below the test
 * method, so no Gradle or JUnit engine frames are shown; only failures are logged, so passing and
 * skipped tests add no lines. A module's own `testLogging` block still overrides these defaults.
 */
internal fun Project.configureTestTasks() {
    tasks.withType<Test>().configureEach {
        maxParallelForks = (Runtime.getRuntime().availableProcessors() / 3).coerceAtLeast(1)
    }
    tasks.withType<AbstractTestTask>().configureEach {
        testLogging {
            exceptionFormat = TestExceptionFormat.FULL
            showExceptions = true
            showCauses = true
            showStackTraces = true
        }
    }
}
