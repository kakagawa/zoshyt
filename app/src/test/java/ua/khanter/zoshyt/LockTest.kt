package ua.khanter.zoshyt

import android.content.Intent
import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LockTest {
    private val now: (Runnable) -> Unit = { it.run() }

    @Test
    fun encryptLockUnlock() {
        val ctx = RuntimeEnvironment.getApplication()
        Repo.init(ctx)
        val nb = Repo.create("Таємниці", 0, 0, 0)
        val pid = nb.pages[0]
        val secret = "Мій секрет 12345"
        val page = Repo.loadPage(nb.id, pid).apply { text = secret }
        Repo.savePage(nb.id, pid, Repo.encode(nb.id, page.toJson().toString()))
        val img = StickerMaker.fromBitmap(Bitmap.createBitmap(50, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(-0x10000) }, Repo.imgDir(nb.id))
        val pageFile = File(Repo.imgDir(nb.id).parentFile, "p_$pid.json")
        val imgFile = File(Repo.imgDir(nb.id), img.file)
        assertTrue(String(pageFile.readBytes()).contains(secret))

        // ставимо пароль
        Vault.enable(nb, "kitty", now)
        assertTrue(Crypto.isEnc(pageFile.readBytes()))
        assertFalse(String(pageFile.readBytes(), Charsets.ISO_8859_1).contains("секрет"))
        assertTrue(Crypto.isEnc(imgFile.readBytes()))
        assertTrue(Repo.loadMeta(nb.id).locked)

        // закрили
        Vault.lock(nb.id)
        assertTrue(runCatching { Repo.loadPage(nb.id, pid) }.isFailure)
        assertNull(Repo.readImg(Repo.imgDir(nb.id), img.file))

        // невірний / вірний пароль (meta з диска)
        val meta = Repo.loadMeta(nb.id)
        assertFalse(Vault.unlock(meta, "wrong"))
        assertTrue(Vault.unlock(meta, "kitty"))
        assertEquals(secret, Repo.loadPage(nb.id, pid).text)
        assertNotNull(StickerArt.bitmap(Repo.imgDir(nb.id), img.file))

        // нові збереження теж шифруються
        val p2 = Repo.loadPage(nb.id, pid).apply { text = "ще секрет" }
        Repo.savePage(nb.id, pid, Repo.encode(nb.id, p2.toJson().toString()))
        assertTrue(Crypto.isEnc(pageFile.readBytes()))

        // зміна пароля
        Vault.change(meta, "dog2", now)
        Vault.lock(nb.id)
        val m2 = Repo.loadMeta(nb.id)
        assertFalse(Vault.unlock(m2, "kitty"))
        assertTrue(Vault.unlock(m2, "dog2"))
        assertEquals("ще секрет", Repo.loadPage(nb.id, pid).text)

        // зняття пароля
        Vault.disable(m2, now)
        assertFalse(Crypto.isEnc(pageFile.readBytes()))
        assertFalse(Crypto.isEnc(imgFile.readBytes()))
        assertFalse(Repo.loadMeta(nb.id).locked)
        Vault.lock(nb.id)
        assertEquals("ще секрет", Repo.loadPage(nb.id, pid).text)
    }

    @Test
    fun lockedNotebookAsksPassword() {
        val ctx = RuntimeEnvironment.getApplication()
        Repo.init(ctx)
        val nb = Repo.create("Закритий", 0, 0, 0)
        Vault.enable(nb, "1234", now)
        Vault.lock(nb.id)
        val a = Robolectric.buildActivity(NotebookActivity::class.java, Intent(ctx, NotebookActivity::class.java).putExtra("id", nb.id)).setup()
        val d = ShadowDialog.getLatestDialog()
        assertNotNull("діалог пароля", d)
        assertTrue(d.isShowing)
        assertFalse(a.get().isFinishing)
    }
}
