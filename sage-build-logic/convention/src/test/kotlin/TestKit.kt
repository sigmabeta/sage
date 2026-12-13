/** The system property naming the Maven Central mirror init script; the convention's build script sets it. */
internal const val MAVEN_MIRROR_INIT_PROPERTY = "sage.test.mavenMirrorInit"

/**
 * The arguments that give a TestKit build the Maven Central mirror CI uses: `--init-script <path>` when
 * [MAVEN_MIRROR_INIT_PROPERTY] names a script, nothing otherwise. A TestKit build has its own Gradle user home, so
 * it never loads the init scripts in the outer build's `init.d`. Read on every call, so a test can set the property.
 */
internal fun mavenMirrorArguments(): Array<String> {
    val path = System.getProperty(MAVEN_MIRROR_INIT_PROPERTY).orEmpty()
    return if (path.isBlank()) emptyArray() else arrayOf("--init-script", path)
}
