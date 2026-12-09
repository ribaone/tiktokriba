package app.riba.feature

import app.riba.feature.upload.UploadQuality
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class UploadQualityTest {
    @Test
    fun `raises the encoding settings and keeps the rest`() {
        val own = """{"compile":{"hw":{"bitrate":8500000,"gop":120},"sw":{"crf":21,"bytevc1_crf":25.6}},"watermark_compile":{"hw":{"bitrate":8500000}}}"""
        val now = JSONObject(UploadQuality.better(own) as String)
        val compile = now.getJSONObject("compile")
        assertEquals(17_000_000, compile.getJSONObject("hw").getInt("bitrate"))
        assertEquals(120, compile.getJSONObject("hw").getInt("gop"))
        assertEquals(18, compile.getJSONObject("sw").get("crf"))
        assertEquals(22.6, compile.getJSONObject("sw").getDouble("bytevc1_crf"), 0.01)
        assertEquals(8_500_000, now.getJSONObject("watermark_compile").getJSONObject("hw").getInt("bitrate"))
    }

    @Test
    fun `leaves anything else alone`() = listOf("", null, "{}", 5).forEach { assertEquals(it, UploadQuality.better(it)) }
}
