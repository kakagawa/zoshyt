package ua.khanter.zoshyt

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.ContentInfo
import android.view.MotionEvent
import android.view.OnReceiveContentListener
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.random.Random

/** EditText, що не скролиться і тримає базові лінії тексту точно на лініях зошита. */
class LinedEdit(ctx: Context) : EditText(ctx) {
    var target = 0
    var lineH = PageView.BASE_LINE
    var onSel: ((Int) -> Unit)? = null

    override fun scrollTo(x: Int, y: Int) = super.scrollTo(0, 0)

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onSel?.invoke(selEnd)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        fix()
    }

    fun fix() {
        val lay = layout ?: return
        if (lay.lineCount == 0 || target == 0) return
        val d = target - (totalPaddingTop + lay.getLineBaseline(0))
        if (d != 0 && abs(d) < 300) setPadding(paddingLeft, paddingTop + d, paddingRight, paddingBottom)
        if (lay.lineCount >= 2) {
            val dl = lineH - (lay.getLineBaseline(1) - lay.getLineBaseline(0))
            if (dl != 0 && abs(dl) < 100) setLineSpacing(lineSpacingExtra + dl, 1f)
        }
    }
}

@SuppressLint("ViewConstructor")
class PageView(context: Context, private val interactive: Boolean = true) : FrameLayout(context) {

    interface Listener {
        fun onChanged()
        fun onSelection(s: Sticker?)
        fun onHistory()
        fun onSwipe(next: Boolean)
        fun onPan(dx: Float, dy: Float)
        fun onOverflow(text: String, follow: Boolean, cursor: Int)
        fun onStylus()
        fun onCaret(y: Float)
        fun onImage(uri: Uri)
    }

    companion object {
        const val PW = 1080
        const val PH = 1620
        const val BASE_LINE = 68
        const val FIRST = 216
        const val MARGIN = 132f
        const val BASE_OFF = 4
        const val MIN_SPACING = 0.8f
        const val MAX_SPACING = 1.6f
        const val MIN_SCALE = 0.7f
        const val MAX_SCALE = 1.4f

        val noise: Bitmap by lazy {
            val n = 160
            val r = Random(7)
            val px = IntArray(n * n) {
                val v = if (r.nextBoolean()) 0 else 255
                Color.argb(r.nextInt(22), v, v, v)
            }
            Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
        }
        private val dateFmt = SimpleDateFormat("d MMMM yyyy", Locale("uk"))
        private val sparkleColors = intArrayOf(c(0xFFFF4FA3), c(0xFFB46CFF), c(0xFFFFC94F), c(0xFF6FD3FF))
    }

    private class Snap(val strokes: List<Stroke>, val stickers: List<Sticker>)

    var listener: Listener? = null
    var page: Page = Page.create(); private set
    var number = 1; private set
    var skin: Skin = Skins.all[0]
        set(v) { field = v; applySkin() }
    var paper = 0
        set(v) { field = v; invalidate() }
    var font = 0
        set(v) { field = v; configureText() }
    var textScale = 1f
        set(v) { field = v.coerceIn(MIN_SCALE, MAX_SCALE); configureText() }
    /** Міжрядковий інтервал: множник відстані між лініями зошита. */
    var spacing = 1f
        set(v) { field = v.coerceIn(MIN_SPACING, MAX_SPACING); line = Math.round(BASE_LINE * field); configureText() }
    var line = BASE_LINE; private set
    val lines get() = (PH - 70 - FIRST) / line + 1
    var dir: File = context.filesDir
    var tool = Tool.TEXT
        set(v) { field = v; onToolChanged() }
    var inkTool = Tool.PEN
    var fingerDraw = true
    val colors = IntArray(6)
    val widths = FloatArray(6) { Palette.defWidth(it) }
    var selected: Sticker? = null; private set

    val edit = LinedEdit(context)
    private val inkLayer = InkLayer()
    private val over = Overlay()
    private var binding = false

    private val undoStack = ArrayDeque<Snap>()
    private val redoStack = ArrayDeque<Snap>()
    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()

    init {
        setWillNotDraw(false)
        edit.background = null
        edit.gravity = Gravity.TOP or Gravity.START
        edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        edit.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        edit.isVerticalScrollBarEnabled = false
        edit.setHorizontallyScrolling(false)
        if (interactive) edit.hint = "Почни писати…" else {
            edit.isCursorVisible = false
            edit.isFocusable = false
        }
        addView(edit, LayoutParams(PW, PH))
        addView(inkLayer, LayoutParams(PW, PH))
        addView(over, LayoutParams(PW, PH))
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable) {
                if (binding) return
                page.text = s.toString()
                listener?.onChanged()
                post { checkOverflow() }
            }
        })
        edit.onSel = { if (!binding && edit.hasFocus()) post { reportCaret() } }
        if (interactive && Build.VERSION.SDK_INT >= 31) {
            edit.setOnReceiveContentListener(arrayOf("image/*"), OnReceiveContentListener { _: View, payload: ContentInfo ->
                val clip = payload.clip
                var images = 0
                for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { images++; listener?.onImage(it) }
                if (images == clip.itemCount) null else payload
            })
        }
        configureText()
        applySkin()
        onToolChanged()
    }

    // ---------- Текст ----------

    private fun configureText() {
        edit.typeface = Fonts.tf(context, font)
        edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, Fonts.sizes[font] * textScale)
        edit.includeFontPadding = false
        edit.isFallbackLineSpacing = false
        val fm = edit.paint.fontMetricsInt
        edit.lineH = line
        edit.setLineSpacing((line - (fm.descent - fm.ascent)).toFloat(), 1f)
        edit.target = FIRST - BASE_OFF
        edit.setPadding(MARGIN.toInt() + 18, FIRST - BASE_OFF + fm.ascent, 52, 0)
        invalidate()
        if (interactive && !binding) post { checkOverflow() }
    }

    private fun applySkin() {
        edit.setTextColor(skin.ink)
        edit.setHintTextColor(withAlpha(skin.ink, 0x55))
        edit.highlightColor = withAlpha(skin.accent, 0x44)
        if (skin.fx == Fx.NEON) edit.setShadowLayer(10f, 0f, 0f, skin.ink) else edit.setShadowLayer(0f, 0f, 0f, 0)
        edit.textCursorDrawable = GradientDrawable().apply { setColor(skin.accent); setSize(4, BASE_LINE - 14) }
        invalidate(); inkLayer.invalidate(); over.invalidate()
    }

    private fun checkOverflow() {
        val lay = edit.layout ?: return
        if (lay.lineCount <= lines) return
        val cut = lay.getLineStart(lines)
        val ed = edit.text
        val overflow = ed.subSequence(cut, ed.length).toString()
        val sel = edit.selectionEnd
        binding = true
        ed.delete(cut, ed.length)
        if (ed.isNotEmpty() && ed[ed.length - 1] == '\n') ed.delete(ed.length - 1, ed.length)
        binding = false
        page.text = ed.toString()
        listener?.onChanged()
        listener?.onOverflow(overflow, sel >= cut, (sel - cut).coerceAtLeast(0))
    }

    private fun reportCaret() {
        val lay = edit.layout ?: return
        val sel = edit.selectionEnd.coerceAtLeast(0)
        val line = lay.getLineForOffset(sel)
        listener?.onCaret((edit.totalPaddingTop + lay.getLineBottom(line)).toFloat() + 12f)
    }

    private fun placeCaretAt(y: Float) {
        val lay = edit.layout ?: return
        val idx = ceil((y - 12 - FIRST) / line).toInt().coerceIn(0, lines - 1)
        if (idx > lay.lineCount - 1) {
            edit.text.append("\n".repeat(idx - (lay.lineCount - 1)))
            edit.setSelection(edit.text.length)
        }
    }

    // ---------- Сторінка ----------

    fun bind(p: Page, num: Int) {
        page = p; number = num
        undoStack.clear(); redoStack.clear()
        curN = 0; erasing = false; selected = null
        binding = true
        edit.setText(p.text)
        binding = false
        invalidate(); inkLayer.invalidate(); over.invalidate()
        listener?.onSelection(null)
        listener?.onHistory()
        if (interactive) post { checkOverflow() }
    }

    private fun snap() = Snap(page.strokes.toList(), page.stickers.map { it.copy() })

    private fun pushSnap(s: Snap) {
        undoStack.addLast(s)
        if (undoStack.size > 80) undoStack.removeFirst()
        redoStack.clear()
        listener?.onHistory()
    }

    private fun pushUndo() = pushSnap(snap())

    private fun restore(s: Snap) {
        page.strokes = s.strokes.toMutableList()
        page.stickers = s.stickers.map { it.copy() }.toMutableList()
        val selId = selected?.id
        selected = page.stickers.firstOrNull { it.id == selId }
        listener?.onSelection(selected)
        inkLayer.invalidate(); over.invalidate()
        listener?.onChanged(); listener?.onHistory()
    }

    fun undo() {
        val s = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(snap()); restore(s)
    }

    fun redo() {
        val s = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(snap()); restore(s)
    }

    fun clearInk() {
        if (page.strokes.isEmpty() && page.stickers.all { it.ink.isEmpty() }) return
        pushUndo()
        page.strokes.clear()
        page.stickers.forEach { it.ink = mutableListOf() }
        inkLayer.invalidate(); listener?.onChanged()
    }

    // ---------- Наліпки ----------

    fun addSticker(s: Sticker) {
        pushUndo()
        page.stickers.add(s)
        inkLayer.invalidate(); listener?.onChanged()
    }

    fun select(s: Sticker?) {
        selected = s
        listener?.onSelection(s)
        over.invalidate()
    }

    fun deleteSelected() {
        val s = selected ?: return
        pushUndo(); page.stickers.remove(s); select(null)
        inkLayer.invalidate(); listener?.onChanged()
    }

    fun bringFront() {
        val s = selected ?: return
        pushUndo(); page.stickers.remove(s); page.stickers.add(s)
        inkLayer.invalidate(); listener?.onChanged()
    }

    /** Повертає назву нового стилю. */
    fun cycleStyle(): String {
        val s = selected ?: return ""
        pushUndo()
        if (s.cut) {
            s.outline = !s.outline
            inkLayer.invalidate(); over.invalidate(); listener?.onChanged()
            return if (s.outline) "Контур" else "Без контуру"
        }
        s.style = (s.style + 1) % SStyle.names.size
        inkLayer.invalidate(); over.invalidate(); listener?.onChanged()
        return SStyle.names[s.style]
    }

    fun clearStickerInk() {
        val s = selected ?: return
        if (s.ink.isEmpty()) return
        pushUndo(); s.ink = mutableListOf()
        inkLayer.invalidate(); listener?.onChanged()
    }

    fun duplicate() {
        val s = selected ?: return
        val d = Sticker(newId(), s.file, s.cut, s.w, s.h, s.cx + 40, s.cy + 40, s.scale, s.rot + 6, s.style, s.ink.toMutableList(), s.outline)
        addSticker(d); select(d)
    }

    private fun hitSticker(x: Float, y: Float): Sticker? = page.stickers.lastOrNull { it.contains(x, y) }

    // ---------- Інструменти ----------

    private fun onToolChanged() {
        val text = tool == Tool.TEXT && interactive
        edit.isFocusable = text
        edit.isFocusableInTouchMode = text
        if (!text) edit.clearFocus()
        if (tool != Tool.HAND && selected != null) select(null)
        if (Tool.isInk(tool)) inkTool = tool
        over.invalidate()
    }

    // ---------- Дотики ----------

    private enum class Route { NONE, INK, TEXT, HAND, NAV }

    private var route = Route.NONE

    private fun isStylus(ev: MotionEvent, i: Int): Boolean {
        val t = ev.getToolType(i)
        return t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!interactive) return false
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            val stylus = isStylus(ev, 0)
            if (stylus) listener?.onStylus()
            route = when {
                tool == Tool.HAND -> Route.HAND
                stylus -> Route.INK
                tool == Tool.TEXT -> Route.TEXT
                fingerDraw -> Route.INK
                else -> Route.NAV
            }
        }
        val res = when (route) {
            Route.INK -> { handleInk(ev); true }
            Route.HAND -> { handleHand(ev); true }
            Route.NAV -> { handleNav(ev); true }
            Route.TEXT -> { handleTextTap(ev); super.dispatchTouchEvent(ev) }
            Route.NONE -> false
        }
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) route = Route.NONE
        return res
    }

    // --- Текстовий тап: тап нижче тексту ставить курсор на потрібну лінію
    private var tapX = 0f
    private var tapY = 0f
    private var tapT = 0L

    private fun handleTextTap(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { tapX = ev.x; tapY = ev.y; tapT = ev.eventTime }
            MotionEvent.ACTION_UP -> if (hypot(ev.x - tapX, ev.y - tapY) < 24 && ev.eventTime - tapT < 350) {
                val y = ev.y
                post { placeCaretAt(y) }
            }
        }
    }

    // --- Навігація: свайп гортає, тягання панорамує при зумі
    private var navX = 0f
    private var navY = 0f
    private var navLX = 0f
    private var navLY = 0f
    private var navT = 0L

    private fun handleNav(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { navX = ev.rawX; navY = ev.rawY; navLX = navX; navLY = navY; navT = ev.eventTime }
            MotionEvent.ACTION_MOVE -> {
                listener?.onPan(ev.rawX - navLX, ev.rawY - navLY)
                navLX = ev.rawX; navLY = ev.rawY
            }
            MotionEvent.ACTION_UP -> {
                val dx = ev.rawX - navX; val dy = ev.rawY - navY
                if (abs(dx) > context.dp(70) && abs(dx) > 1.6f * abs(dy) && ev.eventTime - navT < 700) listener?.onSwipe(dx < 0)
            }
        }
    }

    // --- Чорнило
    private var inkId = -1
    private var stylusStroke = false
    private var erasing = false
    private var cur = FloatArray(3 * 512)
    private var curN = 0
    private var curTool = Tool.PEN
    private var curColor = 0
    private var curWidth = 6f
    private var curTarget: Sticker? = null
    private var pending: Snap? = null
    private var dirty = false
    private var ex = -1f
    private var ey = -1f
    private val tmp = FloatArray(2)

    private fun effectiveTool(ev: MotionEvent, i: Int): Int {
        if (ev.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER) return Tool.ERASER
        if (isStylus(ev, i) && (ev.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) return Tool.ERASER
        return if (Tool.isInk(tool) || tool == Tool.ERASER) tool else inkTool
    }

    private fun handleInk(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> startInk(ev, 0)
            MotionEvent.ACTION_POINTER_DOWN -> {
                val i = ev.actionIndex
                if (!stylusStroke && isStylus(ev, i)) { cancelInk(); startInk(ev, i) }
            }
            MotionEvent.ACTION_MOVE -> {
                val i = ev.findPointerIndex(inkId)
                if (i < 0) return
                val stylus = isStylus(ev, i)
                for (h in 0 until ev.historySize) feed(ev.getHistoricalX(i, h), ev.getHistoricalY(i, h), if (stylus) ev.getHistoricalPressure(i, h) else 0.65f)
                feed(ev.getX(i), ev.getY(i), if (stylus) ev.getPressure(i) else 0.65f)
            }
            MotionEvent.ACTION_POINTER_UP -> if (ev.getPointerId(ev.actionIndex) == inkId) finishInk()
            MotionEvent.ACTION_UP -> finishInk()
            MotionEvent.ACTION_CANCEL -> cancelInk()
        }
    }

    private fun startInk(ev: MotionEvent, i: Int) {
        inkId = ev.getPointerId(i)
        stylusStroke = isStylus(ev, i)
        if (stylusStroke) parent?.requestDisallowInterceptTouchEvent(true)
        val t = effectiveTool(ev, i)
        val x = ev.getX(i); val y = ev.getY(i)
        erasing = t == Tool.ERASER
        if (erasing) {
            pending = snap(); dirty = false
            ex = x; ey = y
            eraseSeg(x, y, x, y)
            over.invalidate()
            return
        }
        curTool = t; curColor = colors[t]; curWidth = widths[t]; curN = 0
        curTarget = hitSticker(x, y)
        curTarget?.let { curWidth /= it.scale }
        feed(x, y, if (stylusStroke) ev.getPressure(i) else 0.65f)
    }

    private fun feed(x: Float, y: Float, p: Float) {
        if (erasing) {
            eraseSeg(ex, ey, x, y); ex = x; ey = y
            over.invalidate(); return
        }
        var lx = x; var ly = y
        curTarget?.let { it.toLocal(x, y, tmp); lx = tmp[0]; ly = tmp[1] }
        if (curN >= 3) {
            val dx = lx - cur[curN - 3]; val dy = ly - cur[curN - 2]
            if (dx * dx + dy * dy < 1.5f) return
        }
        if (curN + 3 > cur.size) cur = cur.copyOf(cur.size * 2)
        cur[curN++] = lx; cur[curN++] = ly; cur[curN++] = p
        over.invalidate()
    }

    private fun finishInk() {
        inkId = -1
        if (erasing) {
            erasing = false; ex = -1f
            if (dirty) { pending?.let { pushSnap(it) }; listener?.onChanged() }
            pending = null
            over.invalidate(); return
        }
        if (curN == 0) return
        val s = Stroke(curTool, curColor, curWidth, cur.copyOf(curN))
        pushUndo()
        val target = curTarget
        if (target != null && page.stickers.contains(target)) target.ink.add(s) else page.strokes.add(s)
        curN = 0; curTarget = null
        inkLayer.invalidate(); over.invalidate()
        listener?.onChanged()
    }

    private fun cancelInk() {
        if (erasing) { finishInk(); return }
        inkId = -1; curN = 0; curTarget = null
        over.invalidate()
    }

    private fun eraseSeg(x0: Float, y0: Float, x1: Float, y1: Float) {
        val r = widths[Tool.ERASER]
        val d = hypot(x1 - x0, y1 - y0)
        val steps = max(1, ceil(d / (r * 0.5f)).toInt())
        for (k in 0..steps) {
            val t = k.toFloat() / steps
            eraseAt(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, r)
        }
    }

    private fun eraseAt(x: Float, y: Float, r: Float) {
        if (page.strokes.removeAll { it.hits(x, y, r) }) { dirty = true; inkLayer.invalidate() }
        for (s in page.stickers) {
            if (s.ink.isEmpty()) continue
            s.toLocal(x, y, tmp)
            val rr = r / s.scale
            val lx = tmp[0]; val ly = tmp[1]
            if (s.ink.removeAll { it.hits(lx, ly, rr) }) { dirty = true; inkLayer.invalidate() }
        }
    }

    // --- Рука: рух / масштаб / поворот наліпок
    private var hMode = 0 // 1 drag, 2 handle, 3 pinch, 4 nav
    private var hx = 0f
    private var hy = 0f
    private var sCx = 0f
    private var sCy = 0f
    private var sScale = 1f
    private var sRot = 0f
    private var sAng = 0f
    private var sDist = 1f
    private var sMx = 0f
    private var sMy = 0f
    private var hPending: Snap? = null
    private val rf = RectF()

    private fun handlePos(s: Sticker, out: FloatArray) {
        val f = s.frame(rf)
        s.toPage(f.right, f.bottom, out)
    }

    private fun beginSticker(s: Sticker) {
        hPending = snap()
        sCx = s.cx; sCy = s.cy; sScale = s.scale; sRot = s.rot
    }

    private fun stickerMoved() {
        hPending?.let { pushSnap(it); hPending = null }
        inkLayer.invalidate(); over.invalidate()
    }

    private fun handleHand(ev: MotionEvent) {
        val s = selected
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = ev.x; val y = ev.y
                if (s != null) handlePos(s, tmp)
                if (s != null && hypot(x - tmp[0], y - tmp[1]) < 60f) {
                    hMode = 2; beginSticker(s)
                    sAng = atan2(y - s.cy, x - s.cx); sDist = max(1f, hypot(x - s.cx, y - s.cy))
                } else {
                    val hit = hitSticker(x, y)
                    if (hit != null) {
                        if (hit !== s) select(hit)
                        hMode = 1; beginSticker(hit); hx = x; hy = y
                    } else {
                        if (s != null) select(null)
                        hMode = 4; handleNav(ev)
                    }
                }
                if (hMode != 4) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (s != null && (hMode == 1 || hMode == 2) && ev.pointerCount >= 2) {
                hMode = 3
                sScale = s.scale; sRot = s.rot; sCx = s.cx; sCy = s.cy
                sDist = max(1f, hypot(ev.getX(1) - ev.getX(0), ev.getY(1) - ev.getY(0)))
                sAng = atan2(ev.getY(1) - ev.getY(0), ev.getX(1) - ev.getX(0))
                sMx = (ev.getX(0) + ev.getX(1)) / 2; sMy = (ev.getY(0) + ev.getY(1)) / 2
            }
            MotionEvent.ACTION_MOVE -> when (hMode) {
                1 -> if (s != null) {
                    val dx = ev.x - hx; val dy = ev.y - hy
                    if (hPending == null || abs(dx) + abs(dy) > 4) {
                        s.cx = sCx + dx; s.cy = sCy + dy; stickerMoved()
                    }
                }
                2 -> if (s != null) {
                    val a = atan2(ev.y - sCy, ev.x - sCx)
                    val d = hypot(ev.x - sCx, ev.y - sCy)
                    s.scale = (sScale * d / sDist).coerceIn(0.15f, 6f)
                    s.rot = sRot + Math.toDegrees((a - sAng).toDouble()).toFloat()
                    stickerMoved()
                }
                3 -> if (s != null && ev.pointerCount >= 2) {
                    val d = hypot(ev.getX(1) - ev.getX(0), ev.getY(1) - ev.getY(0))
                    val a = atan2(ev.getY(1) - ev.getY(0), ev.getX(1) - ev.getX(0))
                    s.scale = (sScale * d / sDist).coerceIn(0.15f, 6f)
                    s.rot = sRot + Math.toDegrees((a - sAng).toDouble()).toFloat()
                    s.cx = sCx + (ev.getX(0) + ev.getX(1)) / 2 - sMx
                    s.cy = sCy + (ev.getY(0) + ev.getY(1)) / 2 - sMy
                    stickerMoved()
                }
                4 -> handleNav(ev)
            }
            MotionEvent.ACTION_POINTER_UP -> if (hMode == 3) hMode = 0
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (hMode == 4) handleNav(ev)
                if (hPending == null && hMode in 1..3) listener?.onChanged()
                hPending = null; hMode = 0
            }
        }
    }

    // --- Ховер S-Pen: показує кружечок пензля
    private var hovX = -1f
    private var hovY = -1f
    private var hovErase = false

    override fun dispatchHoverEvent(ev: MotionEvent): Boolean {
        if (interactive && isStylus(ev, 0)) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    hovX = ev.x; hovY = ev.y
                    hovErase = effectiveTool(ev, 0) == Tool.ERASER
                }
                MotionEvent.ACTION_HOVER_EXIT -> hovX = -1f
            }
            over.invalidate()
        }
        return super.dispatchHoverEvent(ev)
    }

    // ---------- Малювання паперу ----------

    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2f }
    private val pMargin = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2.5f }
    private val pNoise = Paint().apply { shader = BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    private val pHole = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pHoleRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFx = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFrame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onDraw(c: Canvas) {
        val w = PW.toFloat(); val h = PH.toFloat()
        c.drawColor(skin.paper)
        pNoise.alpha = if (skin.dark) 110 else 255
        c.drawRect(0f, 0f, w, h, pNoise)
        if (skin.fx == Fx.VIGNETTE) {
            pFx.shader = RadialGradient(w / 2, h / 2, h * 0.78f, intArrayOf(0, 0, 0x60603A10), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, pFx)
            pFx.shader = null
        }
        pLine.color = skin.line
        pMargin.color = skin.margin
        val cell = line / 2f
        when (paper) {
            0 -> {
                pLine.strokeWidth = 2f
                for (i in 0 until lines) {
                    val y = (FIRST + i * line).toFloat()
                    c.drawLine(0f, y, w, y, pLine)
                }
                c.drawLine(MARGIN, 0f, MARGIN, h, pMargin)
            }
            1 -> {
                pLine.strokeWidth = 1.4f
                var x = MARGIN % cell
                while (x < w) { c.drawLine(x, 0f, x, h, pLine); x += cell }
                var y = FIRST % cell
                while (y < h) { c.drawLine(0f, y, w, y, pLine); y += cell }
                c.drawLine(MARGIN, 0f, MARGIN, h, pMargin)
            }
            2 -> {
                var y = FIRST % cell
                while (y < h) {
                    var x = MARGIN % cell
                    while (x < w) { c.drawCircle(x, y, 2.8f, pLine); x += cell }
                    y += cell
                }
            }
        }
        if (skin.fx == Fx.BLUEPRINT) {
            pFrame.color = withAlpha(Color.WHITE, 0x90); pFrame.strokeWidth = 4f
            c.drawRect(22f, 22f, w - 22f, h - 22f, pFrame)
            pFrame.strokeWidth = 1.5f
            c.drawRect(32f, 32f, w - 32f, h - 32f, pFrame)
        }
        if (skin.fx == Fx.SPARKLE) {
            val r = Random(page.id.hashCode())
            repeat(18) {
                val x = r.nextFloat() * w
                val y = when (r.nextInt(3)) {
                    0 -> 20f + r.nextFloat() * 150f
                    1 -> h - 20f - r.nextFloat() * 110f
                    else -> 20f + r.nextFloat() * (h - 40f)
                }
                val xx = if (y > 180f && y < h - 130f) 70f + r.nextFloat() * 50f else x
                pFx.color = withAlpha(sparkleColors[r.nextInt(sparkleColors.size)], 170)
                StickerArt.sparkle(c, xx, y, 7f + r.nextFloat() * 14f, pFx)
            }
        }
        // дірочки як у блокноті на пружині
        pHole.color = skin.appBg
        pHoleRim.color = withAlpha(Color.BLACK, if (skin.dark) 110 else 45)
        var y = 120f
        while (y < h - 80f) {
            c.drawCircle(46f, y, 15f, pHole)
            c.drawCircle(46f, y, 15f, pHoleRim)
            y += 108f
        }
        pText.typeface = Fonts.tf(context, font)
        pText.color = withAlpha(skin.margin, 220)
        pText.textSize = 40f
        pText.textAlign = Paint.Align.RIGHT
        c.drawText(dateFmt.format(Date(page.created)), w - 56f, (FIRST - BASE_LINE - 14).toFloat(), pText)
        pText.textAlign = Paint.Align.CENTER
        pText.textSize = 34f
        pText.color = withAlpha(skin.ink, 120)
        c.drawText("— $number —", w / 2, h - 34f, pText)
    }

    // ---------- Шари ----------

    private inner class InkLayer : View(context) {
        override fun onDraw(c: Canvas) {
            for (s in page.stickers) StickerArt.draw(c, s, dir, skin)
            for (s in page.strokes) Ink.draw(c, s, skin)
        }
    }

    private inner class Overlay : View(context) {
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val frame = RectF()
        private val pt = FloatArray(2)

        override fun onDraw(c: Canvas) {
            if (curN > 0) {
                val t = curTarget
                c.save()
                if (t != null) {
                    c.translate(t.cx, t.cy); c.rotate(t.rot); c.scale(t.scale, t.scale)
                    c.clipRect(t.frame(frame))
                }
                val path = Ink.build(curTool, curWidth, cur, curN)
                val p2 = if (curTool == Tool.NIB) Ink.linePath(cur, curN) else null
                Ink.paint(c, curTool, curColor, curWidth, path, p2, skin)
                c.restore()
            }
            if (erasing && ex >= 0) {
                ring.color = withAlpha(skin.ink, 0x90)
                c.drawCircle(ex, ey, widths[Tool.ERASER], ring)
            }
            if (hovX >= 0 && curN == 0 && !erasing) {
                if (hovErase || tool == Tool.ERASER) {
                    ring.color = withAlpha(skin.ink, 0x70)
                    c.drawCircle(hovX, hovY, widths[Tool.ERASER], ring)
                } else {
                    val t = if (Tool.isInk(tool)) tool else inkTool
                    val col = colors[t]
                    dot.color = withAlpha(if (col == 0) skin.ink else col, 0x90)
                    c.drawCircle(hovX, hovY, max(3f, widths[t] / 2), dot)
                }
            }
            val s = selected
            if (tool == Tool.HAND && s != null) {
                c.save()
                c.translate(s.cx, s.cy); c.rotate(s.rot); c.scale(s.scale, s.scale)
                val f = s.frame(frame)
                f.inset(-10f / s.scale, -10f / s.scale)
                dash.color = skin.accent
                dash.strokeWidth = 3.5f / s.scale
                dash.pathEffect = DashPathEffect(floatArrayOf(16f / s.scale, 10f / s.scale), 0f)
                c.drawRoundRect(f, 12f / s.scale, 12f / s.scale, dash)
                c.restore()
                handlePos(s, pt)
                dot.color = skin.accent
                c.drawCircle(pt[0], pt[1], 28f, dot)
                ring.color = Color.WHITE
                c.drawCircle(pt[0], pt[1], 28f, ring)
                c.drawCircle(pt[0], pt[1], 11f, ring)
            }
        }
    }
}
