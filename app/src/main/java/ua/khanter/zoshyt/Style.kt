package ua.khanter.zoshyt

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Toast

fun c(v: Long): Int = v.toInt()
fun withAlpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)
fun Context.dp(v: Number): Float = v.toFloat() * resources.displayMetrics.density
fun Context.dpi(v: Number): Int = (v.toFloat() * resources.displayMetrics.density + 0.5f).toInt()
fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

fun roundRect(color: Int, radius: Float, strokeW: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
    if (strokeW > 0) setStroke(strokeW, strokeColor)
}

object Fx {
    const val NONE = 0
    const val SPARKLE = 1
    const val VIGNETTE = 2
    const val NEON = 3
    const val BLUEPRINT = 4
}

class Skin(
    val id: String, val name: String,
    val paper: Int, val line: Int, val margin: Int, val ink: Int,
    val appBg: Int, val bar: Int, val icon: Int, val accent: Int,
    val dark: Boolean, val fx: Int = Fx.NONE
)

object Skins {
    val all = listOf(
        Skin("classic", "☀️ Класика", c(0xFFFBF8EF), c(0xFF9DB8D9), c(0xFFE57373), c(0xFF1F2A5A),
            c(0xFFE7E1D3), c(0xFFFFFDF7), c(0xFF3B3B3B), c(0xFF2F5DA8), false),
        Skin("dark", "🌙 Темна ніч", c(0xFF202228), c(0xFF3A4254), c(0xFF8E3B46), c(0xFFE8E2D0),
            c(0xFF121317), c(0xFF1A1B20), c(0xFFD6D6D6), c(0xFF8AB4F8), true),
        Skin("kraft", "📦 Крафт", c(0xFFD9BC92), c(0xFF9C7A52), c(0xFF9C3D2A), c(0xFF2B1D12),
            c(0xFF8F7354), c(0xFFE9D6B4), c(0xFF3B2A1A), c(0xFF7A4A22), false),
        Skin("y2k", "💖 Y2K Гламур", c(0xFFFFE6F2), c(0xFFE3A3D2), c(0xFFA45BD6), c(0xFF7B1FA2),
            c(0xFFF6B5D6), c(0xFFFFF0F7), c(0xFF8E24AA), c(0xFFFF4FA3), false, Fx.SPARKLE),
        Skin("blueprint", "📐 Креслення", c(0xFF1F4E8C), c(0x55FFFFFF), c(0xAAFFFFFF), c(0xFFFFFFFF),
            c(0xFF163A68), c(0xFF1A447A), c(0xFFFFFFFF), c(0xFF9FD3FF), true, Fx.BLUEPRINT),
        Skin("parchment", "📜 Пергамент", c(0xFFF0DFB8), c(0xFFBFA273), c(0xFF8B2E1E), c(0xFF3A2512),
            c(0xFF4E3A2A), c(0xFFEAD8B0), c(0xFF4A3420), c(0xFF8B2E1E), false, Fx.VIGNETTE),
        Skin("neon", "🟢 Неон", c(0xFF0E0E14), c(0x3300FFC2), c(0xFFFF2BD6), c(0xFF39FF14),
            c(0xFF060609), c(0xFF0B0B10), c(0xFF00FFC2), c(0xFFFF2BD6), true, Fx.NEON),
    )

    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: all[0]
}

object Papers {
    val names = arrayOf("Лінійка", "Клітинка", "Крапки", "Чистий")
}

object Fonts {
    val names = arrayOf("Каліграфія", "Рукопис", "Недбалий", "Шкільний")
    private val res = intArrayOf(R.font.marck_script, R.font.bad_script, R.font.caveat, R.font.neucha)
    val sizes = floatArrayOf(46f, 38f, 52f, 42f)
    private val cache = HashMap<Int, Typeface>()
    fun tf(ctx: Context, i: Int): Typeface = cache.getOrPut(i) {
        runCatching { ctx.resources.getFont(res[i.coerceIn(0, res.size - 1)]) }.getOrDefault(Typeface.SERIF)
    }
}

class Cover(val name: String, val color: Int, val holo: Boolean = false)

object Covers {
    val all = listOf(
        Cover("Шкіра", c(0xFF6B3E26)), Cover("Нічний", c(0xFF1F2A44)), Cover("Бордо", c(0xFF7A1F2B)),
        Cover("Ліс", c(0xFF2F4F3A)), Cover("Графіт", c(0xFF2B2B2E)), Cover("Рожевий", c(0xFFF48FB1)),
        Cover("Лаванда", c(0xFF9575CD)), Cover("Гірчиця", c(0xFFD4A017)), Cover("Джинс", c(0xFF3D5A80)),
        Cover("Голограма", c(0xFFB9A7F2), true),
    )

    fun get(i: Int) = all[i.coerceIn(0, all.size - 1)]
}

object Palette {
    val pen = intArrayOf(
        0, c(0xFF111111), c(0xFF1E3A8A), c(0xFF1E88E5), c(0xFFC62828), c(0xFF2E7D32),
        c(0xFF6A1B9A), c(0xFFE91E63), c(0xFFEF6C00), c(0xFF5D4037), c(0xFFC9A227), c(0xFFFFFFFF)
    )
    val marker = intArrayOf(
        c(0xFFFFEB3B), c(0xFFFF80AB), c(0xFF69F0AE), c(0xFF40C4FF), c(0xFFFFAB40), c(0xFFB388FF)
    )

    fun colors(t: Int) = if (t == Tool.MARKER) marker else pen
    fun defColor(t: Int) = if (t == Tool.MARKER) marker[0] else 0
    fun range(t: Int): Pair<Float, Float> = when (t) {
        Tool.NIB -> 6f to 44f
        Tool.MARKER -> 12f to 70f
        Tool.ERASER -> 8f to 90f
        else -> 2f to 24f
    }

    fun defWidth(t: Int) = when (t) {
        Tool.NIB -> 18f
        Tool.MARKER -> 34f
        Tool.ERASER -> 26f
        else -> 6f
    }
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("zoshyt", Context.MODE_PRIVATE)
    var skin: String
        get() = sp.getString("skin", "classic")!!
        set(v) = sp.edit().putString("skin", v).apply()
    var tool: Int
        get() = sp.getInt("tool", Tool.TEXT)
        set(v) = sp.edit().putInt("tool", v).apply()
    var inkTool: Int
        get() = sp.getInt("inkTool", Tool.PEN)
        set(v) = sp.edit().putInt("inkTool", v).apply()
    var fingerDraw: Boolean
        get() = sp.getBoolean("finger", true)
        set(v) = sp.edit().putBoolean("finger", v).putBoolean("fingerSet", true).apply()
    val fingerSet get() = sp.getBoolean("fingerSet", false)
    var stickerStyle: Int
        get() = sp.getInt("stStyle", SStyle.STICKER)
        set(v) = sp.edit().putInt("stStyle", v).apply()

    fun color(t: Int) = sp.getInt("c$t", Palette.defColor(t))
    fun setColor(t: Int, v: Int) = sp.edit().putInt("c$t", v).apply()
    fun width(t: Int) = sp.getFloat("w$t", Palette.defWidth(t))
    fun setWidth(t: Int, v: Float) = sp.edit().putFloat("w$t", v).apply()
}

fun dialogTheme(skin: Skin) =
    if (skin.dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert

@Suppress("DEPRECATION")
fun Activity.applyBars(skin: Skin) {
    window.statusBarColor = skin.bar
    window.navigationBarColor = skin.bar
    window.decorView.systemUiVisibility =
        if (skin.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
}

fun isLight(color: Int) = Color.luminance(color) > 0.5f
