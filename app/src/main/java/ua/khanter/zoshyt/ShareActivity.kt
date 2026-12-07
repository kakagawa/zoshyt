package ua.khanter.zoshyt

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import java.io.File

/** Приймає картинки через «Поділитися» (напр. вирізаний об'єкт із Галереї) і вставляє їх у зошит. */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(this)
        val uris = mutableListOf<Uri>()
        @Suppress("DEPRECATION")
        when (intent?.action) {
            Intent.ACTION_SEND -> (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: intent.clipData?.getItemAt(0)?.uri)?.let { uris += it }
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris += it }
        }
        if (uris.isEmpty()) { toast("Немає картинок"); finish(); return }

        // Копіюємо одразу, поки є дозвіл на читання
        val dir = File(cacheDir, "share").apply { mkdirs() }
        val files = uris.mapNotNull { u ->
            runCatching {
                val f = File(dir, newId())
                contentResolver.openInputStream(u)!!.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                f.path
            }.getOrNull()
        }
        if (files.isEmpty()) { toast("Не вдалося прочитати картинку"); finish(); return }

        val skin = Skins.byId(Prefs(this).skin)
        val list = Repo.list()
        val names = (list.map { "📓 ${it.title}" } + "＋ Новий зошит").toTypedArray()
        AlertDialog.Builder(this, dialogTheme(skin))
            .setTitle("Вклеїти в зошит")
            .setItems(names) { _, which ->
                val nb = list.getOrNull(which) ?: Repo.create("Зошит ${list.size + 1}", list.size % Covers.all.size, 0, 0)
                startActivity(
                    Intent(this, NotebookActivity::class.java)
                        .putExtra("id", nb.id)
                        .putStringArrayListExtra("import", ArrayList(files))
                )
                finish()
            }
            .setOnCancelListener { files.forEach { File(it).delete() }; finish() }
            .show()
    }
}
