package ua.khanter.zoshyt

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.PopupMenu
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

class NotebookActivity : Activity(), PageView.Listener {
    private lateinit var prefs: Prefs
    private lateinit var skin: Skin
    private lateinit var nb: Notebook
    private lateinit var host: PageHost
    private val pv get() = host.page
    private var cur = 0
    private lateinit var page: Page
    private val cache = HashMap<String, Page>()

    private val ui = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val decoder = Executors.newSingleThreadExecutor()
    private val saveTask = Runnable { saveNow() }

    private lateinit var root: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var stickerBar: HorizontalScrollView
    private lateinit var stickerRow: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var pageLabel: TextView
    private lateinit var colorDot: ColorDot
    private lateinit var prevBtn: ToolButton
    private lateinit var nextBtn: ToolButton
    private lateinit var undoBtn: ToolButton
    private lateinit var redoBtn: ToolButton
    private val toolBtns = LinkedHashMap<Int, ToolButton>()
    private val plainBtns = mutableListOf<ToolButton>()

    companion object {
        private const val REQ_IMAGES = 41
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(this)
        prefs = Prefs(this)
        skin = Skins.byId(prefs.skin)
        val id = intent.getStringExtra("id")
        val loaded = id?.let { runCatching { Repo.loadMeta(it) }.getOrNull() }
        if (loaded == null) { finish(); return }
        nb = loaded
        if (nb.locked) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        if (nb.locked && Vault.key(nb.id) == null) {
            setContentView(View(this).apply { setBackgroundColor(skin.appBg) })
            applyBars(skin)
            askUnlock(nb, skin, onOk = { openContent() }, onCancel = { finish() })
            return
        }
        openContent()
    }

    private fun openContent() {
        if (nb.pages.isEmpty()) addPageAfter(-1)

        buildUi()
        pv.dir = Repo.imgDir(nb.id)
        pv.paper = nb.paper
        pv.font = nb.font
        pv.textScale = nb.textScale
        pv.spacing = nb.spacing
        pv.fingerDraw = prefs.fingerDraw
        pv.inkTool = prefs.inkTool
        for (t in 0..5) { pv.colors[t] = prefs.color(t); pv.widths[t] = prefs.width(t) }
        pv.listener = this
        applySkin()
        cur = nb.lastPage.coerceIn(0, nb.pages.size - 1)
        showPage(cur)
        setTool(prefs.tool, keyboard = false)
        intent.getStringArrayListExtra("import")?.let { paths ->
            intent.removeExtra("import")
            paths.forEachIndexed { i, p -> addImage(Uri.fromFile(java.io.File(p)), offset = i, deleteAfter = true) }
        }
    }

    override fun onPause() {
        super.onPause()
        if (::page.isInitialized) {
            saveNow()
            nb.lastPage = cur
            val meta = nb
            io.execute { Repo.saveMeta(meta) }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdown(); decoder.shutdown()
        if (isFinishing && ::nb.isInitialized && nb.locked) Vault.lock(nb.id)
    }

    // ---------- Замок ----------

    private var stoppedAt = 0L
    private val pendingImages = mutableListOf<Uri>()

    private fun unlocked() = !nb.locked || Vault.key(nb.id) != null

    override fun onStop() {
        super.onStop()
        stoppedAt = android.os.SystemClock.elapsedRealtime()
    }

    override fun onRestart() {
        super.onRestart()
        if (!::page.isInitialized || !nb.locked) return
        if (android.os.SystemClock.elapsedRealtime() - stoppedAt < 60_000) return
        // Був у фоні більше хвилини — закриваємо зошит до введення пароля
        Vault.lock(nb.id)
        cache.clear()
        hideKeyboard()
        root.visibility = View.INVISIBLE
        askUnlock(nb, skin, onOk = {
            root.visibility = View.VISIBLE
            showPage(cur)
            val imgs = pendingImages.toList(); pendingImages.clear()
            imgs.forEachIndexed { i, u -> addImage(u, offset = i) }
        }, onCancel = { finish() })
    }

    private fun lockMenu() {
        if (!nb.locked) {
            askNewPassword(skin, "🔒 Пароль на зошит", null) { pw ->
                Vault.enable(nb, pw) { io.execute(it) }
                saveNow()
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                toast("Зошит запаролено й зашифровано 🔒")
            }
            return
        }
        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle("🔒 Пароль")
            .setItems(arrayOf("Змінити пароль", "Зняти пароль")) { _, which ->
                if (which == 0) askNewPassword(skin, "Змінити пароль", nb) { pw ->
                    Vault.change(nb, pw) { io.execute(it) }
                    toast("Пароль змінено")
                } else confirmPassword(nb, skin, "Зняти пароль?") {
                    saveNow()
                    Vault.disable(nb) { io.execute(it) }
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                    toast("Пароль знято 🔓")
                }
            }
            .show()
    }

    // ---------- UI ----------

    private fun btn(icon: Int, click: (View) -> Unit) = ToolButton(this, icon).also {
        it.setOnClickListener(click)
        plainBtns += it
    }

    private fun buildUi() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(4), 0, dpi(4), 0)
            elevation = dp(3)
        }
        val bs = dpi(46)
        topBar.addView(btn(R.drawable.ic_back) { finish() }, LinearLayout.LayoutParams(bs, bs))
        titleView = TextView(this).apply {
            textSize = 24f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(dpi(6), 0, dpi(6), 0)
            setOnClickListener { renameDialog() }
        }
        topBar.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        pageLabel = TextView(this).apply {
            textSize = 14f
            setPadding(dpi(12), dpi(5), dpi(12), dpi(5))
            setOnClickListener { pickPage() }
        }
        topBar.addView(pageLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dpi(4) })
        undoBtn = btn(R.drawable.ic_undo) { pv.undo() }
        redoBtn = btn(R.drawable.ic_redo) { pv.redo() }
        topBar.addView(undoBtn, LinearLayout.LayoutParams(bs, bs))
        topBar.addView(redoBtn, LinearLayout.LayoutParams(bs, bs))
        topBar.addView(btn(R.drawable.ic_palette) { skinDialog() }, LinearLayout.LayoutParams(bs, bs))
        topBar.addView(btn(R.drawable.ic_more) { showMenu(it) }, LinearLayout.LayoutParams(bs, bs))
        root.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(56)))

        host = PageHost(this)
        root.addView(host, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        stickerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dpi(8), dpi(6), dpi(8), dpi(6))
        }
        stickerBar = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            visibility = View.GONE
            addView(stickerRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(stickerBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(2), 0, dpi(2), 0)
            elevation = dp(6)
        }
        prevBtn = btn(R.drawable.ic_prev) { goPrev() }
        nextBtn = btn(R.drawable.ic_next) { goNext(fromButton = true) }
        val tb = dpi(42)
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val icons = mapOf(
            Tool.TEXT to R.drawable.ic_text, Tool.PEN to R.drawable.ic_pen, Tool.NIB to R.drawable.ic_nib,
            Tool.MARKER to R.drawable.ic_marker, Tool.ERASER to R.drawable.ic_eraser, Tool.HAND to R.drawable.ic_hand
        )
        for ((t, ic) in icons) {
            val b = ToolButton(this, ic)
            b.contentDescription = Tool.names[t]
            b.setOnClickListener { onToolTap(t) }
            b.setOnLongClickListener {
                if (Tool.isInk(t) || t == Tool.ERASER) { setTool(t); showToolPopup(t) }
                else if (t == Tool.TEXT) showFontSizePopup()
                true
            }
            toolBtns[t] = b
            tools.addView(b, LinearLayout.LayoutParams(tb, bs))
        }
        colorDot = ColorDot(this).apply { setOnClickListener { showToolPopup(currentInkTool()) } }
        tools.addView(colorDot, LinearLayout.LayoutParams(tb, bs))
        tools.addView(btn(R.drawable.ic_sticker) { stickerMenu(it) }, LinearLayout.LayoutParams(tb, bs))
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(tools, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        bottomBar.addView(prevBtn, LinearLayout.LayoutParams(dpi(34), bs))
        bottomBar.addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottomBar.addView(nextBtn, LinearLayout.LayoutParams(dpi(34), bs))
        root.addView(bottomBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(60)))

        setContentView(root)
        buildStickerBar()
    }

    private fun chip(label: String, click: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        setPadding(dpi(14), dpi(8), dpi(14), dpi(8))
        setOnClickListener { click() }
    }

    private fun buildStickerBar() {
        stickerRow.removeAllViews()
        val items = listOf(
            "✨ Стиль" to {
                val name = pv.cycleStyle()
                pv.selected?.let { if (!it.cut) prefs.stickerStyle = it.style }
                toast(name)
            },
            "⬆️ Наверх" to { pv.bringFront() },
            "📄 Копія" to { pv.duplicate() },
            "🧽 Стерти малюнок" to { pv.clearStickerInk() },
            "🗑️ Видалити" to { pv.deleteSelected() },
            "✔️ Готово" to { setTool(pv.inkTool) },
        )
        for ((label, act) in items) {
            stickerRow.addView(chip(label, act), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dpi(4); marginEnd = dpi(4)
            })
        }
        styleChips()
    }

    private fun styleChips() {
        for (i in 0 until stickerRow.childCount) (stickerRow.getChildAt(i) as TextView).apply {
            setTextColor(skin.icon)
            background = roundRect(withAlpha(skin.icon, 0x18), dp(18))
        }
    }

    private fun applySkin() {
        applyBars(skin)
        root.setBackgroundColor(skin.appBg)
        host.setBackgroundColor(skin.appBg)
        topBar.setBackgroundColor(skin.bar)
        bottomBar.setBackgroundColor(skin.bar)
        stickerBar.setBackgroundColor(skin.bar)
        titleView.setTextColor(skin.icon)
        titleView.typeface = Fonts.tf(this, nb.font)
        titleView.text = nb.title
        pageLabel.setTextColor(skin.icon)
        pageLabel.background = roundRect(withAlpha(skin.icon, 0x1C), dp(14))
        pv.skin = skin
        refreshButtons()
        styleChips()
    }

    private fun refreshButtons() {
        for ((t, b) in toolBtns) { b.active = t == pv.tool; b.colors(skin.icon, skin.accent) }
        for (b in plainBtns) b.colors(skin.icon, skin.accent)
        undoBtn.alpha = if (pv.canUndo) 1f else 0.35f
        redoBtn.alpha = if (pv.canRedo) 1f else 0.35f
        prevBtn.alpha = if (cur > 0) 1f else 0.35f
        nextBtn.setImageResource(if (cur >= nb.pages.size - 1) R.drawable.ic_add else R.drawable.ic_next)
        colorDot.ringColor = withAlpha(skin.icon, 0x60)
        val t = currentInkTool()
        val col = pv.colors[t]
        colorDot.color = if (col == 0) skin.ink else col
    }

    private fun currentInkTool() = if (Tool.isInk(pv.tool)) pv.tool else pv.inkTool

    // ---------- Інструменти ----------

    private fun onToolTap(t: Int) {
        if (t == pv.tool) {
            when {
                t == Tool.TEXT -> showFontSizePopup()
                Tool.isInk(t) || t == Tool.ERASER -> showToolPopup(t)
            }
            return
        }
        setTool(t)
    }

    private fun setTool(t: Int, keyboard: Boolean = true) {
        pv.tool = t
        prefs.tool = t
        if (Tool.isInk(t)) prefs.inkTool = t
        refreshButtons()
        if (t == Tool.TEXT) { if (keyboard) showKeyboard() } else hideKeyboard()
        if (t != Tool.HAND) stickerBar.visibility = View.GONE
    }

    private fun showKeyboard() {
        pv.edit.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(pv.edit, 0)
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0)
    }

    private fun showToolPopup(t: Int) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(16), dpi(12), dpi(16), dpi(14))
            background = roundRect(skin.bar, dp(20), dpi(1), withAlpha(skin.icon, 0x30))
        }
        box.addView(TextView(this).apply {
            text = Tool.names[t]; textSize = 16f; setTextColor(skin.icon); typeface = Typeface.DEFAULT_BOLD
            setPadding(dpi(4), 0, 0, dpi(8))
        })
        val preview = object : View(this) {
            override fun onDraw(c: Canvas) {
                val s = host.scale().coerceAtLeast(0.2f)
                c.save(); c.scale(s, s)
                val w = width / s; val h = height / s
                if (t == Tool.ERASER) {
                    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        style = android.graphics.Paint.Style.STROKE; strokeWidth = 3f; color = skin.ink
                    }
                    c.drawCircle(w / 2, h / 2, pv.widths[t].coerceAtMost(h / 2 - 2), p)
                } else {
                    val n = 48
                    val pts = FloatArray(n * 3)
                    for (i in 0 until n) {
                        val k = i / (n - 1f)
                        pts[i * 3] = w * 0.1f + w * 0.8f * k
                        pts[i * 3 + 1] = h / 2 + (sin(k * 2 * PI) * h * 0.22).toFloat()
                        pts[i * 3 + 2] = (0.25 + 0.75 * sin(k * PI)).toFloat()
                    }
                    val path = Ink.build(t, pv.widths[t], pts, pts.size)
                    val p2 = if (t == Tool.NIB) Ink.linePath(pts, pts.size) else null
                    Ink.paint(c, t, pv.colors[t], pv.widths[t], path, p2, skin)
                }
                c.restore()
            }
        }
        preview.background = roundRect(skin.paper, dp(12))
        if (t != Tool.ERASER) {
            val grid = GridLayout(this).apply { columnCount = 6 }
            val swatches = mutableListOf<Swatch>()
            for (col in Palette.colors(t)) {
                val sw = Swatch(this, if (col == 0) skin.ink else col, col == 0, skin.icon)
                sw.picked = pv.colors[t] == col
                sw.setOnClickListener {
                    pv.colors[t] = col; prefs.setColor(t, col)
                    swatches.forEach { s -> s.picked = s === sw }
                    preview.invalidate(); refreshButtons()
                }
                swatches += sw
                grid.addView(sw, GridLayout.LayoutParams().apply { width = dpi(42); height = dpi(42) })
            }
            box.addView(grid)
        }
        box.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(64)).apply { topMargin = dpi(8) })
        val (lo, hi) = Palette.range(t)
        box.addView(SeekBar(this).apply {
            max = 100
            progress = ((pv.widths[t] - lo) / (hi - lo) * 100).roundToInt()
            progressTintList = android.content.res.ColorStateList.valueOf(skin.accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(skin.accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    val w = lo + (hi - lo) * p / 100f
                    pv.widths[t] = w; prefs.setWidth(t, w); preview.invalidate()
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(40)).apply { topMargin = dpi(6) })
        popup(box, dpi(310))
    }

    private fun showFontSizePopup() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(16), dpi(12), dpi(16), dpi(14))
            background = roundRect(skin.bar, dp(20), dpi(1), withAlpha(skin.icon, 0x30))
        }
        sliderRow(box, "Розмір шрифту", PageView.MIN_SCALE, PageView.MAX_SCALE, { pv.textScale },
            { pv.textScale = it; nb.textScale = pv.textScale }, "А" to 15f, "А" to 26f)
        sliderRow(box, "Міжрядковий інтервал", PageView.MIN_SPACING, PageView.MAX_SPACING, { pv.spacing },
            { pv.spacing = it; nb.spacing = pv.spacing }, "☰" to 14f, "☰" to 24f)
        box.addView(TextView(this).apply {
            text = "Лінії зошита розсуваються разом з текстом. Діє на весь зошит. Тисни ще раз на T, щоб відкрити це вікно."
            textSize = 12f; setTextColor(withAlpha(skin.icon, 0x99))
            setPadding(dpi(4), dpi(8), 0, 0)
        })
        val pw = PopupWindow(box, dpi(330), ViewGroup.LayoutParams.WRAP_CONTENT, true)
        pw.elevation = dp(14)
        pw.setBackgroundDrawable(ColorDrawable(0))
        pw.setOnDismissListener { if (pv.tool == Tool.TEXT) showKeyboard() }
        pw.showAtLocation(root, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, bottomBar.height + stickerBarHeight() + dpi(10))
    }

    /** Рядок «назва: N%» + [менше] повзунок [більше], крок 5%. */
    private fun sliderRow(
        box: LinearLayout, title: String, lo: Float, hi: Float,
        get: () -> Float, set: (Float) -> Unit, less: Pair<String, Float>, more: Pair<String, Float>
    ) {
        val label = TextView(this).apply {
            textSize = 15f; setTextColor(skin.icon); typeface = Typeface.DEFAULT_BOLD
            setPadding(dpi(4), dpi(4), 0, dpi(2))
        }
        fun update() { label.text = "$title: ${(get() * 100).roundToInt()}%" }
        update()
        box.addView(label)
        val steps = ((hi - lo) * 20).roundToInt()
        val seek = SeekBar(this).apply {
            max = steps
            progress = ((get() - lo) * 20).roundToInt()
            progressTintList = android.content.res.ColorStateList.valueOf(skin.accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(skin.accent)
        }
        fun apply(p: Int) {
            set(lo + p / 20f)
            update()
            saveMetaAsync()
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) apply(p) }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun stepBtn(b: Pair<String, Float>, d: Int) = TextView(this).apply {
            text = b.first; textSize = b.second; gravity = Gravity.CENTER; setTextColor(skin.icon)
            typeface = Fonts.tf(context, nb.font)
            background = roundRect(withAlpha(skin.icon, 0x14), dp(12))
            setOnClickListener {
                seek.progress = (seek.progress + d).coerceIn(0, steps)
                apply(seek.progress)
            }
        }
        row.addView(stepBtn(less, -1), LinearLayout.LayoutParams(dpi(40), dpi(40)))
        row.addView(seek, LinearLayout.LayoutParams(0, dpi(40), 1f))
        row.addView(stepBtn(more, 1), LinearLayout.LayoutParams(dpi(40), dpi(40)))
        box.addView(row)
    }

    private fun stickerMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "🖼️ З галереї")
        m.menu.add(0, 2, 0, "📋 З буфера обміну")
        m.menu.add(0, 3, 0, "⭐ Емодзі-наліпка")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> pickImages()
                2 -> pasteFromClipboard()
                3 -> showEmojiPopup()
            }
            true
        }
        m.show()
    }

    private fun popup(content: View, width: Int) {
        val pw = PopupWindow(content, width, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        pw.elevation = dp(14)
        pw.setBackgroundDrawable(ColorDrawable(0))
        pw.showAtLocation(root, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, bottomBar.height + stickerBarHeight() + dpi(10))
    }

    private fun stickerBarHeight() = if (stickerBar.visibility == View.VISIBLE) stickerBar.height else 0

    private fun showEmojiPopup() {
        val grid = GridLayout(this).apply { columnCount = 8; setPadding(dpi(10), dpi(10), dpi(10), dpi(10)) }
        val scroll = ScrollView(this).apply {
            background = roundRect(skin.bar, dp(20), dpi(1), withAlpha(skin.icon, 0x30))
            addView(grid)
        }
        lateinit var pw: PopupWindow
        for (e in StickerMaker.emojis) {
            grid.addView(TextView(this).apply {
                text = e; textSize = 26f; gravity = Gravity.CENTER
                setOnClickListener { pw.dismiss(); addEmoji(e) }
            }, GridLayout.LayoutParams().apply { width = dpi(42); height = dpi(46) })
        }
        pw = PopupWindow(scroll, dpi(42 * 8 + 24), dpi(300), true)
        pw.elevation = dp(14)
        pw.setBackgroundDrawable(ColorDrawable(0))
        pw.showAtLocation(root, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, bottomBar.height + stickerBarHeight() + dpi(10))
    }

    // ---------- Сторінки ----------

    private fun getPage(id: String): Page = cache.getOrPut(id) { Repo.loadPage(nb.id, id) }

    private fun saveAsync(p: Page) {
        if (!unlocked()) return
        val nbId = nb.id
        val bytes = Repo.encode(nbId, p.toJson().toString())
        io.execute { Repo.savePage(nbId, p.id, bytes) }
    }

    private fun saveNow() {
        ui.removeCallbacks(saveTask)
        if (::page.isInitialized) saveAsync(page)
    }

    private fun addPageAfter(i: Int) {
        val p = Page.create()
        cache[p.id] = p
        saveAsync(p)
        nb.pages.add(i + 1, p.id)
        val meta = nb
        io.execute { Repo.saveMeta(meta) }
    }

    private fun showPage(i: Int) {
        cur = i
        page = getPage(nb.pages[i])
        pv.bind(page, i + 1)
        pageLabel.text = "${i + 1} / ${nb.pages.size}"
        refreshButtons()
    }

    private fun goTo(i: Int, dir: Int, after: (() -> Unit)? = null) {
        if (i < 0 || i >= nb.pages.size) return
        saveNow()
        host.caretY = -1f
        if (dir == 0) { showPage(i); after?.invoke(); return }
        host.flip(dir > 0) { showPage(i); after?.invoke() }
    }

    private fun goNext(fromButton: Boolean = false) {
        if (cur < nb.pages.size - 1) { goTo(cur + 1, 1); return }
        if (page.isEmpty()) {
            toast(if (fromButton) "Спершу щось напиши чи намалюй тут 🙂" else "Це остання сторінка")
            return
        }
        addPageAfter(cur)
        goTo(cur + 1, 1)
    }

    private fun goPrev() {
        if (cur > 0) goTo(cur - 1, -1)
    }

    private fun pickPage() {
        val np = NumberPicker(this).apply {
            minValue = 1; maxValue = nb.pages.size; value = cur + 1; wrapSelectorWheel = false
        }
        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle("Перейти до сторінки")
            .setView(np)
            .setPositiveButton("Гортати") { _, _ ->
                val i = np.value - 1
                if (i != cur) goTo(i, if (i > cur) 1 else -1)
            }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    private fun deletePage() {
        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle("Вирвати сторінку?")
            .setMessage("Сторінку ${cur + 1} буде видалено назавжди.")
            .setPositiveButton("Вирвати") { _, _ ->
                ui.removeCallbacks(saveTask)
                val id = nb.pages[cur]
                if (nb.pages.size == 1) {
                    addPageAfter(0)
                }
                nb.pages.removeAt(cur)
                cache.remove(id)
                val nbId = nb.id
                val meta = nb
                io.execute { Repo.deletePage(nbId, id); Repo.saveMeta(meta) }
                showPage(cur.coerceAtMost(nb.pages.size - 1))
            }
            .setNegativeButton("Залишити", null)
            .show()
    }

    // ---------- Картинки ----------

    @Suppress("DEPRECATION")
    private fun pickImages() {
        val intent = if (Build.VERSION.SDK_INT >= 33) {
            Intent(MediaStore.ACTION_PICK_IMAGES).putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 10)
        } else {
            Intent(Intent.ACTION_GET_CONTENT).setType("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        runCatching { startActivityForResult(intent, REQ_IMAGES) }.onFailure {
            runCatching { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_IMAGES) }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_IMAGES || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.clipData?.let { cd -> for (i in 0 until cd.itemCount) cd.getItemAt(i).uri?.let { uris += it } }
        if (uris.isEmpty()) data.data?.let { uris += it }
        if (!unlocked()) { pendingImages += uris; return }
        uris.forEachIndexed { i, u -> addImage(u, offset = i) }
    }

    private fun pasteFromClipboard() {
        val cm = getSystemService(ClipboardManager::class.java)
        val clip = cm.primaryClip
        if (clip == null || clip.itemCount == 0) { toast("Буфер обміну порожній"); return }
        var found = 0
        for (i in 0 until clip.itemCount) {
            val uri = clip.getItemAt(i).uri ?: continue
            addImage(uri, offset = found++)
        }
        if (found == 0) {
            val txt = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
            if (txt.isNotBlank() && pv.tool == Tool.TEXT) {
                val ed = pv.edit.text
                val at = pv.edit.selectionEnd.coerceIn(0, ed.length)
                ed.insert(at, txt)
            } else toast("У буфері немає картинки")
        }
    }

    private fun addImage(uri: Uri, offset: Int = 0, sync: Boolean = false, deleteAfter: Boolean = false) {
        val dir = Repo.imgDir(nb.id)
        val pageId = page.id
        if (sync) {
            place(runCatching { StickerMaker.fromUri(this, uri, dir) }, offset, pageId)
            return
        }
        decoder.execute {
            val r = runCatching { StickerMaker.fromUri(this, uri, dir) }
            if (deleteAfter) uri.path?.let { java.io.File(it).delete() }
            ui.post { if (!isDestroyed) place(r, offset, pageId) }
        }
    }

    private fun addEmoji(e: String) {
        val r = runCatching { StickerMaker.emoji(e, Repo.imgDir(nb.id)) }
        place(r, 0, page.id)
    }

    private fun place(r: Result<StickerMaker.Made>, offset: Int, pageId: String) {
        val m = r.getOrElse { toast("Не вдалося відкрити картинку 😕"); return }
        if (pageId != page.id) return
        val c = host.visibleCenter()
        val rnd = Random.Default
        val st = Sticker(
            newId(), m.file, m.cut, m.w, m.h,
            c.x + offset * 50f + rnd.nextInt(-30, 30), c.y + offset * 50f + rnd.nextInt(-30, 30),
            1f, rnd.nextInt(-8, 9).toFloat(), prefs.stickerStyle,
            outline = m.outline
        )
        pv.addSticker(st)
        setTool(Tool.HAND)
        pv.select(st)
    }

    // ---------- Діалоги ----------

    private fun skinDialog() {
        val names = Skins.all.map { it.name }.toTypedArray()
        val idx = Skins.all.indexOf(skin)
        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle("Скін")
            .setSingleChoiceItems(names, idx) { d, which ->
                skin = Skins.all[which]
                prefs.skin = skin.id
                applySkin()
                d.dismiss()
            }
            .show()
    }

    private fun fontDialog() {
        val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_single_choice, Fonts.names.map { "$it — Привіт, зошите!" }) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.typeface = Fonts.tf(context, position)
                v.textSize = 22f
                return v
            }
        }
        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle("Шрифт тексту")
            .setSingleChoiceItems(adapter, nb.font) { d, which ->
                nb.font = which
                pv.font = which
                titleView.typeface = Fonts.tf(this, which)
                saveMetaAsync()
                d.dismiss()
            }
            .show()
    }

    private fun paperDialog() {
        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle("Папір")
            .setSingleChoiceItems(Papers.names, nb.paper) { d, which ->
                nb.paper = which
                pv.paper = which
                saveMetaAsync()
                d.dismiss()
            }
            .show()
    }

    private fun renameDialog() {
        val et = android.widget.EditText(this).apply { setText(nb.title); setSelection(text.length) }
        val box = FrameLayout(this).apply { setPadding(dpi(20), dpi(8), dpi(20), 0); addView(et) }
        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle("Назва зошита")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                val t = et.text.toString().trim()
                if (t.isNotEmpty()) { nb.title = t; titleView.text = t; saveMetaAsync() }
            }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    private fun saveMetaAsync() {
        val meta = nb
        io.execute { Repo.saveMeta(meta) }
    }

    private fun showMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "Шрифт тексту…")
        m.menu.add(0, 10, 0, "Розмір шрифту та інтервал…")
        m.menu.add(0, 2, 0, "Папір…")
        m.menu.add(0, 3, 0, "Малювати пальцем").apply { isCheckable = true; isChecked = pv.fingerDraw }
        m.menu.add(0, 4, 0, "Нова сторінка після цієї")
        m.menu.add(0, 5, 0, "Вирвати сторінку")
        m.menu.add(0, 6, 0, "Стерти всі малюнки на сторінці")
        m.menu.add(0, 7, 0, "Зберегти сторінку в галерею")
        m.menu.add(0, 8, 0, "Експорт зошита в PDF")
        m.menu.add(0, 11, 0, if (nb.locked) "🔒 Пароль…" else "🔒 Поставити пароль")
        m.menu.add(0, 9, 0, "Підказки")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> fontDialog()
                10 -> showFontSizePopup()
                2 -> paperDialog()
                3 -> {
                    pv.fingerDraw = !pv.fingerDraw
                    prefs.fingerDraw = pv.fingerDraw
                    toast(if (pv.fingerDraw) "Палець малює" else "Палець гортає і зумить, малює лише перо")
                }
                4 -> { addPageAfter(cur); goTo(cur + 1, 1) }
                5 -> deletePage()
                6 -> pv.clearInk()
                7 -> {
                    saveNow()
                    val b = Exporter.bitmap(this, nb, page, cur + 1, skin)
                    val ok = Exporter.saveImage(this, b, Exporter.safeName(nb.title) + "_" + (cur + 1))
                    toast(if (ok) "Збережено в Галерею → Pictures/Зошит" else "Не вдалося зберегти")
                }
                8 -> {
                    saveNow()
                    toast("Готую PDF…")
                    ui.post {
                        val pages = nb.pages.map { id -> getPage(id) }
                        val ok = Exporter.pdf(this, nb, pages, skin)
                        toast(if (ok) "PDF збережено в Завантаження" else "Не вдалося зробити PDF")
                    }
                }
                9 -> helpDialog()
                11 -> lockMenu()
            }
            true
        }
        m.show()
    }

    private fun helpDialog() {
        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle("Як цим користуватись")
            .setMessage(
                "✍️ S-Pen завжди малює — навіть у режимі тексту.\n" +
                    "🔘 Кнопка на S-Pen — тимчасова гумка.\n" +
                    "🤏 Два пальці — зум і рух сторінки.\n" +
                    "👉 Свайп пальцем — перегорнути (коли палець не малює).\n" +
                    "T — друкуй, текст лягає на лінії. Ще раз на T — розмір шрифту. Тап на порожню лінію ставить туди курсор.\n" +
                    "⭐ — наліпки з галереї, буфера обміну або емодзі.\n" +
                    "Малюй прямо на наліпці — малюнок прилипне до неї.\n" +
                    "✥ Режим руки: тягай наліпку, крути/масштабуй за кружечок або двома пальцями.\n" +
                    "Довгий тап по ручці/перу/маркеру — колір і товщина."
            )
            .setPositiveButton("Ясно", null)
            .show()
    }

    // ---------- PageView.Listener ----------

    override fun onChanged() {
        ui.removeCallbacks(saveTask)
        ui.postDelayed(saveTask, 1200)
        refreshButtons()
    }

    override fun onSelection(s: Sticker?) {
        stickerBar.visibility = if (s != null && pv.tool == Tool.HAND) View.VISIBLE else View.GONE
    }

    override fun onHistory() = refreshButtons()

    override fun onSwipe(next: Boolean) {
        if (host.zoom > 1.05f) return
        if (next) goNext() else goPrev()
    }

    override fun onPan(dx: Float, dy: Float) {
        if (host.zoom > 1.01f) host.pan(dx, dy)
    }

    override fun onOverflow(text: String, follow: Boolean, cursor: Int) {
        if (text.isEmpty() && !follow) return
        if (cur == nb.pages.size - 1) addPageAfter(cur)
        val np = getPage(nb.pages[cur + 1])
        if (text.isNotEmpty()) {
            np.text = when {
                np.text.isEmpty() -> text
                text.endsWith("\n") -> text + np.text
                else -> text + "\n" + np.text
            }
            saveAsync(np)
        }
        if (follow) {
            goTo(cur + 1, 1) {
                pv.edit.requestFocus()
                pv.edit.setSelection(cursor.coerceIn(0, pv.edit.text.length))
            }
        } else toast("Текст не вмістився — переніс на наступну сторінку")
    }

    override fun onStylus() {
        if (!prefs.fingerSet) {
            prefs.fingerDraw = false
            pv.fingerDraw = false
            AlertDialog.Builder(this, dialogTheme(skin))
                .setTitle("✍️ S-Pen знайдено!")
                .setMessage("Тепер перо малює, а пальцем можна гортати сторінки та зумити.\nЗмінити можна в меню → «Малювати пальцем».")
                .setPositiveButton("Круто", null)
                .show()
        }
    }

    override fun onCaret(y: Float) = host.ensureVisible(y)

    override fun onImage(uri: Uri) = addImage(uri, sync = true)
}
