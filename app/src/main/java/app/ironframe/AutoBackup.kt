package app.ironframe

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.time.LocalDateTime

/**
 * Rewrites one file the person picked, usually in Google Drive, after every change.
 * Drive's own app does the uploading, so this app needs no sign-in and no internet permission.
 */
class AutoBackup(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE)
    private val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    val uri get() = prefs.getString("uri", null)
    val last get() = prefs.getString("last", null)?.let(LocalDateTime::parse)
    /** A change hasn't reached the file yet. Kept on disk so it is retried after a crash. */
    val pending get() = uri != null && prefs.getBoolean("pending", false)

    fun choose(u: Uri) {
        stop()
        ctx.contentResolver.takePersistableUriPermission(u, rw)
        prefs.edit().putString("uri", "$u").putBoolean("pending", true).apply()
    }

    fun stop() {
        uri?.let { runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(it), rw) } }
        prefs.edit().clear().apply()
    }

    fun changed() { if (uri != null) prefs.edit().putBoolean("pending", true).apply() }

    @Synchronized
    fun write(json: String): Boolean {
        val target = uri ?: return false
        return runCatching { ctx.contentResolver.openOutputStream(Uri.parse(target), "wt")!!.use { it.write(json.toByteArray()) } }.isSuccess.also {
            if (it) prefs.edit().putBoolean("pending", false).putString("last", "${LocalDateTime.now()}").apply()
        }
    }
}
