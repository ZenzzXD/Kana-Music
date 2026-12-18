package zen.kana.app.data.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.io.File

/**
 * Kartu "Now Playing" untuk dibagikan sebagai gambar, terinspirasi dari
 * renderer cover Spotify: latar generatif dari warna cover, cover rounded,
 * judul/artis, progress bar dengan waktu, dan wordmark Kana.
 */
object NowPlayingCard {

    private const val W = 1080
    private const val H = 1620

    fun render(
        artwork: Bitmap?,
        title: String,
        artist: String,
        positionMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        outputFile: File
    ): File {
        val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val hue = artwork?.let { analyzeHue(it) } ?: 220f
        val accent = Color.HSVToColor(floatArrayOf(hue, 0.62f, 0.68f))
        val bgTop = Color.HSVToColor(floatArrayOf(hue, 0.42f, 0.13f))
        val bgBottom = Color.HSVToColor(floatArrayOf(hue, 0.38f, 0.06f))

        val bgPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, H.toFloat(),
                bgTop, bgBottom, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bgPaint)

        val glowPaint = Paint()
        glowPaint.shader = RadialGradient(
            W * 0.82f, H * 0.86f, W * 1.0f,
            intArrayOf(withAlpha(accent, 110), withAlpha(accent, 0)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, W.toFloat(), H.toFloat(), glowPaint)
        glowPaint.shader = RadialGradient(
            W * 0.12f, H * 0.10f, W * 0.8f,
            intArrayOf(withAlpha(accent, 60), withAlpha(accent, 0)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, W.toFloat(), H.toFloat(), glowPaint)

        val coverRect = RectF(90f, 150f, W - 90f, 150f + (W - 180f))
        drawCover(canvas, artwork, coverRect, accent)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 58f
            color = Color.WHITE
        }
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT
            textSize = 38f
            color = Color.argb(185, 255, 255, 255)
        }
        canvas.drawText(ellipsize(title, titlePaint, W - 192f), 96f, 1196f, titlePaint)
        canvas.drawText(ellipsize(artist, artistPaint, W - 192f), 96f, 1256f, artistPaint)

        val safeDuration = durationMs.coerceAtLeast(1L)
        val progress = (positionMs.toFloat() / safeDuration).coerceIn(0f, 1f)
        val barTop = 1330f
        val barLeft = 96f
        val barRight = W - 96f
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(55, 255, 255, 255) }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barTop + 9f), 4.5f, 4.5f, trackPaint)
        canvas.drawRoundRect(
            RectF(barLeft, barTop, barLeft + (barRight - barLeft) * progress, barTop + 9f),
            4.5f, 4.5f, fillPaint
        )
        val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawCircle(barLeft + (barRight - barLeft) * progress, barTop + 4.5f, 13f, knobPaint)

        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = 30f
            color = Color.argb(150, 255, 255, 255)
        }
        canvas.drawText(formatTime(positionMs), barLeft, barTop + 62f, timePaint)
        val remaining = "-" + formatTime((durationMs - positionMs).coerceAtLeast(0L))
        canvas.drawText(remaining, barRight - timePaint.measureText(remaining), barTop + 62f, timePaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 32f
            color = Color.WHITE
            letterSpacing = 0.35f
        }
        canvas.drawText("KANA", 96f, H - 94f, brandPaint)

        drawBars(canvas, W - 96f - 96f, H - 128f, accent, isPlaying)

        outputFile.parentFile?.mkdirs()
        outputFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return outputFile
    }

    private fun drawCover(canvas: Canvas, artwork: Bitmap?, rect: RectF, accent: Int) {
        val radius = 28f
        canvas.save()
        val path = android.graphics.Path().apply {
            addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW)
        }
        canvas.clipPath(path)
        if (artwork != null && !artwork.isRecycled) {
            val min = minOf(artwork.width, artwork.height)
            val sx = (artwork.width - min) / 2
            val sy = (artwork.height - min) / 2
            canvas.drawBitmap(
                artwork,
                Rect(sx, sy, sx + min, sy + min),
                rect,
                Paint(Paint.FILTER_BITMAP_FLAG)
            )
        } else {
            val fallback = Paint().apply {
                shader = LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    accent, Color.argb(255, 30, 12, 26), Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(rect, fallback)
        }
        canvas.restore()
    }

    private fun drawBars(canvas: Canvas, right: Float, centerY: Float, accent: Int, isPlaying: Boolean) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        val heights = if (isPlaying) floatArrayOf(26f, 40f, 18f, 34f) else floatArrayOf(12f, 12f, 12f, 12f)
        var x = right - heights.size * 16f
        for (height in heights) {
            canvas.drawRoundRect(
                RectF(x, centerY - height / 2f, x + 8f, centerY + height / 2f),
                4f, 4f, paint
            )
            x += 16f
        }
    }

    private fun analyzeHue(bitmap: Bitmap): Float {
        val sample = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
        var r = 0L
        var g = 0L
        var b = 0L
        val pixels = IntArray(24 * 24)
        sample.getPixels(pixels, 0, 24, 0, 0, 24, 24)
        for (pixel in pixels) {
            r += (pixel shr 16) and 0xFF
            g += (pixel shr 8) and 0xFF
            b += pixel and 0xFF
        }
        sample.recycle()
        val count = pixels.size.toFloat()
        val hsv = FloatArray(3)
        Color.RGBToHSV((r / count).toInt(), (g / count).toInt(), (b / count).toInt(), hsv)
        return hsv[0]
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsisWidth = paint.measureText("…")
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end)) > maxWidth - ellipsisWidth) end--
        return text.substring(0, end) + "…"
    }

    private fun formatTime(ms: Long): String {
        val seconds = (ms.coerceAtLeast(0L) / 1000L)
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
}
