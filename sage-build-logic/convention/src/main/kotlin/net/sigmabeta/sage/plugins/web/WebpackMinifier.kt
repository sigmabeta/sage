package net.sigmabeta.sage.plugins.web

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * The `webpack.config.d` file name that [StageWebpackConfig] writes for the production bundle's terser options.
 * Webpack config files run in file-name order, and `00-` sorts before any app file, so the snippet runs first.
 */
const val WEBPACK_MINIFIER_FILE = "00-sage-production-minifier.js"

/**
 * Makes the production webpack bundle's terser step fast, for every app, with nothing for the app to do.
 *
 * Webpack's default terser `compress` options spend nearly all of a production bundle's time in
 * `collapse_vars`: sage-sample's generated production config takes 526s with the defaults and 26s with it
 * turned off. The bundle grows from 6.05 MB to 6.46 MB (1669 KB to 1706 KB gzipped). Only that option
 * changes; every other compress option, mangling, source maps and the CSS and HTML minimizers keep
 * webpack's defaults. The development bundle is untouched: only the production webpack task reads this.
 *
 * Webpack 5.110.3 and later take the JS minimizer's options from `optimization.minimizeOptions`, which also
 * feeds the CSS and HTML minimizers; earlier releases build a TerserPlugin into `optimization.minimizer`.
 * The snippet checks the resolved webpack's version and sets whichever that release reads.
 */
const val WEBPACK_MINIFIER_SNIPPET: String = """// SAGE, on production builds: webpack's default terser options dominate the bundle time.
// sage-sample's generated production config takes 526s with them and 26s with terser's
// `collapse_vars` turned off; the bundle goes 6.05 MB -> 6.46 MB (1669 KB -> 1706 KB gzipped).
// Only `collapse_vars` changes: every other compress option, mangling, source maps and the
// CSS/HTML minimizers stay at webpack's defaults.
;(function(config) {
  const compress = { passes: 2, collapse_vars: false };
  const version = require("webpack/package.json").version.split(".").map(Number);
  // webpack 5.110.3 added `optimization.minimizeOptions`, which also feeds the CSS and HTML
  // minimizers; earlier releases build the terser minimizer into `optimization.minimizer`.
  const usesMinimizeOptions = version[0] > 5 ||
    (version[0] === 5 && (version[1] > 110 || (version[1] === 110 && version[2] >= 3)));
  config.optimization = config.optimization || {};
  if (usesMinimizeOptions) {
    config.optimization.minimizeOptions = Object.assign({}, config.optimization.minimizeOptions, {
      javascript: { compress }
    });
  } else {
    const TerserPlugin = require("terser-webpack-plugin");
    config.optimization.minimizer = [new TerserPlugin({ terserOptions: { compress } })];
  }
})(config);
"""

/**
 * Stages [WEBPACK_MINIFIER_FILE] and the app's own `webpack.config.d` files into one directory, which the
 * production webpack task reads as its config directory. Kotlin/JS takes one config directory, so the snippet
 * and the app's files have to be merged outside the app's source tree rather than written next to them.
 */
@CacheableTask
abstract class StageWebpackConfig : DefaultTask() {
    /** The app's own `webpack.config.d` files; webpack runs them, in name order, after the snippet. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    @get:IgnoreEmptyDirectories
    abstract val appConfigs: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun stage() {
        val output = outputDirectory.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        File(output, WEBPACK_MINIFIER_FILE).writeText(WEBPACK_MINIFIER_SNIPPET)
        appConfigs.files.filter(File::isFile).forEach { it.copyTo(File(output, it.name)) }
    }
}
