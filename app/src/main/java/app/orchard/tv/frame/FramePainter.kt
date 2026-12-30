package app.orchard.tv.frame

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils

/**
 * Draws the walnut frame and the blackboard into pictures, off the main thread and only when the
 * photo or the note changes: Home then draws two bitmaps, as cheap as two tiles. Sizes are in dp of
 * Home's 960×540 canvas, [density] px each. The look follows the owner's photo frame page.
 */
class FramePainter(context: Context, private val density: Float) {
    private val assets = context.applicationContext.assets
    private val woodH = texture("walnut_h.jpg")
    private val woodV = texture("walnut_v.jpg")
    private val chalkboard = texture("board.jpg")
    private val rope = texture("rope.png")
    private val hand: Typeface = Typeface.createFromAsset(assets, "frame/chalk.ttf")

    private fun texture(name: String): Bitmap = assets.open("frame/$name").use { BitmapFactory.decodeStream(it) }

    /** The space for the photo itself inside a frame [w]×[h] dp, in px: what to decode it for. */
    fun photoSize(w: Float, h: Float): Pair<Int, Int> {
        val inset = (RAIL + MAT) * 2
        return Pair(((w - inset) * density).toInt(), ((h - inset) * density).toInt())
    }

    /** The frame, [w]×[h] dp, with [PAD] dp around it for its shadow. */
    fun frame(photo: Bitmap, place: String, time: String, w: Float, h: Float): Bitmap = picture(w, h) { c ->
        val outer = RectF(0f, 0f, w, h)
        shadow(c, outer, 3f, 0f, 5f, 8f, 0x80)
        c.drawRoundRect(outer, 2f, 2f, fill(GROOVE))
        rail(c, w, h, Side.Top); rail(c, w, h, Side.Left); rail(c, w, h, Side.Right); rail(c, w, h, Side.Bottom)

        val mat = RectF(RAIL, RAIL, w - RAIL, h - RAIL)
        c.drawRect(mat, fill(MAT_COLOR))
        // The rails' shade on the mat: light comes from the top left.
        c.drawRect(mat, gradient(0f, mat.top, 0f, mat.top + 6f, 0x5C422812, 0x00422812))
        c.drawRect(mat, gradient(mat.left, 0f, mat.left + 5f, 0f, 0x4D422812, 0x00422812))

        // The whole photo, landscape or portrait: fitted on the mat, never cropped.
        val room = RectF(mat.left + MAT, mat.top + MAT, mat.right - MAT, mat.bottom - MAT)
        val k = minOf(room.width() / photo.width, room.height() / photo.height)
        val at = RectF(0f, 0f, photo.width * k, photo.height * k)
        at.offset(room.centerX() - at.width() / 2, room.centerY() - at.height() / 2)
        shadow(c, at, 0f, 0f, 0.8f, 1.6f, 0x73)
        c.drawBitmap(photo, null, at, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        sticker(c, at, place, time)
    }

    /** The board on its rope, [w]×[h] dp with [ROPE] dp of rope above, and [PAD] dp around. */
    fun board(message: String, w: Float, h: Float): Bitmap = picture(w, h + ROPE) { c ->
        c.save()
        c.translate(0f, ROPE)
        c.rotate(-1.2f, w / 2, -ROPE)
        val outer = RectF(0f, 0f, w, h)
        shadow(c, outer, 2.5f, 1f, 3.5f, 6f, 0x80)
        c.drawRoundRect(outer, 2.5f, 2.5f, textured(woodH, 0.5f, -150f, -130f))
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.6f }
        c.drawLine(2f, 0.5f, w - 2f, 0.5f, Paint(line).apply { color = 0x73FFE2BC })
        c.drawLine(2f, h - 0.5f, w - 2f, h - 0.5f, Paint(line).apply { color = 0x80100601.toInt() })
        val face = RectF(BOARD_RAIL, BOARD_RAIL, w - BOARD_RAIL, h - BOARD_RAIL)
        c.drawRect(RectF(face).apply { inset(-0.6f, -0.6f) }, fill(0xFF1D120B.toInt()))
        c.drawRect(face, textured(chalkboard, 0.5f, 0f, 0f))
        c.drawRect(face, gradient(0f, face.top, 0f, face.top + 4f, 0x80000000.toInt(), 0))
        c.drawRect(face, gradient(face.left, 0f, face.left + 3f, 0f, 0x66000000, 0))

        val textW = face.width() - 14f
        val text = note(message, textW, face.height() - 7f)
        c.save()
        c.translate(face.left + 7f, face.centerY() - text.height / TEXT_SCALE / 2)
        c.scale(1 / TEXT_SCALE, 1 / TEXT_SCALE)
        text.draw(c)
        c.restore()
        // The rope's ends reach the board's top edge, as if tied behind it.
        val ropeW = ROPE * rope.width / rope.height
        c.drawBitmap(rope, null, RectF(w / 2 - ropeW / 2, -ROPE, w / 2 + ropeW / 2, 0f), Paint(Paint.FILTER_BITMAP_FLAG))
        c.restore()
    }

    /** The note as large as it fits, from 19 down to 11 dp; a longer one ends in an ellipsis. */
    private fun note(message: String, w: Float, h: Float): StaticLayout {
        var size = 19f
        while (true) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = hand; textSize = size * TEXT_SCALE; color = CHALK }
            val whole = lines(message, paint, w, Int.MAX_VALUE)
            if (whole.height <= h * TEXT_SCALE) return whole
            if (size <= 11f) {
                val fit = (0 until whole.lineCount).count { whole.getLineBottom(it) <= h * TEXT_SCALE }.coerceAtLeast(1)
                return lines(message, paint, w, fit)
            }
            size -= 1f
        }
    }

    // The builder needs Android 6; Aerial runs from 5.0.
    @Suppress("DEPRECATION")
    private fun lines(text: String, paint: TextPaint, w: Float, max: Int): StaticLayout {
        val width = (w * TEXT_SCALE).toInt()
        if (android.os.Build.VERSION.SDK_INT < 23) return StaticLayout(text, paint, width, Layout.Alignment.ALIGN_CENTER, 1.1f, 0f, false)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 1.1f).setIncludePad(false)
            .setMaxLines(max).setEllipsize(TextUtils.TruncateAt.END).build()
    }

    /** Place and month on a slip of paper with a strip of tape, stuck to the photo's lower left. */
    private fun sticker(c: Canvas, photo: RectF, place: String, time: String) {
        if (place.isEmpty() && time.isEmpty()) return
        val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = hand; textSize = 9.5f; color = INK }
        val small = TextPaint(big).apply { textSize = 7.5f; alpha = 0xCC }
        val room = photo.width() - 20f
        val top = if (place.isEmpty()) "" else TextUtils.ellipsize(place, big, room - 14f, TextUtils.TruncateAt.END).toString()
        val w = maxOf(big.measureText(top), small.measureText(time)) + 14f
        val h = (if (top.isEmpty()) 0f else 11f) + (if (time.isEmpty()) 0f else 9f) + 6f
        val slip = RectF(0f, 0f, w, h)
        val look = place.fold(time.length) { n, ch -> n + ch.code } % 3
        c.save()
        c.translate(photo.left + 6f, photo.bottom - 7f - h)
        c.rotate(floatArrayOf(-3f, 2f, -1.5f)[look], 0f, h)
        shadow(c, slip, 2f, 0f, 1.6f, 3f, 0x61)
        val (from, to) = listOf(0xFFFFFBE9 to 0xFFFFEEB8, 0xFFFFF7F3 to 0xFFFFDCCB, 0xFFF8FDF0 to 0xFFDCEFC4)[look]
        c.drawRoundRect(slip, 1.8f, 1.8f, gradient(0f, 0f, w * 0.3f, h, from.toInt(), to.toInt()))
        c.save()
        c.rotate(2f, w / 2, 0f)
        c.drawRect(w / 2 - 10f, -3f, w / 2 + 10f, 3f, fill(0xB8E9B278.toInt()))
        c.restore()
        var y = 3f
        if (top.isNotEmpty()) { c.drawText(top, 7f, y + 9f, big); y += 11f }
        if (time.isNotEmpty()) c.drawText(time, 7f, y + 7f, small)
        c.restore()
    }

    private enum class Side { Top, Right, Bottom, Left }

    /** One mitred rail: wood along its length, then a rounded outer edge, a groove and the inner slope. */
    private fun rail(c: Canvas, w: Float, h: Float, side: Side) {
        val r = RAIL
        val e = 0.15f // a hairline of the groove's dark shows in the mitres
        val path = Path().apply {
            when (side) {
                Side.Top -> { moveTo(0f, 0f); lineTo(w, 0f); lineTo(w - r - e, r); lineTo(r + e, r) }
                Side.Bottom -> { moveTo(r + e, h - r); lineTo(w - r - e, h - r); lineTo(w, h); lineTo(0f, h) }
                Side.Left -> { moveTo(0f, 0f); lineTo(r, r + e); lineTo(r, h - r - e); lineTo(0f, h) }
                Side.Right -> { moveTo(w - r, r + e); lineTo(w, 0f); lineTo(w, h); lineTo(w - r, h - r - e) }
            }
            close()
        }
        val wood = when (side) {
            Side.Top -> textured(woodH, 0.5f, 0f, -20f)
            Side.Bottom -> textured(woodH, 0.5f, -215f, h - 107f)
            Side.Left -> textured(woodV, 0.5f, -20f, -150f)
            Side.Right -> textured(woodV, 0.5f, w - 165f, -130f)
        }
        c.drawPath(path, wood)
        val lit = side == Side.Top || side == Side.Left
        val colors = if (lit) intArrayOf(0x73FFE2BC, 0x29FFDCB4, 0x12FFDCB4, 0x1F1E0C04, 0x99140802.toInt(), 0x66140802, 0x96140802.toInt())
        else intArrayOf(0x99100601.toInt(), 0x4D140802, 0x21140802, 0x0DFFDCB4, 0x80140802.toInt(), 0x2EFFE0BA, 0x4DFFE0BA)
        val stops = floatArrayOf(0f, 0.07f, 0.35f, 0.72f, 0.76f, 0.80f, 1f)
        val shade = when (side) {
            Side.Top -> LinearGradient(0f, 0f, 0f, r, colors, stops, Shader.TileMode.CLAMP)
            Side.Bottom -> LinearGradient(0f, h, 0f, h - r, colors, stops, Shader.TileMode.CLAMP)
            Side.Left -> LinearGradient(0f, 0f, r, 0f, colors, stops, Shader.TileMode.CLAMP)
            Side.Right -> LinearGradient(w, 0f, w - r, 0f, colors, stops, Shader.TileMode.CLAMP)
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = shade })
    }

    private inline fun picture(w: Float, h: Float, draw: (Canvas) -> Unit): Bitmap {
        val out = Bitmap.createBitmap(((w + PAD * 2) * density).toInt(), ((h + PAD * 2) * density).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.scale(density, density)
        c.translate(PAD, PAD)
        draw(c)
        return out
    }

    private fun shadow(c: Canvas, box: RectF, corner: Float, dx: Float, dy: Float, blur: Float, alpha: Int) {
        // A mask filter's radius does not follow the canvas's scale.
        val paint = fill(0x1E0E04 or (alpha shl 24)).apply { maskFilter = BlurMaskFilter(blur * density, BlurMaskFilter.Blur.NORMAL) }
        c.drawRoundRect(RectF(box).apply { offset(dx, dy) }, corner, corner, paint)
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun gradient(x0: Float, y0: Float, x1: Float, y1: Float, from: Int, to: Int) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(x0, y0, x1, y1, from, to, Shader.TileMode.CLAMP) }

    private fun textured(texture: Bitmap, scale: Float, dx: Float, dy: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        shader = BitmapShader(texture, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply {
            setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate(dx, dy) })
        }
    }

    companion object {
        /** Room around each picture for its shadow and the board's tilt. */
        const val PAD = 14f
        /** Height of the rope over the board. */
        const val ROPE = 20f
        private const val RAIL = 10f
        private const val MAT = 7f
        private const val BOARD_RAIL = 4f
        /** Text is laid out larger and drawn scaled down: StaticLayout works in whole px. */
        private const val TEXT_SCALE = 8f
        private const val GROOVE = 0xFF24120A.toInt()
        private const val MAT_COLOR = 0xFFF7F0E2.toInt()
        private const val INK = 0xFF4A3323.toInt()
        private const val CHALK = 0xFFF4F1E6.toInt()
    }
}
