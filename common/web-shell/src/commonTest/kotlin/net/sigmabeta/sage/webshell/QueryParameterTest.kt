package net.sigmabeta.sage.webshell

import kotlin.test.Test
import kotlin.test.assertEquals

class QueryParameterTest {
    @Test
    fun `the parameter is appended with a question mark`() {
        assertEquals("/a?api=http://h:1", preserveQueryParameter("api", "?api=http://h:1")("/a"))
    }

    @Test
    fun `the parameter is appended with an ampersand when the url has a query`() {
        assertEquals("/a?name=x&api=h", preserveQueryParameter("api", "?api=h")("/a?name=x"))
    }

    @Test
    fun `a url that already carries the parameter is left alone`() {
        assertEquals("/a?api=other", preserveQueryParameter("api", "?api=h")("/a?api=other"))
    }

    @Test
    fun `no parameter in the initial search leaves urls unchanged`() {
        assertEquals("/a", preserveQueryParameter("api", "")("/a"))
        assertEquals("/a", preserveQueryParameter("api", "?x=1")("/a"))
    }

    @Test
    fun `a blank value is ignored`() {
        assertEquals("/a", preserveQueryParameter("api", "?api=")("/a"))
        assertEquals("/a", preserveQueryParameter("api", "?api= ")("/a"))
    }

    @Test
    fun `the first matching parameter wins and the value is kept raw`() {
        assertEquals(
            "/a?api=http%3A%2F%2Fh%3A1",
            preserveQueryParameter("api", "?x=1&api=http%3A%2F%2Fh%3A1&api=z")("/a"),
        )
    }

    @Test
    fun `a parameter whose name only starts the same is not matched`() {
        assertEquals("/a", preserveQueryParameter("api", "?apikey=1")("/a"))
    }
}
