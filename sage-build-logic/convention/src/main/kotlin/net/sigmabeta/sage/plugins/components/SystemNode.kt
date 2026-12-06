package net.sigmabeta.sage.plugins.components

import org.gradle.api.Project
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsPlugin

/**
 * Makes this project's Kotlin/JS environment use the Node already on the machine instead of
 * downloading one, once the Kotlin/JS Node plugin is applied to it.
 *
 * The download adds project-level repositories for nodejs.org, which `FAIL_ON_PROJECT_REPOS` in
 * settings rejects. Each project's `NodeJsEnvSpec` defaults `download` to `true` and nothing at the
 * root can change that, so every JS project sets it itself.
 */
internal fun Project.useSystemNode() {
    plugins.withType<NodeJsPlugin> {
        extensions.getByType<NodeJsEnvSpec>().download.set(false)
    }
}
