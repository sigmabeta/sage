package net.sigmabeta.sage.testing

/**
 * Lets a test draw with Compose, or make an `ImageBitmap`, without showing a window or a test scene; those set
 * Compose's desktop graphics up themselves. Does nothing on Android. A plain function to call from a test's set-up,
 * as often as needed. The test's module brings Compose UI.
 */
expect fun setUpSkiko()
