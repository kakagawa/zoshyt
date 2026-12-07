package ua.khanter.zoshyt

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

class LibraryActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var skin: Skin
    private lateinit var root: FrameLayout
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var skinBtn: ToolButton
    private lateinit var grid: GridLayout
    private val fmt = SimpleDateFormat("d MMM", Locale("uk"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(this)
        prefs = Prefs(this)
        skin = Skins.byId(prefs.skin)

        root = FrameLayout(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(20), dpi(18), dpi(20), dpi(24))
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        title = TextView(this).apply { text = "Мої зошити"; textSize = 38f; typeface = Fonts.tf(context, 0) }
        subtitle = TextView(this).apply { textSize = 14f }
        texts.addView(title); texts.addView(subtitle)
        head.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        skinBtn = ToolButton(this, R.drawable.ic_palette).apply { setOnClickListener { skinDialog() } }
        head.addView(skinBtn, LinearLayout.LayoutParams(dpi(48), dpi(48)))
        col.addView(head)
        grid = GridLayout(this)
        col.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(16) })
        root.addView(ScrollView(this).apply { addView(col) })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        skin = Skins.byId(prefs.skin)
        applySkin()
        refresh()
    }

    private fun applySkin() {
        applyBars(skin)
        root.setBackgroundColor(skin.appBg)
        val fg = if (isLight(skin.appBg)) c(0xFF2A2A2A) else c(0xFFF2F2F2)
        title.setTextColor(fg)
        subtitle.setTextColor(withAlpha(fg, 0xAA))
        skinBtn.colors(fg, skin.accent)
    }

    private fun refresh() {
        grid.removeAllViews()
        val list = Repo.list()
        subtitle.text = when (list.size) {
            0 -> "Тут поки порожньо — створи перший"
            else -> "Зошитів: ${list.size}"
        }
        val sw = resources.displayMetrics.widthPixels - dpi(40)
        val cols = max(2, sw / dpi(170))
        val gap = dpi(14)
        val cw = (sw - gap * (cols - 1)) / cols
        grid.columnCount = cols
        val fg = if (isLight(skin.appBg)) c(0xFF2A2A2A) else c(0xFFF2F2F2)

        for ((i, nb) in list.withIndex()) {
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val cover = CoverView(this).apply {
                cover = nb.cover; title = nb.title; fontIdx = nb.font; locked = nb.locked
                setOnClickListener { open(nb.id) }
                setOnLongClickListener { options(nb); true }
            }
            card.addView(cover, LinearLayout.LayoutParams(cw, (cw * 1.38f).toInt()))
            card.addView(TextView(this).apply {
                text = "${nb.pages.size} стор. · ${fmt.format(Date(nb.updated))}"
                textSize = 12f
                setTextColor(withAlpha(fg, 0x99))
                setPadding(dpi(4), dpi(6), 0, 0)
            })
            grid.addView(card, cell(i, cols, cw, gap))
        }
        val add = FrameLayout(this).apply {
            background = roundRect(withAlpha(fg, 0x10), dp(12), dpi(2), withAlpha(fg, 0x40))
            setOnClickListener { notebookDialog(null) }
            addView(TextView(context).apply {
                text = "＋\nНовий зошит"
                gravity = Gravity.CENTER
                textSize = 18f
                setTextColor(withAlpha(fg, 0xAA))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val addWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addWrap.addView(add, LinearLayout.LayoutParams(cw, (cw * 1.38f).toInt()))
        grid.addView(addWrap, cell(list.size, cols, cw, gap))
    }

    private fun cell(i: Int, cols: Int, cw: Int, gap: Int) = GridLayout.LayoutParams().apply {
        width = cw
        setMargins(if (i % cols == 0) 0 else gap, 0, 0, gap)
    }

    private fun open(id: String) = startActivity(Intent(this, NotebookActivity::class.java).putExtra("id", id))

    private fun options(nb: Notebook) {
        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle(nb.title)
            .setItems(arrayOf("Відкрити", "Налаштування", "Видалити")) { _, which ->
                when (which) {
                    0 -> open(nb.id)
                    1 -> notebookDialog(nb)
                    2 -> if (nb.locked) confirmPassword(nb, skin, "🔒 Пароль, щоб видалити") { Repo.delete(nb.id); Vault.lock(nb.id); refresh() }
                    else AlertDialog.Builder(this, dialogTheme(skin))
                        .setTitle("Видалити «${nb.title}»?")
                        .setMessage("Всі сторінки, малюнки й наліпки зникнуть назавжди.")
                        .setPositiveButton("Видалити") { _, _ -> Repo.delete(nb.id); refresh() }
                        .setNegativeButton("Ні", null)
                        .show()
                }
            }
            .show()
    }

    private fun label(t: String) = TextView(this).apply {
        text = t; textSize = 13f; typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dpi(14), 0, dpi(6))
    }

    private fun notebookDialog(edit: Notebook?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(22), dpi(8), dpi(22), dpi(8))
        }
        val name = EditText(this).apply {
            setText(edit?.title ?: "Зошит ${Repo.list().size + 1}")
            setSelection(text.length)
            textSize = 20f
        }
        box.addView(name)

        var cover = edit?.cover ?: (Repo.list().size % Covers.all.size)
        box.addView(label("Обкладинка"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val covers = mutableListOf<CoverView>()
        Covers.all.forEachIndexed { i, _ ->
            val cv = CoverView(this).apply {
                this.cover = i; showLabel = false
                alpha = if (i == cover) 1f else 0.45f
                scaleX = if (i == cover) 1.1f else 1f; scaleY = scaleX
            }
            cv.setOnClickListener {
                cover = i
                covers.forEachIndexed { k, v ->
                    v.alpha = if (k == i) 1f else 0.45f
                    v.scaleX = if (k == i) 1.1f else 1f; v.scaleY = v.scaleX
                }
            }
            covers += cv
            row.addView(cv, LinearLayout.LayoutParams(dpi(40), dpi(56)).apply { setMargins(dpi(5), dpi(6), dpi(5), dpi(6)) })
        }
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })

        box.addView(label("Папір"))
        val paperGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        Papers.names.forEachIndexed { i, n -> paperGroup.addView(RadioButton(this).apply { id = 100 + i; text = n; textSize = 13f }) }
        paperGroup.check(100 + (edit?.paper ?: 0))
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(paperGroup) })

        box.addView(label("Шрифт"))
        val fontGroup = RadioGroup(this)
        Fonts.names.forEachIndexed { i, n ->
            fontGroup.addView(RadioButton(this).apply {
                id = 200 + i; text = "$n — Привіт, зошите!"; typeface = Fonts.tf(context, i); textSize = 21f
            })
        }
        fontGroup.check(200 + (edit?.font ?: 0))
        box.addView(fontGroup)

        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle(if (edit == null) "Новий зошит" else "Налаштування зошита")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(if (edit == null) "Створити" else "Зберегти") { _, _ ->
                val t = name.text.toString().trim().ifEmpty { "Зошит" }
                val paper = (paperGroup.checkedRadioButtonId - 100).coerceIn(0, Papers.names.size - 1)
                val font = (fontGroup.checkedRadioButtonId - 200).coerceIn(0, Fonts.names.size - 1)
                if (edit == null) {
                    val nb = Repo.create(t, cover, paper, font)
                    open(nb.id)
                } else {
                    edit.title = t; edit.cover = cover; edit.paper = paper; edit.font = font
                    Repo.saveMeta(edit)
                    refresh()
                }
            }
            .setNegativeButton("Скасувати", null)
            .show()
    }

    private fun skinDialog() {
        val names = Skins.all.map { it.name }.toTypedArray()
        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle("Скін")
            .setSingleChoiceItems(names, Skins.all.indexOf(skin)) { d, which ->
                skin = Skins.all[which]
                prefs.skin = skin.id
                applySkin(); refresh()
                d.dismiss()
            }
            .show()
    }
}
