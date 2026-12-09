package app.riba.feature.text

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptionsTest {
    private val file = "WEBVTT\r\n\r\n\r\n00:00:00.160 --> 00:00:02.500\r\nПривет, <b>это</b>\r\nтест\r\n\r\n01:02.000 --> 1:00:03.040 align:center\r\nA &amp; B\r\n"

    @Test
    fun `reads the words`() = assertEquals("Привет, это тест\nA & B", Captions.text(Captions.parse(file)))

    @Test
    fun `writes srt`() = assertEquals(
        "1\n00:00:00,160 --> 00:00:02,500\nПривет, это\nтест\n\n2\n00:01:02,000 --> 01:00:03,040\nA & B\n",
        Captions.srt(Captions.parse(file)),
    )

    @Test
    fun `nothing in an empty file`() = assertEquals(0, Captions.parse("WEBVTT\n\n").size)
}
