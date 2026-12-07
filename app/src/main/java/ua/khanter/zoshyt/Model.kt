package ua.khanter.zoshyt

import android.content.Context
import android.graphics.Path
import android.graphics.RectF
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin

fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(16)

object Tool {
    const val TEXT = 0
    const val PEN = 1
    const val NIB = 2
    const val MARKER = 3
    const val ERASER = 4
    const val HAND = 5
    val names = arrayOf("Текст", "Ручка", "Каліграфічне перо", "Маркер", "Гумка", "Наліпки / рука")
    fun isInk(t: Int) = t == PEN || t == NIB || t == MARKER
}

/** Штрих: точки x,y,pressure підряд. color == 0 означає «чорнило скіна». */
class Stroke(val tool: Int, val color: Int, val width: Float, val pts: FloatArray) {
    var path: Path? = null
    var path2: Path? = null

    val bounds: RectF by lazy {
        val r = RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        var i = 0
        while (i + 2 < pts.size) {
            val x = pts[i]; val y = pts[i + 1]
            if (x < r.left) r.left = x
            if (x > r.right) r.right = x
            if (y < r.top) r.top = y
            if (y > r.bottom) r.bottom = y
            i += 3
        }
        r.inset(-width, -width)
        r
    }

    fun hits(x: Float, y: Float, r: Float): Boolean {
        val b = bounds
        if (x < b.left - r || x > b.right + r || y < b.top - r || y > b.bottom + r) return false
        val rr = r + width / 2
        val n = pts.size / 3
        if (n == 1) return dist2(x, y, pts[0], pts[1]) <= rr * rr
        for (i in 0 until n - 1) {
            if (segDist2(x, y, pts[i * 3], pts[i * 3 + 1], pts[i * 3 + 3], pts[i * 3 + 4]) <= rr * rr) return true
        }
        return false
    }

    fun toJson(): JSONObject = JSONObject().put("t", tool).put("c", color).put("w", width.toDouble()).put("p", encode(pts))

    companion object {
        fun fromJson(o: JSONObject) = Stroke(o.getInt("t"), o.getInt("c"), o.getDouble("w").toFloat(), decode(o.getString("p")))

        fun encode(a: FloatArray): String {
            val bb = ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            bb.asFloatBuffer().put(a)
            return Base64.encodeToString(bb.array(), Base64.NO_WRAP)
        }

        fun decode(s: String): FloatArray {
            val fb = ByteBuffer.wrap(Base64.decode(s, Base64.NO_WRAP)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            val a = FloatArray(fb.remaining())
            fb.get(a)
            return a
        }
    }
}

fun dist2(ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = ax - bx; val dy = ay - by
    return dx * dx + dy * dy
}

fun segDist2(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax; val dy = by - ay
    val l = dx * dx + dy * dy
    val t = if (l == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / l).coerceIn(0f, 1f)
    val qx = ax + t * dx - px; val qy = ay + t * dy - py
    return qx * qx + qy * qy
}

object SStyle {
    const val STICKER = 0
    const val POLAROID = 1
    const val TAPE = 2
    const val HOLO = 3
    const val PLAIN = 4
    val names = arrayOf("Наліпка", "Полароїд", "Скотч", "Голограма", "Без рамки")
}

/** Наліпка. Локальні координати: центр у (0,0), без повороту та масштабу. */
class Sticker(
    val id: String, val file: String, val cut: Boolean, val w: Float, val h: Float,
    var cx: Float, var cy: Float, var scale: Float, var rot: Float, var style: Int,
    var ink: MutableList<Stroke> = mutableListOf(),
    /** Для вирізаних (з прозорістю) наліпок: білий обідок + тінь по контуру. */
    var outline: Boolean = false
) {
    fun copy() = Sticker(id, file, cut, w, h, cx, cy, scale, rot, style, ink.toMutableList(), outline)

    fun frame(out: RectF = RectF()): RectF {
        val hw = w / 2; val hh = h / 2
        if (cut) return out.apply { set(-hw, -hh, hw, hh) }
        when (style) {
            SStyle.STICKER -> out.set(-hw - 14, -hh - 14, hw + 14, hh + 14)
            SStyle.POLAROID -> out.set(-hw - 20, -hh - 20, hw + 20, hh + 78)
            SStyle.HOLO -> out.set(-hw - 18, -hh - 18, hw + 18, hh + 18)
            else -> out.set(-hw, -hh, hw, hh)
        }
        return out
    }

    fun toLocal(x: Float, y: Float, out: FloatArray) {
        val dx = x - cx; val dy = y - cy
        val r = Math.toRadians(-rot.toDouble())
        val c = cos(r).toFloat(); val s = sin(r).toFloat()
        out[0] = (dx * c - dy * s) / scale
        out[1] = (dx * s + dy * c) / scale
    }

    fun toPage(lx: Float, ly: Float, out: FloatArray) {
        val sx = lx * scale; val sy = ly * scale
        val r = Math.toRadians(rot.toDouble())
        val c = cos(r).toFloat(); val s = sin(r).toFloat()
        out[0] = cx + sx * c - sy * s
        out[1] = cy + sx * s + sy * c
    }

    fun contains(x: Float, y: Float): Boolean {
        val o = FloatArray(2)
        toLocal(x, y, o)
        return frame().contains(o[0], o[1])
    }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("f", file).put("cut", cut)
        .put("w", w.toDouble()).put("h", h.toDouble()).put("x", cx.toDouble()).put("y", cy.toDouble())
        .put("s", scale.toDouble()).put("r", rot.toDouble()).put("st", style).put("o", outline)
        .put("ink", JSONArray().apply { ink.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): Sticker {
            val ink = mutableListOf<Stroke>()
            o.optJSONArray("ink")?.let { a -> for (i in 0 until a.length()) ink += Stroke.fromJson(a.getJSONObject(i)) }
            return Sticker(
                o.getString("id"), o.getString("f"), o.optBoolean("cut"),
                o.getDouble("w").toFloat(), o.getDouble("h").toFloat(),
                o.getDouble("x").toFloat(), o.getDouble("y").toFloat(),
                o.getDouble("s").toFloat(), o.getDouble("r").toFloat(), o.optInt("st"), ink,
                o.optBoolean("o")
            )
        }
    }
}

class Page(
    val id: String, val created: Long, var text: String,
    var strokes: MutableList<Stroke>, var stickers: MutableList<Sticker>
) {
    fun isEmpty() = text.isBlank() && strokes.isEmpty() && stickers.isEmpty()

    fun toJson(): JSONObject = JSONObject().put("id", id).put("created", created).put("text", text)
        .put("strokes", JSONArray().apply { strokes.forEach { put(it.toJson()) } })
        .put("stickers", JSONArray().apply { stickers.forEach { put(it.toJson()) } })

    companion object {
        fun create(id: String = newId()) = Page(id, System.currentTimeMillis(), "", mutableListOf(), mutableListOf())

        fun fromJson(o: JSONObject): Page {
            val strokes = mutableListOf<Stroke>()
            o.optJSONArray("strokes")?.let { a -> for (i in 0 until a.length()) strokes += Stroke.fromJson(a.getJSONObject(i)) }
            val stickers = mutableListOf<Sticker>()
            o.optJSONArray("stickers")?.let { a -> for (i in 0 until a.length()) stickers += Sticker.fromJson(a.getJSONObject(i)) }
            return Page(o.getString("id"), o.optLong("created", System.currentTimeMillis()), o.optString("text"), strokes, stickers)
        }
    }
}

class Notebook(
    val id: String, var title: String, var cover: Int, var paper: Int, var font: Int,
    val created: Long, var updated: Long, val pages: MutableList<String>, var lastPage: Int,
    var textScale: Float = 1f,
    var spacing: Float = 1f,
    /** salt/iter/dek — якщо зошит запаролений. */
    var lock: JSONObject? = null
) {
    val locked get() = lock != null

    fun toJson(): JSONObject = JSONObject().put("id", id).put("title", title).put("cover", cover)
        .put("paper", paper).put("font", font).put("created", created).put("updated", updated)
        .put("pages", JSONArray(pages)).put("last", lastPage).put("fs", textScale.toDouble()).put("ls", spacing.toDouble()).put("lock", lock)

    companion object {
        fun fromJson(o: JSONObject): Notebook {
            val a = o.getJSONArray("pages")
            return Notebook(
                o.getString("id"), o.getString("title"), o.optInt("cover"), o.optInt("paper"), o.optInt("font"),
                o.optLong("created"), o.optLong("updated"), MutableList(a.length()) { a.getString(it) }, o.optInt("last"),
                o.optDouble("fs", 1.0).toFloat(),
                o.optDouble("ls", 1.0).toFloat(),
                o.optJSONObject("lock")
            )
        }
    }
}

object Repo {
    private lateinit var root: File

    fun init(ctx: Context) {
        if (!::root.isInitialized) root = File(ctx.filesDir, "notebooks").apply { mkdirs() }
    }

    private fun dir(id: String) = File(root, id)
    fun imgDir(id: String) = File(dir(id), "img").apply { mkdirs() }

    fun list(): List<Notebook> =
        (root.listFiles() ?: emptyArray()).mapNotNull { runCatching { loadMeta(it.name) }.getOrNull() }
            .sortedByDescending { it.updated }

    fun loadMeta(id: String): Notebook = Notebook.fromJson(JSONObject(File(dir(id), "meta.json").readText()))

    fun saveMeta(nb: Notebook) {
        nb.updated = System.currentTimeMillis()
        write(File(dir(nb.id), "meta.json"), nb.toJson().toString())
    }

    fun create(title: String, cover: Int, paper: Int, font: Int): Notebook {
        val now = System.currentTimeMillis()
        val nb = Notebook(newId(), title, cover, paper, font, now, now, mutableListOf(), 0)
        dir(nb.id).mkdirs()
        val p = Page.create()
        savePage(nb.id, p.id, encode(nb.id, p.toJson().toString()))
        nb.pages += p.id
        saveMeta(nb)
        return nb
    }

    fun delete(id: String) = dir(id).deleteRecursively()

    fun loadPage(nbId: String, pageId: String): Page {
        val f = File(dir(nbId), "p_$pageId.json")
        if (!f.exists()) return Page.create(pageId)
        val b = f.readBytes()
        if (Crypto.isEnc(b)) {
            // Без ключа не віддаємо порожню сторінку — інакше її збереження затерло б дані
            val k = Vault.readKey(nbId) ?: throw IllegalStateException("locked")
            return Page.fromJson(JSONObject(String(Crypto.decrypt(k, b))))
        }
        return runCatching { Page.fromJson(JSONObject(String(b))) }.getOrElse { Page.create(pageId) }
    }

    /** Шифрує, якщо зошит запаролений і відкритий. Викликати на головному потоці. */
    fun encode(nbId: String, json: String): ByteArray {
        val b = json.toByteArray()
        return Vault.key(nbId)?.let { Crypto.encrypt(it, b) } ?: b
    }

    fun savePage(nbId: String, pageId: String, bytes: ByteArray) = write(File(dir(nbId), "p_$pageId.json"), bytes)

    /** Картинки наліпок: dir = imgDir(nbId). */
    fun writeImg(dir: File, name: String, bytes: ByteArray) {
        val k = Vault.key(dir.parentFile!!.name)
        write(File(dir, name), k?.let { Crypto.encrypt(it, bytes) } ?: bytes)
    }

    fun readImg(dir: File, name: String): ByteArray? {
        val f = File(dir, name)
        if (!f.exists()) return null
        val b = f.readBytes()
        if (!Crypto.isEnc(b)) return b
        val k = Vault.readKey(dir.parentFile!!.name) ?: return null
        return runCatching { Crypto.decrypt(k, b) }.getOrNull()
    }

    /** Перешифровує всі сторінки й картинки зошита: from=null — були відкриті, to=null — стануть відкритими. */
    fun recrypt(nbId: String, from: javax.crypto.SecretKey?, to: javax.crypto.SecretKey?) {
        val files = (dir(nbId).listFiles { f -> f.name.startsWith("p_") && f.name.endsWith(".json") } ?: emptyArray()) +
            (imgDir(nbId).listFiles { f -> !f.name.endsWith(".tmp") } ?: emptyArray())
        for (f in files) {
            val b = f.readBytes()
            val plain = if (Crypto.isEnc(b)) {
                if (from == null) continue
                runCatching { Crypto.decrypt(from, b) }.getOrNull() ?: continue
            } else b
            if (to == null && !Crypto.isEnc(b)) continue
            write(f, to?.let { Crypto.encrypt(it, plain) } ?: plain)
        }
    }

    fun deletePage(nbId: String, pageId: String) {
        File(dir(nbId), "p_$pageId.json").delete()
    }

    private fun write(f: File, s: String) = write(f, s.toByteArray())

    private fun write(f: File, s: ByteArray) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeBytes(s)
        if (!tmp.renameTo(f)) {
            f.delete(); tmp.renameTo(f)
        }
    }
}
