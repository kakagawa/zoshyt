package ua.khanter.zoshyt

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.text.TextUtils
import android.text.TextPaint
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import kotlin.math.min

@SuppressLint("ViewConstructor")
class ToolButton(ctx: Context, icon: Int) : ImageView(ctx) {
    var active = false
        set(v) { field = v; invalidate() }
    private var accent = Color.BLUE
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setImageResource(icon)
        scaleType = ScaleType.CENTER
        background = RippleDrawable(ColorStateList.valueOf(0x22000000), null, ShapeDrawable(OvalShape()))
        isClickable = true
    }

    fun colors(tint: Int, accent: Int) {
        this.accent = accent
        imageTintList = ColorStateList.valueOf(if (active) accent else tint)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        if (active) {
            bg.color = withAlpha(accent, 0x30)
            val p = context.dp(4)
            c.drawRoundRect(p, p, width - p, height - p, context.dp(14), context.dp(14), bg)
        }
        super.onDraw(c)
    }
}

/** Кружечок кольору поточного інструмента. */
class ColorDot(ctx: Context) : View(ctx) {
    var color = Color.BLACK
        set(v) { field = v; invalidate() }
    var ringColor = Color.GRAY
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        background = RippleDrawable(ColorStateList.valueOf(0x22000000), null, ShapeDrawable(OvalShape()))
        isClickable = true
    }

    override fun onDraw(c: Canvas) {
        val r = min(width, height) / 2f - context.dp(10)
        p.style = Paint.Style.FILL; p.color = color
        c.drawCircle(width / 2f, height / 2f, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2); p.color = ringColor
        c.drawCircle(width / 2f, height / 2f, r + context.dp(3), p)
    }
}

class Swatch(ctx: Context, private val col: Int, private val auto: Boolean, private val ringCol: Int) : View(ctx) {
    var picked = false
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init { isClickable = true }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = min(width, height) / 2f - context.dp(6)
        p.style = Paint.Style.FILL; p.color = col
        c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1); p.color = withAlpha(ringCol, 0x50)
        c.drawCircle(cx, cy, r, p)
        if (auto) {
            p.style = Paint.Style.FILL; p.color = if (isLight(col)) Color.BLACK else Color.WHITE
            p.textSize = r * 0.9f; p.textAlign = Paint.Align.CENTER
            c.drawText("A", cx, cy + r * 0.32f, p)
        }
        if (picked) {
            p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2.5f); p.color = ringCol
            c.drawCircle(cx, cy, r + context.dp(3.5f), p)
        }
    }
}

/** Обкладинка зошита: шкіра/кольорова, корінець, гумка, наліпка з назвою. */
class CoverView(ctx: Context) : View(ctx) {
    var cover = 0
        set(v) { field = v; invalidate() }
    var title = ""
        set(v) { field = v; invalidate() }
    var fontIdx = 0
        set(v) { field = v; invalidate() }
    var showLabel = true
    var locked = false
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val noiseP = Paint().apply { shader = BitmapShader(PageView.noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rf = RectF()
    private val holoCover = intArrayOf(c(0xFFFFB3E6), c(0xFFB3D9FF), c(0xFFC9FFE5), c(0xFFFFF3B3), c(0xFFE0B3FF))

    init {
        outlineProvider = ViewOutlineProvider.BOUNDS
        elevation = ctx.dp(5)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cv = Covers.get(cover)
        val rad = min(w, h) * 0.07f
        path.reset()
        rf.set(0f, 0f, w, h)
        path.addRoundRect(rf, floatArrayOf(rad * 0.3f, rad * 0.3f, rad, rad, rad, rad, rad * 0.3f, rad * 0.3f), Path.Direction.CW)
        c.save()
        c.clipPath(path)
        if (cv.holo) {
            p.shader = LinearGradient(0f, 0f, w, h,
                holoCover, null, Shader.TileMode.CLAMP)
            c.drawRect(rf, p)
            p.shader = null
        } else {
            c.drawColor(cv.color)
        }
        c.drawRect(rf, noiseP)
        // корінець
        p.color = 0x40000000
        c.drawRect(0f, 0f, w * 0.09f, h, p)
        p.color = 0x22FFFFFF
        c.drawRect(w * 0.09f, 0f, w * 0.09f + context.dp(1.5f), h, p)
        // гумка
        p.color = if (isLight(cv.color) || cv.holo) 0xAA3A2A4A.toInt() else 0xCC111111.toInt()
        c.drawRect(w * 0.82f, 0f, w * 0.82f + min(w * 0.05f, context.dp(7)), h, p)
        c.restore()
        if (!showLabel) return
        // наліпка з назвою
        val lx = w * 0.2f; val lw = w * 0.56f
        val ly = h * 0.24f; val lh = h * 0.22f
        p.color = 0xFFF8F2E2.toInt()
        rf.set(lx, ly, lx + lw, ly + lh)
        c.drawRoundRect(rf, context.dp(4), context.dp(4), p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1); p.color = 0x55000000
        rf.inset(context.dp(3), context.dp(3))
        c.drawRoundRect(rf, context.dp(3), context.dp(3), p)
        p.style = Paint.Style.FILL
        tp.typeface = Fonts.tf(context, fontIdx)
        tp.color = 0xFF2A2A2A.toInt()
        tp.textAlign = Paint.Align.CENTER
        tp.textSize = lh * 0.5f
        val avail = lw - context.dp(10)
        while (tp.measureText(title) > avail && tp.textSize > lh * 0.3f) tp.textSize -= 1f
        val t = TextUtils.ellipsize(title, tp, avail, TextUtils.TruncateAt.END).toString()
        c.drawText(t, lx + lw / 2, ly + lh / 2 - (tp.ascent() + tp.descent()) / 2, tp)
        if (locked) {
            tp.typeface = null
            tp.textSize = lh * 0.42f
            c.drawText("🔒", lx + lw / 2, ly + lh + tp.textSize * 1.4f, tp)
        }
    }
}
