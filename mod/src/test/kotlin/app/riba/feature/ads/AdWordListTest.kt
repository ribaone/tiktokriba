package app.riba.feature.ads

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdWordListTest {
    private val base = listOf("мостбет", "промокод", "по моей ссылке")

    @Test fun editsAreWhatDiffers() {
        val (added, removed) = AdWordList.edits(base, listOf("Мостбет", "по моей ссылке", "рубап", "РУБАП"))
        assertEquals(listOf("рубап"), added)
        assertEquals(listOf("промокод"), removed)
        assertEquals(listOf("мостбет", "по моей ссылке", "рубап"), AdWordList.shown(base, added, removed))
    }

    @Test fun editsStayOnANewList() {
        val (added, removed) = AdWordList.edits(base, listOf("мостбет", "по моей ссылке", "рубап"))
        // The server took "мостбет" out and put "рубап" and "винлайн" in.
        val next = listOf("промокод", "по моей ссылке", "рубап", "винлайн")
        assertEquals(listOf("по моей ссылке", "рубап", "винлайн"), AdWordList.shown(next, added, removed))
    }

    @Test fun noEditsIsTheList() {
        assertEquals(base, AdWordList.shown(base, emptyList(), emptyList()))
        assertEquals(emptyList<String>() to emptyList<String>(), AdWordList.edits(base, base))
    }

    @Test fun parseTidiesTheReply() {
        val json = JSONObject("""{"words":["  мост  бет ","Мост бет","","${"x".repeat(81)}","казино"],"updatedAt":null}""")
        assertEquals(listOf("мост бет", "казино"), AdWordList.parse(json))
        assertNull(AdWordList.parse(JSONObject("""{"error":{"code":"x"}}""")))
    }
}
