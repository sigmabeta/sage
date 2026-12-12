package net.sigmabeta.sage.analytics.http

import net.sigmabeta.sage.appinfo.AppInfo
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class AnalyticsHttpConfigTest {
    private fun config(
        token: String,
        resourceAttributes: Map<String, TelemetryValue> = emptyMap(),
    ) = AnalyticsHttpConfig(
        endpoint = "https://collector.example/v1/logs",
        token = token,
        installId = "install-1",
        serviceName = "demo",
        appInfo = AppInfo(isDebug = false, versionName = "1", versionCode = 1, buildTimeMs = null, buildBranch = "b"),
        consent = { true },
        resourceAttributes = resourceAttributes,
    )

    @Test
    fun `toString masks the token`() {
        val text = config(token = "s3cr3t-value").toString()

        assertFalse(text.contains("s3cr3t-value"), text)
        assertContains(text, "token=***")
        assertContains(text, "endpoint=https://collector.example/v1/logs")
    }

    @Test
    fun `toString says when the token is blank`() {
        assertContains(config(token = " ").toString(), "token=<blank>")
    }

    @Test
    fun `toString lists the resource attribute keys, never their values`() {
        val text = config(
            token = "s3cr3t-value",
            resourceAttributes = linkedMapOf(
                "session.id" to TelemetryValue.Text("s3cr3t-session"),
                "device.model" to TelemetryValue.Text("s3cr3t-device"),
            ),
        ).toString()

        assertContains(text, "resourceAttributes=[session.id, device.model]")
        assertFalse(text.contains("s3cr3t-session"), text)
        assertFalse(text.contains("s3cr3t-device"), text)
        assertFalse(text.contains("s3cr3t-value"), text)
    }
}
