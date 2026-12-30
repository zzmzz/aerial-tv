package app.orchard.tv.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FrameFeedTest {
    @Test
    fun readsAnAnswer() {
        val s = FrameFeed.parse("""{"message":" 早点回家 ","photo":{"id":"ab12","place":"日本 · 东京","time":"2024-05"},"next":12.5}""")
        assertEquals(FrameState("早点回家", FramePhoto("ab12", "日本 · 东京", "2024-05"), 12_500L), s)
    }

    @Test
    fun anEmptyAlbumHasNoPhoto() {
        assertNull(FrameFeed.parse("""{"message":"","photo":null}""").photo)
    }

    @Test
    fun refusesAnIdThatWouldChangeTheAddress() {
        assertThrows(IllegalArgumentException::class.java) { FrameFeed.parse("""{"photo":{"id":"../state"}}""") }
    }

    @Test
    fun shrinksToTheRoomAndGivesUpWhenTiny() {
        assertEquals(1f, HomeFrameSize.scaleFor(400f)!!, 0f)
        assertEquals(0.8f, HomeFrameSize.scaleFor(HomeFrameSize.HEIGHT * 0.8f)!!, 0.001f)
        assertNull(HomeFrameSize.scaleFor(120f))
    }
}
