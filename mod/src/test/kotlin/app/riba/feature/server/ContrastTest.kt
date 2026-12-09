package app.riba.feature.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContrastTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF161823.toInt()

    @Test
    fun readableColoursStayAsChosen() {
        val pink = 0xFFFE2C55.toInt()
        assertEquals(pink, Contrast.readable(pink, white))
        assertEquals(pink, Contrast.readable(pink, black))
    }

    @Test
    fun darkOnDarkAndPaleOnLightAreMovedJustEnough() {
        val navy = 0xFF0A1440.toInt()
        val onDark = Contrast.readable(navy, white)
        assertTrue(Contrast.ratio(onDark, Contrast.background(white)) >= Contrast.MIN_RATIO)
        assertTrue("not all the way to white", onDark != white)
        val pale = 0xFFFFF4B0.toInt()
        val onLight = Contrast.readable(pale, black)
        assertTrue(Contrast.ratio(onLight, Contrast.background(black)) >= Contrast.MIN_RATIO)
    }
}

class LeadingNameTest {
    @Test
    fun aNameStartingASentenceIsFoundPastDirectionMarks() {
        val text = "‎⁨CLAWD⁩ ‎понравился ваш комментарий."
        assertEquals(8, NameMarks.leadingName(text, "CLAWD"))
        assertEquals(5, NameMarks.leadingName("CLAWD liked it", "CLAWD"))
        assertEquals(null, NameMarks.leadingName("CLAWDIA liked it", "CLAWD"))
        assertEquals(null, NameMarks.leadingName("Someone and CLAWD", "CLAWD"))
    }
}
