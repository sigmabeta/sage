package net.sigmabeta.sage.testing.uitest

import java.io.File

internal actual fun platformArtifactDir(): File? = null

internal actual fun platformTestArgument(key: String): String? = System.getProperty(key)
