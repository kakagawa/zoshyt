package ua.khanter.zoshyt

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Побудова та малювання штрихів. Всі контури — об'єднання опуклих чотирикутників одного напрямку (WINDING). */
object Ink {
    private const val NIB_ANGLE = -0.72f
    private val nibX = cos(NIB_ANGLE)
    private val nibY = sin(NIB_ANGLE)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    fun build(tool: Int, width: Float, p: FloatArray, n: Int): Path = when (tool) {
        Tool.MARKER -> linePath(p, n)
        Tool.NIB -> nibPath(width, p, n)
        else -> penPath(width, p, n)
    }

    private fun quad(path: Path, ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float) {
        val area = (ax * by - bx * ay) + (bx * cy - cx * by) + (cx * dy - dx * cy) + (dx * ay - ax * dy)
        path.moveTo(ax, ay)
        if (area >= 0) { path.lineTo(bx, by); path.lineTo(cx, cy); path.lineTo(dx, dy) }
        else { path.lineTo(dx, dy); path.lineTo(cx, cy); path.lineTo(bx, by) }
        path.close()
    }

    private fun penPath(w: Float, p: FloatArray, n: Int): Path {
        val path = Path()
        val cnt = n / 3
        if (cnt == 0) return path
        fun hw(i: Int) = max(w * 0.5f * (0.3f + 0.7f * p[i * 3 + 2].coerceIn(0f, 1f)), 0.6f)
        if (cnt == 1) {
            path.addCircle(p[0], p[1], hw(0), Path.Direction.CW); return path
        }
        val lx = FloatArray(cnt); val ly = FloatArray(cnt); val rx = FloatArray(cnt); val ry = FloatArray(cnt)
        for (i in 0 until cnt) {
            val a = max(i - 1, 0); val b = min(i + 1, cnt - 1)
            var tx = p[b * 3] - p[a * 3]; var ty = p[b * 3 + 1] - p[a * 3 + 1]
            val len = hypot(tx, ty)
            if (len < 1e-4f) { tx = 1f; ty = 0f } else { tx /= len; ty /= len }
            val h = hw(i)
            lx[i] = p[i * 3] - ty * h; ly[i] = p[i * 3 + 1] + tx * h
            rx[i] = p[i * 3] + ty * h; ry[i] = p[i * 3 + 1] - tx * h
        }
        for (i in 0 until cnt - 1) quad(path, lx[i], ly[i], lx[i + 1], ly[i + 1], rx[i + 1], ry[i + 1], rx[i], ry[i])
        path.addCircle(p[0], p[1], hw(0), Path.Direction.CW)
        path.addCircle(p[(cnt - 1) * 3], p[(cnt - 1) * 3 + 1], hw(cnt - 1), Path.Direction.CW)
        for (i in 1 until cnt - 1) {
            val ax = p[i * 3] - p[i * 3 - 3]; val ay = p[i * 3 + 1] - p[i * 3 - 2]
            val bx = p[i * 3 + 3] - p[i * 3]; val by = p[i * 3 + 4] - p[i * 3 + 1]
            val la = hypot(ax, ay); val lb = hypot(bx, by)
            if (la > 0 && lb > 0 && (ax * bx + ay * by) / (la * lb) < 0.75f) path.addCircle(p[i * 3], p[i * 3 + 1], hw(i), Path.Direction.CW)
        }
        return path
    }

    private fun nibPath(w: Float, p: FloatArray, n: Int): Path {
        val path = Path()
        val cnt = n / 3
        if (cnt == 0) return path
        fun hw(i: Int) = w * 0.5f * (0.45f + 0.55f * p[i * 3 + 2].coerceIn(0f, 1f))
        if (cnt == 1) {
            val h = hw(0)
            quad(path, p[0] + nibX * h - nibY, p[1] + nibY * h + nibX, p[0] + nibX * h + nibY, p[1] + nibY * h - nibX,
                p[0] - nibX * h + nibY, p[1] - nibY * h - nibX, p[0] - nibX * h - nibY, p[1] - nibY * h + nibX)
            return path
        }
        for (i in 0 until cnt - 1) {
            val h0 = hw(i); val h1 = hw(i + 1)
            val x0 = p[i * 3]; val y0 = p[i * 3 + 1]; val x1 = p[i * 3 + 3]; val y1 = p[i * 3 + 4]
            quad(path, x0 + nibX * h0, y0 + nibY * h0, x1 + nibX * h1, y1 + nibY * h1,
                x1 - nibX * h1, y1 - nibY * h1, x0 - nibX * h0, y0 - nibY * h0)
        }
        return path
    }

    fun linePath(p: FloatArray, n: Int): Path {
        val path = Path()
        val cnt = n / 3
        if (cnt == 0) return path
        path.moveTo(p[0], p[1])
        if (cnt == 1) { path.lineTo(p[0] + 0.1f, p[1]); return path }
        for (i in 1 until cnt - 1) {
            val mx = (p[i * 3] + p[i * 3 + 3]) / 2; val my = (p[i * 3 + 1] + p[i * 3 + 4]) / 2
            path.quadTo(p[i * 3], p[i * 3 + 1], mx, my)
        }
        path.lineTo(p[(cnt - 1) * 3], p[(cnt - 1) * 3 + 1])
        return path
    }

    fun draw(c: Canvas, s: Stroke, skin: Skin) {
        if (s.path == null) {
            s.path = build(s.tool, s.width, s.pts, s.pts.size)
            if (s.tool == Tool.NIB) s.path2 = linePath(s.pts, s.pts.size)
        }
        paint(c, s.tool, s.color, s.width, s.path!!, s.path2, skin)
    }

    fun paint(c: Canvas, tool: Int, color: Int, width: Float, path: Path, path2: Path?, skin: Skin) {
        val col = if (color == 0) skin.ink else color
        if (tool == Tool.MARKER) {
            line.color = col
            line.alpha = if (skin.dark) 0x80 else 0x78
            line.strokeWidth = width
            line.strokeCap = Paint.Cap.SQUARE
            line.blendMode = if (skin.dark) null else BlendMode.MULTIPLY
            c.drawPath(path, line)
            line.blendMode = null
            line.strokeCap = Paint.Cap.ROUND
            line.alpha = 255
            return
        }
        fill.color = col
        if (skin.fx == Fx.NEON) fill.setShadowLayer(10f, 0f, 0f, col) else fill.clearShadowLayer()
        c.drawPath(path, fill)
        if (path2 != null) {
            line.color = col
            line.strokeWidth = max(1.4f, width * 0.07f)
            c.drawPath(path2, line)
        }
    }
}
