import com.pixelshell.lve.core.*
import kotlin.test.Test
import kotlin.test.assertEquals

class CoreTest {
    @Test fun lyricsKeepTimesAndSkipTags() {
        val r = Timeline.parseLyrics("[Refrão]\num\n\ndois", listOf(Line("x", 3f)))
        assertEquals(listOf(Line("um", 3f), Line("dois")), r)
    }
    @Test fun lineEndsWhenNextStarts() {
        val t = Timeline.build(listOf(Line("a", 1f), Line("b", 4f)), 100f)
        assertEquals(4f, t[0].end); assertEquals(16f, t[1].end)
    }
    @Test fun readsLrc() {
        assertEquals(listOf(Line("oi", 61.5f)), Lrc.parse("[ti:x]\n[01:01.50]oi"))
    }
    @Test fun formatsTime() = assertEquals("1:01.50", Timeline.format(61.5f))
    @Test fun animationEndsNeutral() = ANIMS.forEach { assertEquals(100f, it.enter(1f).sc, 0.01f) }
}
