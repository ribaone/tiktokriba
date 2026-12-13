package app.riba.testtools

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class Lz4Test {
    private fun roundTrip(bytes: ByteArray) = assertArrayEquals(bytes, Lz4.decompress(Lz4.compress(bytes)))

    @Test
    fun `round trips short, long, repeated and random bytes`() {
        roundTrip(ByteArray(0))
        roundTrip("hi".toByteArray())
        roundTrip("abcdefghijklm".toByteArray())
        roundTrip(ByteArray(100_000) { 7 })
        roundTrip(("hello world, ".repeat(500) + "end").toByteArray())
        val r = Random(42)
        repeat(20) { roundTrip(ByteArray(r.nextInt(1, 5000)) { (r.nextInt(4) + 'a'.code).toByte() }) }
        roundTrip(ByteArray(70_000) { r.nextInt().toByte() })
    }

    @Test
    fun `compresses repeats`() {
        val text = "{\"text\":\"hello\"}".repeat(200).toByteArray()
        assertTrue(Lz4.compress(text).size < text.size / 5)
    }

    @Test
    fun `reads a block made by the reference compressor`() {
        // The block inside `lz4 -9` of this text.
        val block = byteArrayOf(
            -33, 104, 101, 108, 108, 111, 32, 119, 111, 114, 108, 100, 44, 32, 13, 0, -1, -23, -16, 6, 101, 110, 100, 32, 111, 102, 32,
            123, 34, 107, 34, 58, 34, 118, 34, 125, 32, 116, 101, 120, 116,
        )
        assertArrayEquals(("hello world, ".repeat(40) + "end of {\"k\":\"v\"} text").toByteArray(), Lz4.decompress(block))
    }
}
