package ua.khanter.zoshyt

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    private val out = File("build/shots").apply { mkdirs() }

    private fun shot(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        FileOutputStream(File(out, "$name.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idle()

    private fun stroke(v: View, pts: List<Pair<Float, Float>>, stylus: Boolean = true) {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = if (stylus) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER })
        fun ev(action: Int, x: Float, y: Float, t: Long): MotionEvent {
            val c = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 0.5f + 0.5f * kotlin.math.sin(t / 7.0).toFloat() })
            return MotionEvent.obtain(0, t, action, 1, props, c, 0, 0, 1f, 1f, 0, 0, 0, 0)
        }
        v.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, pts[0].first, pts[0].second, 0))
        pts.forEachIndexed { i, p -> v.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, p.first, p.second, i.toLong() + 1)) }
        v.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, pts.last().first, pts.last().second, pts.size.toLong() + 1))
    }

    @Test
    fun screens() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Repo.init(ctx)
        val lib = Robolectric.buildActivity(LibraryActivity::class.java).setup()
        Repo.create("Щоденник", 0, 0, 0); Repo.create("Скетчі", 9, 1, 2); Repo.create("Рецепти", 5, 2, 1)
        val nb = Repo.create("Конспект", 1, 0, 0)
        lib.pause().resume(); idle()
        shot(lib.get().window.decorView, "01_library")

        for ((i, skin) in Skins.all.withIndex()) {
            Prefs(ctx).skin = skin.id
            val a = Robolectric.buildActivity(NotebookActivity::class.java, Intent(ctx, NotebookActivity::class.java).putExtra("id", nb.id)).setup()
            idle()
            val act = a.get()
            val host = (act.window.decorView.rootView as View)
            val pv = findPage(host)!!
            if (i == 0) {
                pv.edit.setText("Привіт! Це мій новий зошит.\nТекст лягає прямо на лінії, як у справжньому блокноті ✨\nА ще тут можна малювати S-Pen-ом.")
                idle()
                val pts = (0..60).map { k -> (200f + k * 9f) to (700f + 60f * kotlin.math.sin(k / 6.0).toFloat()) }
                pv.tool = Tool.NIB
                stroke(pv, pts)
                pv.tool = Tool.PEN
                stroke(pv, (0..40).map { k -> (300f + k * 12f) to (900f + k * 3f) })
                pv.tool = Tool.MARKER
                stroke(pv, (0..30).map { k -> (150f + k * 20f) to (FIRSTY) })
                pv.tool = Tool.TEXT
                val e = StickerMaker.emoji("🦋", Repo.imgDir(nb.id))
                pv.addSticker(Sticker(newId(), e.file, true, e.w, e.h, 820f, 1150f, 1f, -10f, 0))
                val bmp = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF4FA3FF.toInt()) }
                val f = File(Repo.imgDir(nb.id), "test.png"); FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                pv.addSticker(Sticker(newId(), "test.png", false, 300f, 200f, 420f, 1250f, 1f, 6f, SStyle.HOLO))
                pv.addSticker(Sticker(newId(), "test.png", false, 300f, 200f, 650f, 1420f, 0.8f, -8f, SStyle.POLAROID))
                pv.tool = Tool.PEN
                stroke(pv, (0..30).map { k -> (330f + k * 6f) to (1230f + k * 2f) })
                pv.tool = Tool.TEXT
                idle()
            }
            idle()
            shot(act.window.decorView, "02_note_${skin.id}")
            a.pause().stop().destroy()
            idle()
        }
    }

    @Test
    fun fontSizes() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Repo.init(ctx)
        for (f in 0..3) for (sc in listOf(0.6f, 1f, 1.5f)) {
            val nb = Repo.create("t", 0, 0, f).apply { textScale = sc }
            val p = Page.create().apply { text = "Привіт, зошите! Розмір ${(sc * 100).toInt()}%. Ґанок, щука, йогурт, їжак — Qyjg\nДругий рядок тексту\nТретій" }
            val b = Exporter.bitmap(ctx, nb, p, 1, Skins.all[0])
            FileOutputStream(File(out, "fs_${f}_${(sc * 100).toInt()}.png")).use { Bitmap.createBitmap(b, 0, 100, 1080, 380).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun alphaStickers() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Repo.init(ctx)
        val nb = Repo.create("alpha", 0, 0, 0)
        val dir = Repo.imgDir(nb.id)
        val tmp = File(ctx.cacheDir, "in").apply { mkdirs() }
        // 1) вирізаний «об'єкт»: кіт-силует на прозорому фоні з великими полями
        val cut = Bitmap.createBitmap(900, 700, Bitmap.Config.ARGB_8888)
        Canvas(cut).apply {
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            p.shader = android.graphics.LinearGradient(250f, 150f, 650f, 600f, 0xFFFF8A00.toInt(), 0xFFE91E63.toInt(), android.graphics.Shader.TileMode.CLAMP)
            drawCircle(450f, 420f, 180f, p)
            val ear = android.graphics.Path().apply { moveTo(300f, 330f); lineTo(330f, 160f); lineTo(420f, 260f); close(); moveTo(600f, 330f); lineTo(570f, 160f); lineTo(480f, 260f); close() }
            drawPath(ear, p)
        }
        val f1 = File(tmp, "cut.png"); FileOutputStream(f1).use { cut.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // 2) PNG з альфа-каналом, але повністю непрозорий
        val opaque = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF4FA3FF.toInt()) }
        val f2 = File(tmp, "opaque.png"); FileOutputStream(f2).use { opaque.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // 3) JPEG-фото
        val f3 = File(tmp, "photo.jpg"); FileOutputStream(f3).use { opaque.compress(Bitmap.CompressFormat.JPEG, 90, it) }

        val m1 = StickerMaker.fromBitmap(android.graphics.BitmapFactory.decodeFile(f1.path), dir)
        val m2 = StickerMaker.fromBitmap(android.graphics.BitmapFactory.decodeFile(f2.path), dir)
        val m3 = StickerMaker.fromBitmap(android.graphics.BitmapFactory.decodeFile(f3.path), dir)
        org.junit.Assert.assertTrue("cutout", m1.cut && m1.outline)
        org.junit.Assert.assertFalse("opaque png", m2.cut)
        org.junit.Assert.assertFalse("jpeg", m3.cut)

        val page = Page.create()
        page.stickers += Sticker(newId(), m1.file, true, m1.w, m1.h, 330f, 500f, 1f, -8f, 0, outline = true)
        page.stickers += Sticker(newId(), m1.file, true, m1.w, m1.h, 780f, 500f, 0.8f, 10f, 0, outline = false)
        page.stickers += Sticker(newId(), m2.file, false, m2.w, m2.h, 400f, 1000f, 1f, 5f, SStyle.STICKER)
        for (sk in listOf(Skins.all[0], Skins.all[1])) {
            val b = Exporter.bitmap(ctx, nb, page, 1, sk)
            FileOutputStream(File(out, "alpha_${sk.id}.png")).use { Bitmap.createBitmap(b, 0, 200, 1080, 1100).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun spacings() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Repo.init(ctx)
        for (paper in 0..1) for (sp in listOf(0.8f, 1f, 1.6f)) {
            val nb = Repo.create("t", 0, paper, 0).apply { spacing = sp; textScale = 1.1f }
            val p = Page.create().apply { text = "Інтервал ${(sp * 100).toInt()}% — текст лягає на лінії, навіть коли рядок переноситься сам собою далі.\nДругий рядок\nТретій" }
            val b = Exporter.bitmap(ctx, nb, p, 1, Skins.all[0])
            FileOutputStream(File(out, "sp_${paper}_${(sp * 100).toInt()}.png")).use { Bitmap.createBitmap(b, 0, 100, 1080, 520).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private val FIRSTY = (PageView.FIRST + PageView.BASE_LINE * 2 - 15).toFloat()

    private fun findPage(v: View): PageView? {
        if (v is PageView) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) findPage(v.getChildAt(i))?.let { return it }
        return null
    }
}
