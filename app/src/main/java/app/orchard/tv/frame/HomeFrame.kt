package app.orchard.tv.frame

import android.util.Log
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Sizes in dp at full scale; [HomeFrame] shrinks the whole to the height it is given. */
object HomeFrameSize {
    const val WIDTH = 296f
    const val FRAME = 204f
    const val BOARD_WIDTH = 250f
    const val BOARD = 60f
    /** The rope starts a little up the frame's lower rail, as if nailed to it. */
    const val HANG = 2f
    const val HEIGHT = FRAME - HANG + FramePainter.ROPE + BOARD

    /** How much to shrink to fit [room] dp, or null when it would be too small to be worth it. */
    fun scaleFor(room: Float): Float? = (room / HEIGHT).coerceAtMost(1f).takeIf { it >= 0.7f }
}

/**
 * The owner's photos in a walnut frame, with a message board hung under it when [note]. Display only: nothing
 * here takes focus. It reads the server while Home is in front and [active]; when the server has not
 * answered for a while the frame goes, and comes back with the next answer.
 */
@Composable
fun HomeFrame(url: String, scale: Float, active: Boolean, modifier: Modifier = Modifier, note: Boolean = true) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val owner = LocalLifecycleOwner.current
    var frame by remember(url, scale) { mutableStateOf<ImageBitmap?>(null) }
    var board by remember(url, scale) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(url, scale, density, active, note, owner) {
        if (!active) return@LaunchedEffect
        // Kept over a trip to another app: only a change is drawn again.
        var painter: FramePainter? = null
        var photoShown: String? = null
        var messageShown: String? = null
        var failures = 0
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val wait = try {
                    val state = withContext(Dispatchers.IO) { FrameFeed.state(url) }
                    val p = painter ?: withContext(Dispatchers.Default) { FramePainter(context, density * scale) }.also { painter = it }
                    if (note && state.message != messageShown) {
                        board = if (state.message.isEmpty()) null else withContext(Dispatchers.Default) {
                            p.board(state.message, HomeFrameSize.BOARD_WIDTH, HomeFrameSize.BOARD).asImageBitmap()
                        }
                        messageShown = state.message
                    }
                    val key = state.photo?.toString()
                    if (key != photoShown) {
                        frame = state.photo?.let { photo ->
                            withContext(Dispatchers.IO) {
                                val (w, h) = p.photoSize(HomeFrameSize.WIDTH, HomeFrameSize.FRAME)
                                val picture = FrameFeed.photo(url, photo.id, w, h)
                                p.frame(picture, photo.place, photo.time, HomeFrameSize.WIDTH, HomeFrameSize.FRAME)
                                    .also { picture.recycle() }.asImageBitmap()
                            }
                        }
                        photoShown = key
                    }
                    failures = 0
                    // Just after the server's change of photo; a note is never more than half a minute late.
                    (state.nextMs + 300L).coerceIn(1_000L, POLL_MS)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Not the address: it carries the owner's key.
                    if (failures++ == 0) Log.w("HomeFrame", "no answer: ${e.javaClass.simpleName}")
                    if (failures >= GONE_AFTER) {
                        frame = null; board = null; photoShown = null; messageShown = null
                    }
                    POLL_MS
                }
                delay(wait)
            }
        }
    }

    val pad = FramePainter.PAD
    Box(modifier.size((HomeFrameSize.WIDTH * scale).dp, ((if (note) HomeFrameSize.HEIGHT else HomeFrameSize.FRAME) * scale).dp)) {
        Crossfade(frame, Modifier.offset((-pad * scale).dp, (-pad * scale).dp).bleed(HomeFrameSize.WIDTH, HomeFrameSize.FRAME, scale), tween(700), label = "photo") {
            Picture(it)
        }
        if (!note) return@Box
        val boardLeft = (HomeFrameSize.WIDTH - HomeFrameSize.BOARD_WIDTH) / 2
        Crossfade(
            board,
            Modifier.offset(((boardLeft - pad) * scale).dp, ((HomeFrameSize.FRAME - HomeFrameSize.HANG - pad) * scale).dp)
                .bleed(HomeFrameSize.BOARD_WIDTH, HomeFrameSize.BOARD + FramePainter.ROPE, scale),
            tween(500), label = "note",
        ) { Picture(it) }
    }
}

/** The size of a painter's picture with its margins, whatever its parent allows. */
private fun Modifier.bleed(w: Float, h: Float, scale: Float): Modifier =
    wrapContentSize(Alignment.TopStart, unbounded = true)
        .size(((w + FramePainter.PAD * 2) * scale).dp, ((h + FramePainter.PAD * 2) * scale).dp)

@Composable
private fun Picture(image: ImageBitmap?) {
    Canvas(Modifier.fillMaxSize()) { image?.let { drawImage(it) } }
}

private const val POLL_MS = 30_000L
/** Failed reads in a row before the frame goes: about two minutes. */
private const val GONE_AFTER = 4
