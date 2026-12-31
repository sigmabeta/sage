package net.sigmabeta.sage.library.screens

import android.os.Environment

actual fun defaultLibraryFolder(): String = Environment.getExternalStorageDirectory().absolutePath
