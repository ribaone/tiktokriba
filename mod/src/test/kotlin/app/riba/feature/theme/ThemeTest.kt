package app.riba.feature.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ThemeTest {
    @Test
    fun tonesRoundTrip() {
        for (c in intArrayOf(0xFFFE2C55.toInt(), 0xFF20D5EC.toInt(), 0xFF161823.toInt(), 0xFF6750A4.toInt())) {
            val lch = Tones.lch(c)
            val back = Tones.argb(lch.l, lch.c, lch.h)
            for (shift in intArrayOf(0, 8, 16)) {
                val d = Math.abs(((c shr shift) and 0xFF) - ((back shr shift) and 0xFF))
                assertTrue("%08x -> %08x".format(c, back), d <= 2)
            }
        }
    }

    @Test
    fun materialRoles() {
        val pals = Scheme.palettes(0xFF6750A4.toInt(), Scheme.Style.TONAL)
        val light = Scheme(false, pals[0], pals[1], pals[2], pals[3], pals[4])
        val dark = Scheme(true, pals[0], pals[1], pals[2], pals[3], pals[4])
        println("light primary %08x surface %08x onSurface %08x container %08x".format(light.primary, light.surface, light.onSurface, light.container))
        println("dark  primary %08x surface %08x onSurface %08x container %08x".format(dark.primary, dark.surface, dark.onSurface, dark.container))
        val tokens = mapOf(1 to "UIPageFlat1", 2 to "UIText1", 3 to "UIShapePrimary")
        val r = Recolor(Recolor.familyOn(pals[0], 50.0), Recolor.familyOn(pals[2], 65.0), pals[3], light, dark, tokens)
        assertEquals(light.surface, r.themed(1, 0xFFFFFFFF.toInt(), false))
        assertEquals(dark.onSurface, r.themed(2, 0xFFF6F6F6.toInt(), true))
        println("brand plain %08x, pink %08x, black-text %08x".format(r.plain(0xFFFE2C55.toInt()), r.plain(0xFFFFD9DA.toInt()), r.themed(99, 0xFF161823.toInt(), false)))
    }

    @Test
    fun arscForAapt2() {
        val a = Arsc(0x7f, "com.zhiliaoapp.musically", listOf("raw", "anim", "attr", "bool", "color", "style"))
        a.style(0x7f060100, "riba_theme_light", mapOf(0x7f030001 to 0xFF112233.toInt(), 0x7f030000 to 0xFFAABBCC.toInt()))
        a.style(0x7f060101, "riba_theme_dark", mapOf(0x7f030001 to 0xFF000000.toInt()))
        a.color(0x7f050002, Arsc.Config.DEFAULT, 0xFF123456.toInt())
        a.color(0x7f050002, Arsc.Config.NIGHT, 0xFF654321.toInt())
        val out = File("build/riba-test.zip")
        ZipOutputStream(out.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("resources.arsc")); z.write(a.bytes()); z.closeEntry()
        }
        println("wrote ${out.absolutePath}")
    }
}
