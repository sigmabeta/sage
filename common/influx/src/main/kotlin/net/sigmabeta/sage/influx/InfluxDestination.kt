package net.sigmabeta.sage.influx

import java.net.URLEncoder

/**
 * An InfluxDB 2 organization and bucket at [url] (`http://host:8086`, a trailing `/` allowed). It never holds a
 * token: the transport reads that from a file at each request. The endpoints carry no secret, so they may be
 * shown in diagnostics.
 */
data class InfluxDestination(val url: String, val org: String, val bucket: String) {
    /** `<url>/api/v2/write?org=…&bucket=…&precision=<precision>`. */
    fun writeEndpoint(precision: String = "ns"): String =
        base() + "/api/v2/write?org=" + encode(org) + "&bucket=" + encode(bucket) + "&precision=" + encode(precision)

    /** `<url>/api/v2/query?org=…`, for Flux queries. */
    fun queryEndpoint(): String = base() + "/api/v2/query?org=" + encode(org)

    /** `<url>/api/v2/delete?org=…&bucket=…`. */
    fun deleteEndpoint(): String = base() + "/api/v2/delete?org=" + encode(org) + "&bucket=" + encode(bucket)

    private fun base(): String = url.trimEnd('/')

    private fun encode(text: String): String = URLEncoder.encode(text, Charsets.UTF_8)
}
