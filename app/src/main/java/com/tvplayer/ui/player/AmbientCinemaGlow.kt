package com.tvplayer.ui.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

@Composable
fun AmbientCinemaGlowOverlay(enabled: Boolean, isPlaying: Boolean, modifier: Modifier = Modifier) {
    if (!enabled) return

    val rootView = LocalView.current.rootView
    val handler = remember { Handler(Looper.getMainLooper()) }
    var topColor by remember { mutableStateOf(Color.Transparent) }
    var bottomColor by remember { mutableStateOf(Color.Transparent) }
    val animatedTop by animateColorAsState(topColor, tween(420), label = "ambient_top")
    val animatedBottom by animateColorAsState(bottomColor, tween(420), label = "ambient_bottom")

    LaunchedEffect(isPlaying, rootView) {
        while (isPlaying) {
            val surfaceView = findSurfaceView(rootView)
            if (surfaceView != null && surfaceView.width > 0 && surfaceView.height > 0) {
                val bitmap = copySurface(surfaceView, handler)
                if (bitmap != null) {
                    try {
                        val colors = sampleCinemaScopeEdges(bitmap)
                        topColor = colors.first
                        bottomColor = colors.second
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            delay(1_000L)
        }
    }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.18f).align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(animatedTop.copy(alpha = 0.48f), Color.Transparent)))
        )
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.18f).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, animatedBottom.copy(alpha = 0.48f))))
        )
    }
}

private suspend fun copySurface(surfaceView: SurfaceView, handler: Handler): Bitmap? =
    suspendCancellableCoroutine { continuation ->
        val bitmap = Bitmap.createBitmap(SAMPLE_WIDTH, SAMPLE_HEIGHT, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(surfaceView, bitmap, { result ->
                if (continuation.isActive) {
                    continuation.resume(if (result == PixelCopy.SUCCESS) bitmap else null)
                    if (result != PixelCopy.SUCCESS) bitmap.recycle()
                } else {
                    bitmap.recycle()
                }
            }, handler)
        } catch (_: IllegalArgumentException) {
            bitmap.recycle()
            if (continuation.isActive) continuation.resume(null)
        }
    }

private fun sampleCinemaScopeEdges(bitmap: Bitmap): Pair<Color, Color> {
    val half = bitmap.height / 2

    fun rowColor(y: Int): Color {
        var red = 0L
        var green = 0L
        var blue = 0L
        var count = 0
        for (x in 4 until bitmap.width - 4) {
            val pixel = bitmap.getPixel(x, y)
            red += (pixel shr 16) and 0xFF
            green += (pixel shr 8) and 0xFF
            blue += pixel and 0xFF
            count++
        }
        if (count == 0) return Color.Transparent
        val r = red / count
        val g = green / count
        val b = blue / count
        val luma = 0.2126 * r + 0.7152 * g + 0.0722 * b
        if (luma < 14.0) return Color.Transparent
        return Color(r / 255f, g / 255f, b / 255f)
    }

    val top = (0 until half).asSequence().map(::rowColor).firstOrNull { it.alpha > 0f } ?: Color.Transparent
    val bottom = (bitmap.height - 1 downTo half).asSequence().map(::rowColor)
        .firstOrNull { it.alpha > 0f } ?: Color.Transparent
    return top to bottom
}

private fun findSurfaceView(view: View): SurfaceView? {
    if (view is SurfaceView && view.holder.surface?.isValid == true) return view
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) {
            findSurfaceView(view.getChildAt(index))?.let { return it }
        }
    }
    return null
}

private const val SAMPLE_WIDTH = 48
private const val SAMPLE_HEIGHT = 27
