package app.orchard.tv.frame

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One answer of the owner's server: the note on the board and the photo in the frame now. */
data class FrameState(val message: String, val photo: FramePhoto?, val nextMs: Long)

/** [place] and [time] are the two lines of the sticker; either may be empty. */
data class FramePhoto(val id: String, val place: String, val time: String)

/**
 * The photo frame and message board on Home read from a small server on the owner's own network. Its
 * address is set over ADB (ConfigReceiver's home_frame_url) and never built in: it leads to family
 * photos. Without an address there is no frame.
 */
object FrameFeed {
    private const val KEY = "url"
    private const val MAX_PHOTO_BYTES = 12 * 1024 * 1024
    private const val MAX_STATE_BYTES = 64 * 1024

    var url by mutableStateOf<String?>(null); private set

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("home_frame", Context.MODE_PRIVATE)

    fun init(context: Context) {
        url = prefs(context).getString(KEY, null)
    }

    /** False for an address that is not http(s); an empty one takes the frame off Home. */
    fun choose(context: Context, address: String): Boolean {
        val clean = address.trim().trimEnd('/')
        if (clean.isNotEmpty() && !Regex("^https?://[^/\\s]+(/\\S*)?$").matches(clean)) return false
        prefs(context).edit(commit = true) { if (clean.isEmpty()) remove(KEY) else putString(KEY, clean) }
        url = clean.ifEmpty { null }
        return true
    }

    /** Off the main thread. */
    fun state(base: String): FrameState = parse(String(get("$base/state", MAX_STATE_BYTES), Charsets.UTF_8))

    /** The photo, decoded no larger than needed to fill [width]×[height] px. Off the main thread. */
    fun photo(base: String, id: String, width: Int, height: Int): Bitmap {
        val bytes = get("$base/photo/$id", MAX_PHOTO_BYTES)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        val scale = minOf(options.outWidth / width.toFloat(), options.outHeight / height.toFloat())
        var sample = 1
        while (sample * 2 <= scale) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("not a picture")
    }

    internal fun parse(json: String): FrameState {
        val root = JSONObject(json)
        val photo = root.optJSONObject("photo")?.let {
            FramePhoto(it.getString("id"), it.optString("place"), it.optString("time"))
        }
        // The id becomes part of an address.
        require(photo == null || Regex("^[A-Za-z0-9_-]+$").matches(photo.id)) { "bad photo id" }
        return FrameState(root.optString("message").trim(), photo, (root.optDouble("next", 30.0) * 1000).toLong())
    }

    private fun get(address: String, limit: Int): ByteArray {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 5_000
        c.readTimeout = 10_000
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > limit) throw IOException("answer too large")
                }
            }
            return out.toByteArray()
        } finally {
            c.disconnect()
        }
    }
}
