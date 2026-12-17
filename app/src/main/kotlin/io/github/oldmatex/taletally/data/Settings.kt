package io.github.oldmatex.taletally.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import java.io.File

/** Where Tale Tally looks for things. The defaults match the Boox setup; each can be changed on the main screen. */
class Settings(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("taletally", Context.MODE_PRIVATE)
    private val root: String = Environment.getExternalStorageDirectory().path

    var koreaderDir: String
        get() = prefs.getString("koreaderDir", "$root/koreader") ?: "$root/koreader"
        set(v) = prefs.edit().putString("koreaderDir", v.trim()).apply()

    var booksDir: String
        get() = prefs.getString("booksDir", "$root/Books") ?: "$root/Books"
        set(v) = prefs.edit().putString("booksDir", v.trim()).apply()

    var fabDir: String
        get() = prefs.getString("fabDir", "$root/Fabularium-Eink") ?: "$root/Fabularium-Eink"
        set(v) = prefs.edit().putString("fabDir", v.trim()).apply()

    /** Where the screensavers are saved. Not set = a "screensavers" folder inside the Books folder. */
    var screensaverDir: String
        get() = prefs.getString("screensaverDir", null)?.takeIf { it.isNotBlank() } ?: "$booksDir/screensavers"
        set(v) = prefs.edit().putString("screensaverDir", v.trim()).apply()

    /** Save them in a subfolder of that folder (named [SCREENSAVER_SUBFOLDER]) instead of straight into it. */
    var screensaverSubfolder: Boolean
        get() = prefs.getBoolean("screensaverSubfolder", false)
        set(v) = prefs.edit().putBoolean("screensaverSubfolder", v).apply()

    /** The folder the screensavers really go in. */
    fun screensaverOutDir(): File = File(screensaverDir).let { if (screensaverSubfolder) File(it, SCREENSAVER_SUBFOLDER) else it }

    companion object {
        const val SCREENSAVER_SUBFOLDER = "TTss (Tale Tally screensavers)"
    }

    /** E-ink mode: use the cover-eink picture (or a black-and-white one made here). Off = the colour cover. */
    var einkMode: Boolean
        get() = prefs.getBoolean("einkMode", false)
        set(v) = prefs.edit().putBoolean("einkMode", v).apply()

    /** Screensaver borders: true = white, false = black. */
    var fillWhite: Boolean
        get() = prefs.getBoolean("fillWhite", true)
        set(v) = prefs.edit().putBoolean("fillWhite", v).apply()

    /** Make screensavers for new books on every refresh. */
    var autoScreensavers: Boolean
        get() = prefs.getBoolean("autoScreensavers", false)
        set(v) = prefs.edit().putBoolean("autoScreensavers", v).apply()

    /** Tale Tally's own database lives here, where you can see it and copy it. */
    val dbFile: File get() = File(File(root, "Documents/TaleTally"), "taletally.sqlite3")
}

object Access {
    /** Tale Tally needs to read other apps' folders, so it needs all-files access (Android 11+) or storage permission. */
    fun hasAllFiles(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            ctx.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
                ctx.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
}
