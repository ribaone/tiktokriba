package app.riba.feature.server

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfilesTest {
    @Test
    fun nameStyleGoesToTheServerAndBack() {
        val style = Profiles.NameStyle(listOf(0xFFFE2C55.toInt(), 0xFF25F4EE.toInt()), glow = true, animation = "flow")
        val json = style.toJson()
        assertEquals("#fe2c55", json.getJSONArray("colors").getString(0))
        assertEquals(style, Profiles.NameStyle.parse(JSONObject(json.toString())))
    }

    @Test
    fun nameStyleKeepsWhatItCanDraw() {
        // Unknown animations are drawn still, bad colours are skipped, at most four are kept.
        val parsed = Profiles.NameStyle.parse(JSONObject("""{"colors":["#000000","red","#FFFFFF","#111111","#222222","#333333"],"glow":false,"animation":"spin"}"""))!!
        assertEquals(listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFF222222.toInt()), parsed.colors)
        assertEquals("none", parsed.animation)
        assertNull(Profiles.NameStyle.parse(JSONObject("""{"colors":[],"glow":true,"animation":"none"}""")))
    }

    @Test
    fun profileReadsFramesAndStyles() {
        val frame = """{"id":"neon","kind":"frame","name":"Neon","description":"","iconUrl":"https://riba.one/files/a.webp","color":null}"""
        val profile = Profiles.parse(JSONObject("""{"uid":"1","badge":null,"scam":null,"frame":$frame,"nameStyle":{"colors":["#8b5cf6"],"glow":true,"animation":"pulse"}}"""))
        assertEquals("neon", profile.frame?.id)
        assertEquals(true, profile.frame?.isFrame)
        assertEquals("pulse", profile.nameStyle?.animation)
        // An old server says nothing of either.
        val old = Profiles.parse(JSONObject("""{"uid":"2","badge":{"id":"b","name":"B","description":"","iconUrl":"https://riba.one/files/b.png","color":null},"scam":null}"""))
        assertEquals("badge", old.badge?.kind)
        assertNull(old.frame)
        assertNull(old.nameStyle)
    }
}
