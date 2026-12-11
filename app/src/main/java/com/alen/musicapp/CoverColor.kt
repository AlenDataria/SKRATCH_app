package com.alen.musicapp

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest

/**
 * The colour of a song's cover, for the player's background like Spotify: the cover's average colour,
 * kept dark enough for white text on it. Fades from one song's colour to the next.
 */
@Composable
fun coverColor(videoId: String?, fallback: Color): Color {
    val context = LocalContext.current
    val found by produceState<Color?>(null, videoId) {
        value = null
        if (videoId == null) return@produceState
        // mqdefault has no black bars, which would darken the average.
        val request = ImageRequest.Builder(context).data("https://i.ytimg.com/vi/$videoId/mqdefault.jpg").allowHardware(false).build()
        val bitmap = (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap ?: return@produceState
        value = Color(darkVivid(averageOfCentre(bitmap)))
    }
    return animateColorAsState(found ?: fallback, label = "cover").value
}

// The average of the centre square, the part the square covers show. Scaling straight to 1 pixel would only
// sample a few pixels near the middle, which gave colours unlike the cover.
private fun averageOfCentre(bitmap: Bitmap): Int {
    val side = minOf(bitmap.width, bitmap.height)
    val square = Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
    val small = Bitmap.createScaledBitmap(square, 24, 24, true)
    val pixels = IntArray(24 * 24).also { small.getPixels(it, 0, 24, 0, 0, 24, 24) }
    val r = pixels.sumOf { (it shr 16) and 0xFF } / pixels.size
    val g = pixels.sumOf { (it shr 8) and 0xFF } / pixels.size
    val b = pixels.sumOf { it and 0xFF } / pixels.size
    return android.graphics.Color.rgb(r, g, b)
}

// Same hue, a bit more saturated, and dark: an average colour is usually a dull grey-brown.
private fun darkVivid(argb: Int): Int {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb, hsv)
    hsv[1] = (hsv[1] * 1.3f).coerceIn(0f, 0.8f)
    hsv[2] = 0.4f
    return android.graphics.Color.HSVToColor(hsv)
}

fun Color.darker(by: Float = 0.6f) = Color(red * by, green * by, blue * by, alpha)
