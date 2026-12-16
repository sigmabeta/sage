package net.sigmabeta.sage.localservice.server

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import net.sigmabeta.sage.localservice.ApiContract
import net.sigmabeta.sage.localservice.SseEvent
import net.sigmabeta.sage.localservice.SseFrameParser
import net.sigmabeta.sage.localservice.requireApiVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class LocalServiceServerTest {
    private val contract = ApiContract(versionHeader = "My-App-Api-Version", version = "2")

    @Test
    fun `every response carries the version header, unknown routes included`() = testApplication {
        install(ApiVersionHeader) { contract = this@LocalServiceServerTest.contract }
        routing { get("/v1/status") { call.respondText("ok") } }

        val ok = client.get("/v1/status")
        val missing = client.get("/v1/nope")

        assertEquals("2", ok.headers["My-App-Api-Version"])
        ok.requireApiVersion(contract)
        assertEquals(HttpStatusCode.NotFound, missing.status)
        assertEquals("2", missing.headers["My-App-Api-Version"])
    }

    @Test
    fun `the plugin needs a contract`() {
        val error = assertFails {
            testApplication {
                install(ApiVersionHeader)
                client.get("/")
            }
        }
        val causes = generateSequence(error) { it.cause }.toList()
        assertTrue(causes.any { it is IllegalArgumentException && it.message == "ApiVersionHeader needs a contract" })
    }

    @Test
    fun `an event stream writes frames the client parser reads back`() = testApplication {
        routing {
            get("/v1/events") {
                call.respondEventStream {
                    writeSseFrame("hello", "{\"v\":1}")
                    writeKeepalive()
                    writeSseFrame("", "two\nlines")
                }
            }
        }

        val response = client.get("/v1/events")
        val parser = SseFrameParser()
        val events = response.bodyAsText().split('\n').mapNotNull(parser::feed)

        assertEquals(ContentType.Text.EventStream, response.contentType()?.withoutParameters())
        assertEquals("no-cache", response.headers[HttpHeaders.CacheControl])
        assertEquals(listOf(SseEvent("hello", "{\"v\":1}"), SseEvent("message", "two\nlines")), events)
    }
}
