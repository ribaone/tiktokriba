package app.riba.testtools

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ProtosTest {
    private val catalog = """{
        "a.Notify":[[1,"cmd","n"],[2,"sequence_id","n"],[6,"body","m","a.Body"],[7,"log_id","s"]],
        "a.Body":[[500,"new_message_notify","m","a.Msg"]],
        "a.Msg":[[1,"conversation_id","s"],[2,"tags","rn"],[3,"create_time","n"]],
        "a.Other":[[1,"name","s"],[2,"size","n"]]
    }"""

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test
    fun matchesByStructureAndNamesFields() {
        Protos.use(catalog)
        // Msg: conversation_id "c1", packed tags [1,2], create_time 1700000000
        val msg = bytes(0x0a, 2, 'c'.code, '1'.code, 0x12, 2, 1, 2, 0x18, 0x80, 0xe2, 0xcf, 0xaa, 0x06)
        val body = bytes(0xa2, 0x1f, msg.size) + msg
        val notify = bytes(0x08, 0x05, 0x10, 0x07, 0x32, body.size) + body + bytes(0x3a, 1, 'x'.code)
        val best = Protos.match(notify).first().first
        assertEquals("a.Notify", best.name)
        val o = Protos.named(notify, best)
        assertEquals(5L, o.get("cmd"))
        val m = o.getJSONObject("body").getJSONObject("new_message_notify")
        assertEquals("c1", m.getString("conversation_id"))
        assertEquals(2, m.getJSONArray("tags").length())
        assert(m.getString("create_time").startsWith("1700000000 · "))
    }

    @Test
    fun wrongWireTypeIsNotAMatch() {
        Protos.use(catalog)
        // field 1 as varint: not Other (name is text); Notify fits.
        val b = bytes(0x08, 0x01, 0x10, 0x02)
        assert(Protos.match(b).none { it.first.name == "a.Other" })
        assertEquals(JSONObject().put("cmd", 1L).put("sequence_id", 2L).toString(), Protos.named(b, Protos.all()["a.Notify"]!!).toString())
    }
}
