package ua.khanter.zoshyt

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Base64
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** AES-256-GCM. Формат файлу: "ZSE1" + IV(12) + шифротекст із тегом. */
object Crypto {
    private val MAGIC = byteArrayOf('Z'.code.toByte(), 'S'.code.toByte(), 'E'.code.toByte(), '1'.code.toByte())
    private const val ITER = 120_000
    private val rnd = SecureRandom()

    fun isEnc(b: ByteArray) = b.size > 4 + 12 && (0 until 4).all { b[it] == MAGIC[it] }

    fun encrypt(key: SecretKey, data: ByteArray): ByteArray {
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        return MAGIC + iv + c.doFinal(data)
    }

    fun decrypt(key: SecretKey, b: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, b, 4, 12))
        return c.doFinal(b, 16, b.size - 16)
    }

    fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun derive(pw: String, salt: ByteArray, iter: Int): SecretKey {
        val spec = PBEKeySpec(pw.toCharArray(), salt, iter, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(raw, "AES")
    }

    /** Загортає ключ даних паролем. Змінити пароль = перезагорнути, без перешифрування файлів. */
    fun wrap(dek: SecretKey, pw: String): JSONObject {
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val kek = derive(pw, salt, ITER)
        return JSONObject()
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iter", ITER)
            .put("dek", Base64.encodeToString(encrypt(kek, dek.encoded), Base64.NO_WRAP))
    }

    /** null — пароль невірний. */
    fun unwrap(lock: JSONObject, pw: String): SecretKey? = runCatching {
        val salt = Base64.decode(lock.getString("salt"), Base64.NO_WRAP)
        val kek = derive(pw, salt, lock.getInt("iter"))
        SecretKeySpec(decrypt(kek, Base64.decode(lock.getString("dek"), Base64.NO_WRAP)), "AES") as SecretKey
    }.getOrNull()
}

/** Ключі відкритих зошитів — тільки в пам'яті, поки зошит відкритий. */
object Vault {
    private val keys = ConcurrentHashMap<String, SecretKey>()
    /** Ключі, якими ще можна лише читати (під час зняття пароля). */
    private val readOnly = ConcurrentHashMap<String, SecretKey>()

    fun key(id: String): SecretKey? = keys[id]
    fun readKey(id: String): SecretKey? = keys[id] ?: readOnly[id]
    fun put(id: String, k: SecretKey) { keys[id] = k }

    fun lock(id: String) {
        keys.remove(id); readOnly.remove(id)
        StickerArt.clear()
    }

    fun unlock(nb: Notebook, pw: String): Boolean {
        val k = Crypto.unwrap(nb.lock ?: return true, pw) ?: return false
        keys[nb.id] = k
        return true
    }

    /** Ставить пароль на незапаролений зошит. Перешифрування файлів — на io-потоці. */
    fun enable(nb: Notebook, pw: String, io: (Runnable) -> Unit) {
        val k = Crypto.newKey()
        nb.lock = Crypto.wrap(k, pw)
        keys[nb.id] = k
        io(Runnable { Repo.recrypt(nb.id, null, k); Repo.saveMeta(nb) })
    }

    fun change(nb: Notebook, pw: String, io: (Runnable) -> Unit) {
        val k = keys[nb.id] ?: return
        nb.lock = Crypto.wrap(k, pw)
        io(Runnable { Repo.saveMeta(nb) })
    }

    fun disable(nb: Notebook, io: (Runnable) -> Unit) {
        val k = keys.remove(nb.id) ?: return
        readOnly[nb.id] = k
        nb.lock = null
        io(Runnable { Repo.recrypt(nb.id, k, null); Repo.saveMeta(nb); readOnly.remove(nb.id) })
    }
}

private val ui = Handler(Looper.getMainLooper())

private fun Activity.pwField(hint: String) = EditText(this).apply {
    this.hint = hint
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
}

private fun Activity.pwBox(vararg views: android.view.View) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dpi(22), dpi(8), dpi(22), 0)
    views.forEach { addView(it) }
}

/** Питає пароль, перевіряє (PBKDF2 — у фоні) і відкриває ключ. */
fun Activity.askUnlock(nb: Notebook, skin: Skin, title: String = "🔒 ${nb.title}", onOk: () -> Unit, onCancel: () -> Unit) {
    val et = pwField("Пароль")
    val err = TextView(this).apply { setTextColor(0xFFD32F2F.toInt()); textSize = 13f }
    val d = AlertDialog.Builder(this, dialogTheme(skin))
        .setTitle(title)
        .setView(pwBox(et, err))
        .setPositiveButton("Відкрити", null)
        .setNegativeButton("Скасувати") { _, _ -> onCancel() }
        .setOnCancelListener { onCancel() }
        .create()
    d.setOnShowListener {
        val ok = d.getButton(AlertDialog.BUTTON_POSITIVE)
        val check = {
            val pw = et.text.toString()
            ok.isEnabled = false; err.text = "Перевіряю…"
            Thread {
                val good = Vault.unlock(nb, pw)
                ui.post {
                    if (isFinishing) return@post
                    if (good) { d.dismiss(); onOk() } else {
                        ok.isEnabled = true; err.text = "Невірний пароль"; et.selectAll()
                    }
                }
            }.start()
        }
        ok.setOnClickListener { check() }
        et.setOnEditorActionListener { _, _, _ -> check(); true }
        et.requestFocus()
    }
    d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    d.show()
}

/** Новий пароль (двічі). Для зміни/зняття — спершу поточний. */
fun Activity.askNewPassword(skin: Skin, title: String, needCurrent: Notebook?, onOk: (String) -> Unit) {
    val cur = pwField("Поточний пароль")
    val p1 = pwField("Новий пароль")
    val p2 = pwField("Повтори пароль")
    val err = TextView(this).apply { setTextColor(0xFFD32F2F.toInt()); textSize = 13f }
    val note = TextView(this).apply {
        text = "⚠️ Якщо забудеш пароль — зошит не відновити, навіть мені 🙃"
        textSize = 12f; setPadding(0, dpi(8), 0, 0)
    }
    val views = if (needCurrent != null) arrayOf(cur, p1, p2, note, err) else arrayOf(p1, p2, note, err)
    val d = AlertDialog.Builder(this, dialogTheme(skin))
        .setTitle(title)
        .setView(pwBox(*views))
        .setPositiveButton("Зберегти", null)
        .setNegativeButton("Скасувати", null)
        .create()
    d.setOnShowListener {
        val ok = d.getButton(AlertDialog.BUTTON_POSITIVE)
        ok.setOnClickListener {
            val a = p1.text.toString(); val b = p2.text.toString()
            when {
                a.length < 4 -> err.text = "Мінімум 4 символи"
                a != b -> err.text = "Паролі не збігаються"
                needCurrent == null -> { d.dismiss(); onOk(a) }
                else -> {
                    ok.isEnabled = false; err.text = "Перевіряю…"
                    Thread {
                        val good = Crypto.unwrap(needCurrent.lock!!, cur.text.toString()) != null
                        ui.post {
                            if (good) { d.dismiss(); onOk(a) } else { ok.isEnabled = true; err.text = "Невірний поточний пароль" }
                        }
                    }.start()
                }
            }
        }
    }
    d.show()
}

/** Підтвердження поточним паролем (для зняття пароля / видалення). */
fun Activity.confirmPassword(nb: Notebook, skin: Skin, title: String, onOk: () -> Unit) {
    val et = pwField("Пароль")
    val err = TextView(this).apply { setTextColor(0xFFD32F2F.toInt()); textSize = 13f }
    val d = AlertDialog.Builder(this, dialogTheme(skin))
        .setTitle(title)
        .setView(pwBox(et, err))
        .setPositiveButton("OK", null)
        .setNegativeButton("Скасувати", null)
        .create()
    d.setOnShowListener {
        val ok = d.getButton(AlertDialog.BUTTON_POSITIVE)
        ok.setOnClickListener {
            ok.isEnabled = false; err.text = "Перевіряю…"
            val pw = et.text.toString()
            Thread {
                val good = nb.lock?.let { Crypto.unwrap(it, pw) != null } ?: true
                ui.post { if (good) { d.dismiss(); onOk() } else { ok.isEnabled = true; err.text = "Невірний пароль" } }
            }.start()
        }
    }
    d.show()
}
