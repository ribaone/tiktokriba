package app.riba.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameScoreTest {
    interface Base
    interface Params : Base {
        fun getScore(): Number?
        fun getConversationId(): String
    }

    private class Real(private val score: Number?) : Params {
        override fun getScore() = score
        override fun getConversationId() = "chat"
    }

    @Test
    fun `replaces the score and keeps the rest`() {
        val changed = GameScore.withScore(Real(3), 777) as Params
        assertEquals(777, changed.getScore())
        assertEquals("chat", changed.getConversationId())
    }

    @Test
    fun `leaves a game without points alone`() {
        assertNull(GameScore.withScore(Real(0), 777))
        assertNull(GameScore.withScore(Real(null), 777))
    }
}
