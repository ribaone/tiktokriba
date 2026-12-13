package app.riba.testtools

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueryTest {
    private val row = mapOf("host" to "api16-normal.tiktokv.com", "method" to "POST", "status" to "404", "path" to "/aweme/v1/feed/")
    private fun q(text: String) = Query.parse(text).matches(row.values.joinToString(" ")) { row[it] }

    @Test
    fun `words, exclusions and fields`() {
        assertTrue(q(""))
        assertTrue(q("feed tiktokv"))
        assertFalse(q("feed -aweme"))
        assertTrue(q("m:post s:4xx"))
        assertFalse(q("status:2xx"))
        assertTrue(q("-host:log"))
        assertFalse(q("body:x"))
        // A URL is a plain word, not a field.
        assertFalse(q("https://x"))
        assertTrue(q("\"v1/feed\""))
    }
}
