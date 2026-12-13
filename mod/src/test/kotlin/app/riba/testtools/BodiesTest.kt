package app.riba.testtools

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BodiesTest {
    @Test
    fun protobufFieldsNestedAndStrings() {
        // field 1 varint 150; field 2 string "hi"; field 3 message { field 1 varint 1 }
        val bytes = byteArrayOf(0x08, 0x96.toByte(), 0x01, 0x12, 0x02, 'h'.code.toByte(), 'i'.code.toByte(), 0x1a, 0x02, 0x08, 0x01)
        assertEquals("1: 150\n2: \"hi\"\n3: {\n  1: 1\n}\n", Proto.decode(bytes))
        assertEquals(Bodies.Kind.PROTOBUF, Bodies.kind(bytes, "application/x-protobuf"))
    }

    @Test
    fun notProtobufIsBytes() {
        val junk = byteArrayOf(0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0x07)
        assertNull(Proto.decode(junk))
        assertEquals(Bodies.Kind.BINARY, Bodies.kind(junk, null))
    }

    @Test
    fun kinds() {
        assertEquals(Bodies.Kind.JSON, Bodies.kind("""{"a":1}""".toByteArray(), "text/plain"))
        assertEquals(Bodies.Kind.FORM, Bodies.kind("aweme_id=1&count=20".toByteArray(), null))
        assertEquals(Bodies.Kind.TEXT, Bodies.kind("hello world".toByteArray(), null))
        assertEquals(Bodies.Kind.EMPTY, Bodies.kind(ByteArray(0), null))
    }

    @Test
    fun formIsDecoded() {
        assertEquals(listOf("text" to "привет мир", "x" to ""), Bodies.form("text=%D0%BF%D1%80%D0%B8%D0%B2%D0%B5%D1%82+%D0%BC%D0%B8%D1%80&x="))
    }

    @Test
    fun jsonKeepsSlashes() {
        assertEquals("{\n  \"url\": \"https://a/b\"\n}", Bodies.json(JSONObject("""{"url":"https:\/\/a\/b"}""")))
    }

    @Test
    fun schemaMergesListElements() {
        val json = JSONObject("""{"status_code":0,"aweme_list":[{"aweme_id":"7300000000000000001","desc":"a"},{"aweme_id":"7300000000000000002","stats":{"play":5}}]}""")
        val schema = Bodies.schema(json)
        assertTrue(schema, schema.contains("aweme_list: [ 2 × object ]"))
        assertTrue(schema, schema.contains("\n  aweme_id: string (id)"))
        assertTrue(schema, schema.contains("\n  stats: {1 ключ.}"))
        assertTrue(schema, schema.contains("status_code: int  0"))
    }

    @Test
    fun curlQuotesAndBody() {
        val curl = Bodies.curl("POST", "https://h/p?a='1'", listOf("X-Khronos" to "1"), "a=1".toByteArray())
        assertTrue(curl, curl.startsWith("curl -X POST 'https://h/p?a='\\''1'\\'''"))
        assertTrue(curl, curl.contains("-H 'X-Khronos: 1'"))
        assertTrue(curl, curl.contains("--data-raw 'a=1'"))
    }

    @Test
    fun protobufTreeRepeatsBecomeArrays() {
        // field 1 varint 150; field 2 "a"; field 2 "b"; field 3 message { field 1 varint 1 }
        val bytes = byteArrayOf(0x08, 0x96.toByte(), 0x01, 0x12, 0x01, 'a'.code.toByte(), 0x12, 0x01, 'b'.code.toByte(), 0x1a, 0x02, 0x08, 0x01)
        val tree = Proto.tree(bytes)!!
        assertEquals(150L, tree.get("1"))
        assertEquals("[\"a\",\"b\"]", tree.getJSONArray("2").toString())
        assertEquals(1L, tree.getJSONObject("3").get("1"))
        assertNull(Proto.tree(byteArrayOf(0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0x07)))
    }

    @Test
    fun protobufEditableEncodesBackExactly() {
        // 1: varint 150; 2: "hi"; 3: { 1: 1 }; 4: bytes ff 00; 5: fixed32; 6: fixed64; 2 again (repeat); 7: -1
        val bytes = byteArrayOf(
            0x08, 0x96.toByte(), 0x01, 0x12, 0x02, 'h'.code.toByte(), 'i'.code.toByte(), 0x1a, 0x02, 0x08, 0x01,
            0x22, 0x02, 0xff.toByte(), 0x00, 0x2d, 1, 2, 3, 4, 0x31, 1, 2, 3, 4, 5, 6, 7, 8,
            0x12, 0x01, 'x'.code.toByte(),
            0x38, 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0x01,
        )
        val tree = Proto.editable(bytes)!!
        assertEquals("hex:ff00", tree.get("4"))
        assertEquals(-1L, tree.get("7"))
        // Repeats are grouped by field, so the order of fields may change: compare by decoding again.
        val again = Proto.encode(tree)
        assertEquals(tree.toString(), Proto.editable(again)!!.toString())
        tree.put("1", 151)
        assertEquals(151L, Proto.editable(Proto.encode(tree))!!.get("1"))
    }
}
