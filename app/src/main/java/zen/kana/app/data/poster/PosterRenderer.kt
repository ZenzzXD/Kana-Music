package zen.kana.app.data.poster

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Renderer poster lagu gaya Auralys — 4 kartu pemutar 3D di sekeliling foto.
 * Port dari auralys-poster.js (generateAuralysPoster + renderCard + makePose)
 * ke Android Canvas. Perspektif memakai Matrix.setPolyToPoly (4 titik).
 */
object PosterRenderer {

    private const val W = 1080
    private const val H = 1920
    private const val CW = 420f      // lebar kartu
    private const val CH = 700f      // tinggi kartu
    private const val CR = 46f       // radius sudut kartu
    private const val FOCAL = 1700f
    private const val CARD_SCALE = 2 // render kartu 2x untuk ketajaman

    // Posisi 4 kartu (acuan kanvas 1080x1920).
    private data class Pose(
        val cx: Float, val cy: Float,
        val yaw: Float, val pitch: Float, val roll: Float,
        val scale: Float
    )

    private val POSES = listOf(
        Pose(274f, 494f, -18f, -4f, 4f, 0.82f),
        Pose(842f, 434f, 18f, -4f, -3f, 0.84f),
        Pose(258f, 1216f, -18f, 5f, 3f, 0.82f),
        Pose(850f, 1241f, 18f, 5f, -4f, 0.84f)
    )

    private var boldTypeface: Typeface? = null
    private var medTypeface: Typeface? = null
    private var regTypeface: Typeface? = null

    private fun ensureFonts(ctx: Context) {
        if (boldTypeface == null) {
            boldTypeface = try { Typeface.createFromAsset(ctx.assets, "fonts/Poppins-Bold.ttf") } catch (_: Exception) { Typeface.DEFAULT_BOLD }
            medTypeface = try { Typeface.createFromAsset(ctx.assets, "fonts/Poppins-Medium.ttf") } catch (_: Exception) { Typeface.DEFAULT }
            regTypeface = try { Typeface.createFromAsset(ctx.assets, "fonts/Poppins-Regular.ttf") } catch (_: Exception) { Typeface.DEFAULT }
        }
    }

    /**
     * Render poster 1080x1920.
     * @param photo foto latar (akan di-cover-fit ke kanvas)
     * @param songs 1..4 lagu
     */
    fun render(ctx: Context, photo: Bitmap, songs: List<PosterRepository.PosterSong>, seed: Int = 0): Bitmap {
        ensureFonts(ctx)
        val output = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.parseColor("#0b0f1a"))

        // Background foto cover-fit.
        drawCoverFit(canvas, photo, 0f, 0f, W.toFloat(), H.toFloat())
        // Sedikit digelapkan agar kartu menonjol.
        canvas.drawColor(Color.argb(26, 0, 0, 0))

        val rnd = Random(if (seed != 0) seed else System.currentTimeMillis().toInt())
        val list = List(4) { songs[it % songs.size] }

        // Render tiap kartu ke bitmap, lalu gambar dengan proyeksi 3D.
        for (i in POSES.indices) {
            val song = list[i]
            val card = renderCard(song, rnd)
            drawCard3D(canvas, card, POSES[i])
            card.recycle()
        }
        return output
    }

    /* ── Render 1 kartu datar (port renderCard) ── */
    private fun renderCard(song: PosterRepository.PosterSong, rnd: Random): Bitmap {
        val w = (CW * CARD_SCALE).toInt()
        val h = (CH * CARD_SCALE).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val g = Canvas(bmp)
        g.scale(CARD_SCALE.toFloat(), CARD_SCALE.toFloat())

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Body kartu: gradient gelap rounded.
        val bodyPath = Path().apply { addRoundRect(RectF(1.5f, 1.5f, CW - 3, CH - 3), CR, CR, Path.Direction.CW) }
        paint.shader = LinearGradient(0f, 0f, 0f, CH,
            Color.argb(250, 66, 68, 77), Color.argb(250, 26, 27, 32), Shader.TileMode.CLAMP)
        g.drawPath(bodyPath, paint)
        paint.shader = null

        // Cover 360x360 di (30,30).
        val coverRect = RectF(30f, 30f, 390f, 390f)
        val coverPath = Path().apply { addRoundRect(coverRect, 30f, 30f, Path.Direction.CW) }
        g.save(); g.clipPath(coverPath)
        val cover = song.cover
        if (cover != null) drawCoverFit(g, cover, 30f, 30f, 360f, 360f)
        else drawPlaceholderCover(g, song.title, song.artist, rnd, 30f, 30f, 360f)
        // kilau cover
        paint.shader = LinearGradient(30f, 30f, 390f, 390f,
            intArrayOf(Color.argb(30, 255, 255, 255), Color.argb(0, 255, 255, 255)),
            floatArrayOf(0f, 0.4f), Shader.TileMode.CLAMP)
        g.drawRect(30f, 30f, 390f, 390f, paint)
        paint.shader = null
        g.restore()

        // Judul & artis.
        paint.typeface = boldTypeface
        paint.textSize = 41f
        paint.color = Color.WHITE
        val title = fitText(paint, song.title.ifBlank { song.query }, 308f)
        g.drawText(title, 30f, 462f, paint)

        paint.typeface = regTypeface
        paint.textSize = 27f
        paint.color = Color.argb(173, 255, 255, 255)
        g.drawText(fitText(paint, song.artist, 308f), 30f, 500f, paint)

        // Hati.
        drawHeart(g, 372f, 456f, 26f)

        // Progress bar.
        val dur = if (song.durationSec > 0) song.durationSec else 150 + rnd.nextInt(110)
        val p = 0.22f + rnd.nextFloat() * 0.5f
        val px0 = 30f; val px1 = 390f; val py = 556f
        paint.strokeCap = Paint.Cap.ROUND; paint.strokeWidth = 5f
        paint.color = Color.argb(64, 255, 255, 255)
        g.drawLine(px0, py, px1, py, paint)
        val fx = px0 + (px1 - px0) * p
        paint.color = Color.argb(235, 255, 255, 255)
        g.drawLine(px0, py, fx, py, paint)
        paint.color = Color.WHITE
        g.drawCircle(fx, py, 8f, paint)

        paint.typeface = regTypeface
        paint.textSize = 18f
        paint.color = Color.argb(153, 255, 255, 255)
        g.drawText(fmt((dur * p).toInt()), 30f, 592f, paint)
        paint.textAlign = Paint.Align.RIGHT
        g.drawText("-" + fmt((dur * (1 - p)).toInt()), 390f, 592f, paint)
        paint.textAlign = Paint.Align.LEFT

        // Kontrol: prev | pause | next.
        paint.color = Color.WHITE
        paint.style = Paint.Style.FILL
        drawTriangle(g, 112f, 612f, 26f, 30f, -1, paint)
        drawTriangle(g, 134f, 612f, 26f, 30f, -1, paint)
        paint.style = Paint.Style.FILL
        val pausePath = Path()
        pausePath.addRoundRect(RectF(192f, 610f, 204f, 644f), 4f, 4f, Path.Direction.CW)
        pausePath.addRoundRect(RectF(216f, 610f, 228f, 644f), 4f, 4f, Path.Direction.CW)
        g.drawPath(pausePath, paint)
        drawTriangle(g, 262f, 612f, 26f, 30f, 1, paint)
        drawTriangle(g, 284f, 612f, 26f, 30f, 1, paint)

        // Volume bar.
        val vy = 674f
        val vol = 0.3f + rnd.nextFloat() * 0.5f
        drawSpeaker(g, 30f, vy, 0.6f)
        paint.strokeCap = Paint.Cap.ROUND; paint.strokeWidth = 4f
        paint.color = Color.argb(64, 255, 255, 255)
        g.drawLine(74f, vy, 346f, vy, paint)
        paint.color = Color.argb(204, 255, 255, 255)
        g.drawLine(74f, vy, 74f + 272f * vol, vy, paint)
        drawSpeaker(g, 362f, vy, 0.6f)

        // Gloss atas + border.
        g.save()
        g.clipPath(bodyPath)
        paint.shader = LinearGradient(0f, 0f, CW, CH * 0.55f,
            intArrayOf(Color.argb(40, 255, 255, 255), Color.argb(8, 255, 255, 255), Color.argb(0, 255, 255, 255)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        g.drawRect(0f, 0f, CW, CH, paint)
        paint.shader = null
        g.restore()

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f
        paint.shader = LinearGradient(0f, 0f, CW, CH,
            intArrayOf(Color.argb(115, 255, 255, 255), Color.argb(20, 255, 255, 255), Color.argb(64, 255, 255, 255)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        g.drawPath(Path().apply { addRoundRect(RectF(1.5f, 1.5f, CW - 3, CH - 3), CR, CR, Path.Direction.CW) }, paint)
        paint.shader = null
        paint.style = Paint.Style.FILL

        return bmp
    }

    /* ── Proyeksi 3D + gambar kartu (port makePose + warpPerspective) ── */
    private fun drawCard3D(canvas: Canvas, card: Bitmap, pose: Pose) {
        val rad = Math.PI / 180.0
        val cr = cos(pose.roll * rad).toFloat(); val sr = sin(pose.roll * rad).toFloat()
        val cp = cos(pose.pitch * rad).toFloat(); val sp = sin(pose.pitch * rad).toFloat()
        val cy = cos(pose.yaw * rad).toFloat(); val sy = sin(pose.yaw * rad).toFloat()

        fun project(u: Float, v: Float): FloatArray {
            var x = u * pose.scale
            var y = v * pose.scale
            var z = 0f
            // roll
            var t = x * cr - y * sr; y = x * sr + y * cr; x = t
            // pitch
            t = y * cp - z * sp; z = y * sp + z * cp; y = t
            // yaw
            t = x * cy + z * sy; z = -x * sy + z * cy; x = t
            val wx = x + (pose.cx - W / 2f)
            val wy = y + (pose.cy - H / 2f)
            val wz = z + FOCAL
            return floatArrayOf(W / 2f + FOCAL * wx / wz, H / 2f + FOCAL * wy / wz)
        }

        val hw = CW / 2f
        val hh = CH / 2f
        val tl = project(-hw, -hh)
        val tr = project(hw, -hh)
        val br = project(hw, hh)
        val bl = project(-hw, hh)

        val src = floatArrayOf(0f, 0f, card.width.toFloat(), 0f, card.width.toFloat(), card.height.toFloat(), 0f, card.height.toFloat())
        val dst = floatArrayOf(tl[0], tl[1], tr[0], tr[1], br[0], br[1], bl[0], bl[1])

        // Shadow lembut (quad gelap digeser).
        val shadowPath = Path().apply {
            moveTo(tl[0] + 8f, tl[1] + 22f); lineTo(tr[0] + 8f, tr[1] + 22f)
            lineTo(br[0] + 8f, br[1] + 22f); lineTo(bl[0] + 8f, bl[1] + 22f); close()
        }
        val sp2 = Paint(Paint.ANTI_ALIAS_FLAG)
        sp2.color = Color.argb(90, 0, 0, 0)
        sp2.maskFilter = android.graphics.BlurMaskFilter(22f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        canvas.drawPath(shadowPath, sp2)

        val m = Matrix()
        val ok = m.setPolyToPoly(src, 0, dst, 0, 4)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFilterBitmap = true
            isDither = true
        }
        if (ok) canvas.drawBitmap(card, m, paint) else canvas.drawBitmap(card, null, RectF(tl[0], tl[1], br[0], br[1]), paint)
    }

    /* ── helpers gambar ── */
    private fun drawCoverFit(c: Canvas, img: Bitmap, x: Float, y: Float, w: Float, h: Float) {
        val s = maxOf(w / img.width, h / img.height)
        val sw = (w / s).toInt(); val sh = (h / s).toInt()
        val left = (img.width - sw) / 2
        val top = (img.height - sh) / 2
        val src = android.graphics.Rect(left, top, left + sw, top + sh)
        val dst = RectF(x, y, x + w, y + h)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
        c.drawBitmap(img, src, dst, p)
    }

    private fun drawPlaceholderCover(g: Canvas, title: String, artist: String, rnd: Random, x: Float, y: Float, size: Float) {
        val h1 = rnd.nextInt(360); val h2 = (h1 + 40 + rnd.nextInt(120)) % 360
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(x, y, x + size, y + size,
            Color.HSVToColor(floatArrayOf(h1.toFloat(), 0.7f, 0.48f)),
            Color.HSVToColor(floatArrayOf(h2.toFloat(), 0.75f, 0.22f)), Shader.TileMode.CLAMP)
        g.drawRect(x, y, x + size, y + size, p)
        p.shader = null
        for (i in 0 until 5) {
            val cxx = x + rnd.nextFloat() * size
            val cyy = y + rnd.nextFloat() * size
            val rr = 70f + rnd.nextFloat() * 190f
            p.color = Color.HSVToColor(floatArrayOf(((h1 + rnd.nextInt(90)) % 360).toFloat(), 0.8f, 0.65f))
            p.alpha = (30 + rnd.nextInt(36))
            g.drawCircle(cxx, cyy, rr, p)
        }
        p.alpha = 255
        p.color = Color.argb(235, 255, 255, 255)
        p.typeface = boldTypeface
        p.textSize = 64f
        g.drawText(fitText(p, title.ifBlank { "?" }, size - 100f), x + 50f, y + size - 100f, p)
    }

    private fun drawHeart(g: Canvas, cx: Float, cy: Float, s: Float) {
        val t = s / 2
        val p = Path()
        p.moveTo(cx, cy + t * 0.95f)
        p.cubicTo(cx - t * 2.1f, cy - t * 0.1f, cx - t * 1.0f, cy - t * 1.55f, cx, cy - t * 0.45f)
        p.cubicTo(cx + t * 1.0f, cy - t * 1.55f, cx + t * 2.1f, cy - t * 0.1f, cx, cy + t * 0.95f)
        p.close()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2.6f; strokeJoin = Paint.Join.ROUND
            color = Color.argb(217, 255, 255, 255)
        }
        g.drawPath(p, paint)
    }

    private fun drawTriangle(g: Canvas, x: Float, y: Float, w: Float, h: Float, dir: Int, paint: Paint) {
        val p = Path()
        if (dir > 0) { p.moveTo(x, y); p.lineTo(x + w, y + h / 2); p.lineTo(x, y + h) }
        else { p.moveTo(x + w, y); p.lineTo(x, y + h / 2); p.lineTo(x + w, y + h) }
        p.close()
        paint.style = Paint.Style.FILL
        g.drawPath(p, paint)
    }

    private fun drawSpeaker(g: Canvas, x: Float, y: Float, a: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.argb((255 * a).toInt(), 255, 255, 255)
        paint.style = Paint.Style.FILL
        val p = Path()
        p.moveTo(x, y - 5f); p.lineTo(x + 6f, y - 5f); p.lineTo(x + 13f, y - 11f)
        p.lineTo(x + 13f, y + 11f); p.lineTo(x + 6f, y + 5f); p.lineTo(x, y + 5f); p.close()
        g.drawPath(p, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.4f; paint.strokeCap = Paint.Cap.ROUND
        g.drawArc(RectF(x + 7f, y - 7f, x + 21f, y + 7f), -51f, 102f, false, paint)
        g.drawArc(RectF(x + 1f, y - 13f, x + 27f, y + 13f), -51f, 102f, false, paint)
    }

    private fun fitText(paint: Paint, text: String, maxW: Float): String {
        if (text.isEmpty()) return text
        if (paint.measureText(text) <= maxW) return text
        var t = text
        while (t.length > 1 && paint.measureText("$t…") > maxW) t = t.dropLast(1)
        return t.trimEnd() + "…"
    }

    private fun fmt(sec: Int): String = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"
}
