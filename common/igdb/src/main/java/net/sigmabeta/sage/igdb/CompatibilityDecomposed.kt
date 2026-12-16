package net.sigmabeta.sage.igdb

import java.text.Normalizer

internal actual fun compatibilityDecomposed(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKD)
