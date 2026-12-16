package net.sigmabeta.sage.igdb

// String.prototype.normalize is standard in every supported browser and Node.
internal actual fun compatibilityDecomposed(text: String): String = text.asDynamic().normalize("NFKD") as String
