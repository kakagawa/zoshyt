package ua.khanter.zoshyt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.util.LruCache
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

object StickerArt {
    private val cache = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun bitmap(dir: File, file: String): Bitmap? {
        val f = File(dir, file)
        cache.get(f.path)?.let { return it }
        val bytes = Repo.readImg(dir, file) ?: return null
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        cache.put(f.path, b)
        return b
    }

    fun clear() {
        cache.evictAll(); backCache.evictAll()
    }

    private val backCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Підкладка під вирізану наліпку: м'яка тінь + білий обідок по контуру (рахується один раз). */
    private fun backing(dir: File, file: String, b: Bitmap): Bitmap {
        val key = File(dir, file).path
        backCache.get(key)?.let { return it }
        val k = minOf(1f, 420f / max(b.width, b.height))
        val w = max(1, (b.width * k).toInt()); val h = max(1, (b.height * k).toInt())
        val small = Bitmap.createScaledBitmap(b, w, h, true)
        val alpha = small.extractAlpha()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out)
        val r = max(w, h) * 0.022f + 2f
        val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x50000000; maskFilter = BlurMaskFilter(r * 1.2f, BlurMaskFilter.Blur.NORMAL)
        }
        oc.drawBitmap(alpha, 0f, r * 0.9f, sp)
        val wp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        for (i in 0 until 24) {
            val a = i * 2 * PI / 24
            oc.drawBitmap(alpha, (cos(a) * r).toFloat(), (sin(a) * r).toFloat(), wp)
        }
        backCache.put(key, out)
        return out
    }

    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { setShadowLayer(16f, 0f, 7f, 0x55000000) }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val holoPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x50FFFFFF }
    private val tapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tapeStripe = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x30FFFFFF; strokeWidth = 5f }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val holder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFCCCCCC.toInt() }
    private val m = Matrix()
    private val rf = RectF()
    private val img = RectF()
    private val src = RectF()
    private val tmpPath = Path()
    private val tapeColors = intArrayOf(c(0xB8F8BBD0), c(0xB8B3E5FC), c(0xB8FFF59D), c(0xB8C5E1A5), c(0xB8D1C4E9), c(0xB8FFCCBC))
    private val holoColors = intArrayOf(c(0x55FF6EC7), c(0x55FFE66E), c(0x556EFFB4), c(0x556EC8FF), c(0x55B46EFF), c(0x55FF6EC7))

    fun draw(c: Canvas, s: Sticker, dir: File, skin: Skin) {
        val b = bitmap(dir, s.file)
        c.save()
        c.translate(s.cx, s.cy)
        c.rotate(s.rot)
        c.scale(s.scale, s.scale)
        val f = s.frame(rf)
        img.set(-s.w / 2, -s.h / 2, s.w / 2, s.h / 2)
        if (s.cut) {
            if (b != null) {
                if (s.outline) c.drawBitmap(backing(dir, s.file, b), null, img, bmpPaint)
                c.drawBitmap(b, null, img, bmpPaint)
            }
        } else when (s.style) {
            SStyle.STICKER -> {
                shadow.color = Color.WHITE
                c.drawRoundRect(f, 24f, 24f, shadow)
                drawImg(c, b, img, 12f)
            }
            SStyle.POLAROID -> {
                shadow.color = 0xFFFCFBF6.toInt()
                c.drawRect(f, shadow)
                drawImg(c, b, img, 0f)
            }
            SStyle.HOLO -> {
                shadow.color = Color.WHITE
                c.drawRoundRect(f, 30f, 30f, shadow)
                drawImg(c, b, img, 16f)
                holoPaint.shader = LinearGradient(f.left, f.top, f.right, f.bottom, holoColors, null, Shader.TileMode.CLAMP)
                c.drawRoundRect(f, 30f, 30f, holoPaint)
                c.save()
                c.clipRect(f)
                tmpPath.reset()
                val bw = (f.width() + f.height()) * 0.12f
                tmpPath.moveTo(f.left + f.width() * 0.15f, f.bottom)
                tmpPath.lineTo(f.left + f.width() * 0.15f + bw, f.bottom)
                tmpPath.lineTo(f.right - f.width() * 0.1f + bw, f.top)
                tmpPath.lineTo(f.right - f.width() * 0.1f, f.top)
                tmpPath.close()
                c.drawPath(tmpPath, shine)
                c.restore()
                starPaint.color = Color.WHITE
                sparkle(c, f.right - 24f, f.top + 26f, 22f, starPaint)
                sparkle(c, f.left + 28f, f.bottom - 30f, 14f, starPaint)
            }
            SStyle.TAPE -> {
                shadow.color = Color.WHITE
                c.drawRect(img, shadow)
                drawImg(c, b, img, 0f)
                val tc = tapeColors[abs(s.id.hashCode()) % tapeColors.size]
                tape(c, img.left + 18f, img.top + 10f, -38f, tc)
                tape(c, img.right - 18f, img.bottom - 10f, -38f, tc)
            }
            else -> {
                shadow.color = Color.WHITE
                c.drawRoundRect(img, 12f, 12f, shadow)
                drawImg(c, b, img, 12f)
            }
        }
        if (s.ink.isNotEmpty()) {
            c.save()
            c.clipRect(f)
            for (st in s.ink) Ink.draw(c, st, skin)
            c.restore()
        }
        c.restore()
    }

    private fun drawImg(c: Canvas, b: Bitmap?, r: RectF, rad: Float) {
        if (b == null) { c.drawRoundRect(r, rad, rad, holder); return }
        if (rad <= 0f) { c.drawBitmap(b, null, r, bmpPaint); return }
        val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        src.set(0f, 0f, b.width.toFloat(), b.height.toFloat())
        m.setRectToRect(src, r, Matrix.ScaleToFit.FILL)
        sh.setLocalMatrix(m)
        shaderPaint.shader = sh
        c.drawRoundRect(r, rad, rad, shaderPaint)
        shaderPaint.shader = null
    }

    private fun tape(c: Canvas, x: Float, y: Float, ang: Float, color: Int) {
        c.save()
        c.translate(x, y)
        c.rotate(ang)
        tapePaint.color = color
        c.drawRect(-80f, -22f, 80f, 22f, tapePaint)
        var i = -70f
        while (i < 80f) { c.drawLine(i, -22f, i + 14f, 22f, tapeStripe); i += 22f }
        c.restore()
    }

    fun sparkle(c: Canvas, x: Float, y: Float, r: Float, p: Paint) {
        tmpPath.reset()
        tmpPath.moveTo(x, y - r)
        tmpPath.quadTo(x, y, x + r, y)
        tmpPath.quadTo(x, y, x, y + r)
        tmpPath.quadTo(x, y, x - r, y)
        tmpPath.quadTo(x, y, x, y - r)
        tmpPath.close()
        c.drawPath(tmpPath, p)
    }
}

object StickerMaker {
    private fun png(b: Bitmap) = java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    class Made(val file: String, val w: Float, val h: Float, val cut: Boolean, val outline: Boolean = false)

    val emojis = listOf(
        "⭐", "🌟", "✨", "💖", "💕", "💘", "💋", "🦋", "🌈", "🍓", "🍒", "🌸", "🌼", "🎀", "👑", "💎",
        "🔥", "⚡", "☁️", "🌙", "☀️", "🐱", "🐶", "🐰", "🦄", "🍀", "🎵", "🎧", "📼", "💿", "📟", "📱",
        "🛼", "🍭", "🍦", "🧸", "👽", "😎", "🤘", "✌️", "😍", "🥺", "💅", "🕶️", "🎮", "🍕", "☕", "📌",
    )

    fun fromUri(ctx: Context, uri: Uri, dir: File): Made {
        val src = if (uri.scheme == "file") ImageDecoder.createSource(File(uri.path!!))
        else ImageDecoder.createSource(ctx.contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            val s = info.size
            val mx = max(s.width, s.height)
            if (mx > 1400) {
                val k = 1400f / mx
                dec.setTargetSize((s.width * k).toInt().coerceAtLeast(1), (s.height * k).toInt().coerceAtLeast(1))
            }
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        return fromBitmap(bmp, dir)
    }

    fun fromBitmap(src: Bitmap, dir: File): Made {
        val bmp = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
        cutout(bmp)?.let { cut ->
            val name = newId() + ".png"
            Repo.writeImg(dir, name, png(cut))
            val k = 400f / max(cut.width, cut.height)
            return Made(name, cut.width * k, cut.height * k, cut = true, outline = true)
        }
        val alpha = bmp.hasAlpha()
        val name = newId() + if (alpha) ".png" else ".jpg"
        val buf = java.io.ByteArrayOutputStream()
        bmp.compress(if (alpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, buf)
        Repo.writeImg(dir, name, buf.toByteArray())
        val k = 380f / max(bmp.width, bmp.height)
        return Made(name, bmp.width * k, bmp.height * k, false)
    }

    /**
     * Якщо картинка має справжню прозорість (вирізаний об'єкт із Галереї Samsung, PNG без фону) —
     * обрізає прозорі поля і додає запас під обідок. Інакше null.
     */
    private fun cutout(bmp: Bitmap): Bitmap? {
        if (!bmp.hasAlpha()) return null
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        var transparent = 0
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val a = px[row + x] ushr 24
                if (a < 200) transparent++
                if (a > 16) {
                    if (x < l) l = x
                    if (x > r) r = x
                    if (y < t) t = y
                    if (y > b) b = y
                }
            }
        }
        if (r < 0 || transparent < w * h / 50) return null
        val cw = r - l + 1; val ch = b - t + 1
        val pad = max(12, (max(cw, ch) * 0.06f).toInt())
        val out = Bitmap.createBitmap(cw + pad * 2, ch + pad * 2, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(bmp, android.graphics.Rect(l, t, r + 1, b + 1),
            android.graphics.Rect(pad, pad, pad + cw, pad + ch), null)
        return out
    }

    /** Емодзі з білим «вирізаним» контуром, як наліпки з 2000-х. */
    fun emoji(e: String, dir: File): Made {
        val size = 340
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 220f; textAlign = Paint.Align.CENTER }
        val glyph = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val fm = p.fontMetrics
        Canvas(glyph).drawText(e, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2, p)
        val alpha = glyph.extractAlpha()
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out)
        val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x48000000; maskFilter = BlurMaskFilter(12f, BlurMaskFilter.Blur.NORMAL) }
        oc.drawBitmap(alpha, 0f, 10f, sp)
        val wp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        for (i in 0 until 28) {
            val a = i * 2 * PI / 28
            oc.drawBitmap(alpha, (cos(a) * 15).toFloat(), (sin(a) * 15).toFloat(), wp)
        }
        oc.drawBitmap(glyph, 0f, 0f, null)
        val name = newId() + ".png"
        Repo.writeImg(dir, name, png(out))
        return Made(name, 210f, 210f, true)
    }
}
