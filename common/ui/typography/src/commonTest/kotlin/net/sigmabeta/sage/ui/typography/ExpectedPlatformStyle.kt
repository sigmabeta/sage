package net.sigmabeta.sage.ui.typography

import androidx.compose.ui.text.PlatformTextStyle

/** The platform style every slot is expected to carry on the platform running the tests. */
expect fun expectedPlatformStyle(): PlatformTextStyle?
