package ua.khanter.zoshyt

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.view.MotionEvent
import android.view.ViewOutlineProvider
import android.view.animation.AccelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.hypot
import kotlin.math.min

/** Тримає сторінку: вписує в екран, зум двома пальцями, анімація перегортання. */
class PageHost(ctx: Context) : FrameLayout(ctx) {
    val page = PageView(ctx)
    private val flip = ImageView(ctx)
    var zoom = 1f; private set
    private var tx = 0f
    private var ty = 0f
    private var base = 1f
    private var fullH = 0
    private var lastW = 0
    var caretY = -1f

    init {
        clipChildren = true
        addView(page, LayoutParams(PageView.PW, PageView.PH))
        page.pivotX = 0f
        page.pivotY = 0f
        page.outlineProvider = ViewOutlineProvider.BOUNDS
        page.elevation = ctx.dp(6) / 1f
        addView(flip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        flip.visibility = GONE
        flip.scaleType = ImageView.ScaleType.FIT_XY
        flip.elevation = ctx.dp(10)
    }

    fun scale() = base * zoom

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w != lastW) { lastW = w; fullH = h } else if (h > fullH) fullH = h
        base = min(w / PageView.PW.toFloat(), fullH / PageView.PH.toFloat()) * 0.97f
        clamp(); apply()
        if (caretY >= 0 && page.edit.hasFocus()) post { ensureVisible(caretY) }
    }

    private fun clamp() {
        val s = scale()
        val pw = PageView.PW * s; val ph = PageView.PH * s
        tx = if (pw <= width) (width - pw) / 2 else tx.coerceIn(width - pw, 0f)
        ty = if (ph <= height) (height - ph) / 2 else ty.coerceIn(height - ph, 0f)
    }

    private fun apply() {
        val s = scale()
        page.scaleX = s; page.scaleY = s
        page.translationX = tx; page.translationY = ty
    }

    fun ensureVisible(pageY: Float) {
        caretY = pageY
        val s = scale()
        val sy = ty + pageY * s
        val bottom = height - context.dp(16)
        val top = context.dp(16)
        val lineTop = sy - page.line * 1.3f * s
        if (sy > bottom) ty -= sy - bottom else if (lineTop < top) ty += top - lineTop
        clamp(); apply()
    }

    fun pan(dx: Float, dy: Float) {
        tx += dx; ty += dy
        clamp(); apply()
    }

    fun resetZoom() {
        zoom = 1f; clamp(); apply()
    }

    fun visibleCenter(): PointF {
        val s = scale()
        return PointF(
            ((width / 2f - tx) / s).coerceIn(200f, PageView.PW - 200f),
            ((height / 2f - ty) / s).coerceIn(250f, PageView.PH - 250f)
        )
    }

    // ---------- Зум двома пальцями ----------

    private var d0 = 1f
    private var z0 = 1f
    private var mx0 = 0f
    private var my0 = 0f
    private var tx0 = 0f
    private var ty0 = 0f
    private var pinching = false

    private fun fingers(ev: MotionEvent): Boolean {
        for (i in 0 until ev.pointerCount) if (ev.getToolType(i) != MotionEvent.TOOL_TYPE_FINGER) return false
        return true
    }

    private fun startPinch(ev: MotionEvent) {
        pinching = true
        d0 = hypot(ev.getX(1) - ev.getX(0), ev.getY(1) - ev.getY(0)).coerceAtLeast(1f)
        mx0 = (ev.getX(0) + ev.getX(1)) / 2; my0 = (ev.getY(0) + ev.getY(1)) / 2
        z0 = zoom; tx0 = tx; ty0 = ty
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN && ev.pointerCount == 2 && fingers(ev)) {
            startPinch(ev); return true
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> if (ev.pointerCount == 2) startPinch(ev)
            MotionEvent.ACTION_MOVE -> if (pinching && ev.pointerCount >= 2) {
                val d = hypot(ev.getX(1) - ev.getX(0), ev.getY(1) - ev.getY(0))
                val z = (z0 * d / d0).coerceIn(1f, 5f)
                val mx = (ev.getX(0) + ev.getX(1)) / 2; val my = (ev.getY(0) + ev.getY(1)) / 2
                val s0 = base * z0
                val px = (mx0 - tx0) / s0; val py = (my0 - ty0) / s0
                zoom = z
                val s = scale()
                tx = mx - px * s; ty = my - py * s
                clamp(); apply()
            }
            MotionEvent.ACTION_POINTER_UP -> if (ev.pointerCount <= 2) pinching = false
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> pinching = false
        }
        return true
    }

    // ---------- Перегортання ----------

    fun flip(next: Boolean, swap: () -> Unit) {
        if (width == 0 || height == 0) { swap(); return }
        flip.animate().cancel()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(tx, ty)
        val s = scale()
        c.scale(s, s)
        page.draw(c)
        flip.setImageBitmap(bmp)
        flip.rotationY = 0f
        flip.alpha = 1f
        flip.pivotX = if (next) tx else tx + PageView.PW * s
        flip.pivotY = height / 2f
        flip.cameraDistance = 9000 * resources.displayMetrics.density
        flip.visibility = VISIBLE
        swap()
        flip.animate().rotationY(if (next) -90f else 90f).alpha(0.5f).setDuration(420)
            .setInterpolator(AccelerateInterpolator(1.3f))
            .withEndAction { flip.visibility = GONE; flip.setImageDrawable(null); flip.rotationY = 0f }
            .start()
    }
}
