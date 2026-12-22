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
        const val SCREENSAVER_SUBFOLDER = "TTss"
        const val INBOX = "TTinbox"
    }

    /** Where pictures (and the KOReader patch's notes) are dropped for Tale Tally: Pictures/TTinbox on the main storage. */
    fun inboxDir(): File = File(root, "Pictures/$INBOX")

    /** The old place, inside the Books folder: still read, so nothing left there before the move is lost. */
    fun oldInboxDir(): File = File(booksDir, INBOX)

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

    /** Keep one picture of the current book's screensaver, at a place and name you choose, up to date. */
    var currentBookOn: Boolean
        get() = prefs.getBoolean("currentBookOn", false)
        set(v) = prefs.edit().putBoolean("currentBookOn", v).apply()

    /** The folder for that picture. Not set = the Pictures folder on the main storage. */
    var currentBookDir: String
        get() = prefs.getString("currentBookDir", null)?.takeIf { it.isNotBlank() } ?: "$root/Pictures"
        set(v) = prefs.edit().putString("currentBookDir", v.trim()).apply()

    /** Its file name (always saved as a PNG, so ".png" is added if missing). */
    var currentBookName: String
        get() = prefs.getString("currentBookName", null)?.takeIf { it.isNotBlank() } ?: "current-book.png"
        set(v) = prefs.edit().putString("currentBookName", v.trim()).apply()

    /** What the picture was last made from, so it is only rewritten when the book (or a setting) changes. */
    var currentBookStamp: String
        get() = prefs.getString("currentBookStamp", "") ?: ""
        set(v) = prefs.edit().putString("currentBookStamp", v).apply()

    fun currentBookFile(): File {
        var name = currentBookName.replace(Regex("[\\\\/:*?\"<>|]"), "").trim().ifEmpty { "current-book.png" }
        if (!name.lowercase().endsWith(".png")) name = name.substringBeforeLast('.', name) + ".png"
        return File(currentBookDir, name)
    }

    /** Daily reading goal in minutes (books and games together). */
    var goalMinutes: Int
        get() = prefs.getInt("goalMinutes", 20)
        set(v) = prefs.edit().putInt("goalMinutes", v.coerceIn(1, 1440)).apply()

    /** First day of the week, as java.time.DayOfWeek.getValue() (1 = Monday ... 7 = Sunday). */
    var weekStart: Int
        get() = prefs.getInt("weekStart", 1)
        set(v) = prefs.edit().putInt("weekStart", ((v - 1 + 7) % 7) + 1).apply()

    /** Range for stats widgets that have not been given their own: week, fortnight or month. */
    var statsRange: String
        get() = prefs.getString("statsRange", "week") ?: "week"
        set(v) = prefs.edit().putString("statsRange", v).apply()

    /** The range chosen for one stats widget (falls back to [statsRange]). */
    fun widgetRange(id: Int): String = prefs.getString("statsRange_$id", null) ?: statsRange
    fun setWidgetRange(id: Int, v: String) = prefs.edit().putString("statsRange_$id", v).apply()
    fun forgetWidget(id: Int) = prefs.edit().remove("statsRange_$id").remove("statsBase_$id").remove("statsBase_${id + 1_000_000}").remove("clock_$id").apply()

    /** The width (dp) a stats widget had when it was first drawn; 0 = not recorded yet. */
    fun widgetBase(id: Int): Float = prefs.getFloat("statsBase_$id", 0f)
    fun setWidgetBase(id: Int, v: Float) = prefs.edit().putFloat("statsBase_$id", v).apply()

    /** Clock widget choices for one widget. [align]: 0 left, 1 centre, 2 right. Defaults apply until it is configured. */
    data class ClockOptions(val hour24: Boolean = true, val date: Boolean = true, val status: Boolean = true, val align: Int = 1)

    fun clockOptions(id: Int): ClockOptions {
        val v = prefs.getString("clock_$id", null) ?: return ClockOptions()
        val p = v.split(",")
        if (p.size < 3) return ClockOptions()
        return ClockOptions(p[0] == "1", p[1] == "1", p[2] == "1", p.getOrNull(3)?.toIntOrNull()?.coerceIn(0, 2) ?: 1)
    }

    fun setClockOptions(id: Int, o: ClockOptions) {
        fun f(b: Boolean) = if (b) "1" else "0"
        prefs.edit().putString("clock_$id", "${f(o.hour24)},${f(o.date)},${f(o.status)},${o.align}").apply()
    }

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
