package net.sigmabeta.sage.perfbench.device

import android.os.Build
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import net.sigmabeta.sage.perfbench.romFromLineageVersion
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals

/**
 * Probes the real device and reports its Android release and ROM through logcat and the
 * instrumentation status, so a device run shows what a result document will carry.
 */
@RunWith(AndroidJUnit4::class)
class DeviceFingerprintDeviceTest {
    @Test
    fun probesAndroidReleaseAndRom() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val environment = probeEnvironment(instrumentation.context.packageName)
        val line = "fingerprint android_release=${environment.androidRelease} rom=${environment.rom}"
        Log.i("SageBench", line)
        println(line)

        assertEquals(Build.VERSION.RELEASE, environment.androidRelease)
        val lineageVersion = UiDevice.getInstance(instrumentation)
            .executeShellCommand("getprop ro.lineage.version")
            .trim()
        assertEquals(romFromLineageVersion(lineageVersion), environment.rom)
    }
}
