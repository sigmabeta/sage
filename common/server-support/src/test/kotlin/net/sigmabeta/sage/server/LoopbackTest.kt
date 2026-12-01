package net.sigmabeta.sage.server

import kotlin.test.Test
import kotlin.test.assertEquals

class LoopbackTest {
    @Test
    fun `loopback spellings are recognised`() {
        val loopback = listOf(
            "localhost",
            "LOCALHOST",
            " localhost ",
            "127.0.0.1",
            "127.4.5.6",
            "127.255.255.255",
            "::1",
            "[::1]",
            "0:0:0:0:0:0:0:1",
            "[0:0:0:0:0:0:0:1]",
        )
        for (host in loopback) assertEquals(true, isLoopbackHost(host), host)
    }

    @Test
    fun `wildcards, LAN addresses and other names are not loopback`() {
        val exposed = listOf("0.0.0.0", "::", "[::]", "192.168.1.20", "10.0.0.1", "example.lan", "", " ")
        for (host in exposed) assertEquals(false, isLoopbackHost(host), host)
    }

    @Test
    fun `a host name that merely starts or ends like a loopback address is not loopback`() {
        val hostile = listOf(
            "127.0.0.1.example.com",
            "127.evil.example",
            "127.",
            "127.0.0",
            "127.0.0.1.",
            "127.0.0.256",
            "127.0.0.1:8080",
            "localhost.evil",
            "evil.localhost",
            "localhost.",
        )
        for (host in hostile) assertEquals(false, isLoopbackHost(host), host)
    }

    @Test
    fun `unusual literals that are not accepted today stay not loopback`() {
        // Narrow on purpose: this decides whether a startup warning is silenced, so only the
        // spellings above count. Widening any of these is a decision, not a side effect.
        val notAccepted = listOf(
            "0x7f.1",
            "0x7f.0.0.1",
            "2130706433",
            "127.1",
            "::ffff:127.0.0.1",
            "::0001",
            "0000:0000:0000:0000:0000:0000:0000:0001",
            "::1%lo0",
            "[::1%lo0]",
            "[::1",
            "::1]",
        )
        for (host in notAccepted) assertEquals(false, isLoopbackHost(host), host)
    }

    @Test
    fun `a name that cannot resolve is judged from its text, not looked up`() {
        // `.invalid` never resolves; a lookup would be slow or throw. A text-only check just says no.
        assertEquals(false, isLoopbackHost("no-such-host.invalid"))
    }
}
