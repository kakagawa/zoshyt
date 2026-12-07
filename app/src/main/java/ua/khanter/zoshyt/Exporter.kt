package ua.khanter.zoshyt

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import android.os.Environment
import android.provider.MediaStore
import android.view.View

object Exporter {
    private fun pageView(ctx: Context, nb: Notebook, skin: Skin) = PageView(ctx, interactive = false).apply {
        dir = Repo.imgDir(nb.id)
        paper = nb.paper
        font = nb.font
        textScale = nb.textScale
        spacing = nb.spacing
        this.skin = skin
    }

    private fun layout(v: View) {
        repeat(3) {
            v.measure(
                View.MeasureSpec.makeMeasureSpec(PageView.PW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(PageView.PH, View.MeasureSpec.EXACTLY)
            )
            v.layout(0, 0, PageView.PW, PageView.PH)
        }
    }

    fun bitmap(ctx: Context, nb: Notebook, page: Page, number: Int, skin: Skin): Bitmap {
        val v = pageView(ctx, nb, skin)
        v.bind(page, number)
        layout(v)
        val b = Bitmap.createBitmap(PageView.PW, PageView.PH, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        return b
    }

    fun saveImage(ctx: Context, b: Bitmap, name: String): Boolean = runCatching {
        val cv = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Зошит")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return@runCatching false
        ctx.contentResolver.openOutputStream(uri)?.use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return@runCatching false
        true
    }.getOrDefault(false)

    fun pdf(ctx: Context, nb: Notebook, pages: List<Page>, skin: Skin): Boolean = runCatching {
        val doc = PdfDocument()
        val v = pageView(ctx, nb, skin)
        val pw = 420; val ph = 630
        pages.forEachIndexed { i, p ->
            v.bind(p, i + 1)
            layout(v)
            val pg = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
            pg.canvas.scale(pw / PageView.PW.toFloat(), ph / PageView.PH.toFloat())
            v.draw(pg.canvas)
            doc.finishPage(pg)
        }
        val cv = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName(nb.title) + ".pdf")
            put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return@runCatching false
        ctx.contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) }
        doc.close()
        true
    }.getOrDefault(false)

    fun safeName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "Зошит" }
}
