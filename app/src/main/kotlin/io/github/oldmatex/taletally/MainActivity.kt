package io.github.oldmatex.taletally

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.oldmatex.taletally.data.Access
import io.github.oldmatex.taletally.data.Covers
import io.github.oldmatex.taletally.data.Importer
import io.github.oldmatex.taletally.data.Store
import io.github.oldmatex.taletally.logic.Item
import io.github.oldmatex.taletally.logic.Rules
import io.github.oldmatex.taletally.widget.WidgetUpdater
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.content.Context
import io.github.oldmatex.taletally.data.Settings as TaleSettings

/** One plain screen: allow file access, set the three folders, refresh, and see what was found. */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var list: TextView
    private lateinit var allowButton: Button
    private lateinit var koreaderField: EditText
    private lateinit var booksField: EditText
    private lateinit var fabField: EditText
    private lateinit var ssField: EditText
    private lateinit var currentDirField: EditText
    private lateinit var currentNameField: EditText

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = TaleSettings(this)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        fun label(text: String, size: Float = 16f, bold: Boolean = false) = TextView(this).apply {
            this.text = text
            textSize = size
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(android.graphics.Color.BLACK)
        }
        fun field(hint: String, value: String) = EditText(this).apply {
            setText(value)
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setTextColor(android.graphics.Color.BLACK)
        }

        column.addView(label("Tale Tally", 28f, true))
        status = label("")
        column.addView(status)

        allowButton = Button(this).apply {
            text = "Allow file access"
            setOnClickListener { askForAccess() }
        }
        column.addView(allowButton)

        column.addView(label("KOReader folder", 14f))
        koreaderField = field("KOReader folder", settings.koreaderDir)
        column.addView(koreaderField)
        column.addView(label("Books folder (where the .sdr folders are)", 14f))
        booksField = field("Books folder", settings.booksDir)
        column.addView(booksField)
        column.addView(label("Fabularium folder", 14f))
        fabField = field("Fabularium folder", settings.fabDir)
        column.addView(fabField)
        column.addView(label("Screensaver folder (where the screensavers are saved)", 14f))
        ssField = field("Screensaver folder", settings.screensaverDir)
        column.addView(ssField)
        column.addView(
            android.widget.CheckBox(this).apply {
                text = "Put them in a subfolder named ${TaleSettings.SCREENSAVER_SUBFOLDER}"
                textSize = 16f
                setTextColor(android.graphics.Color.BLACK)
                isChecked = settings.screensaverSubfolder
                setOnCheckedChangeListener { _, on -> settings.screensaverSubfolder = on }
            },
        )

        column.addView(
            android.widget.CheckBox(this).apply {
                text = "E-ink mode (use the e-ink cover; off = colour cover)"
                textSize = 16f
                setTextColor(android.graphics.Color.BLACK)
                isChecked = settings.einkMode
                setOnCheckedChangeListener { _, on ->
                    settings.einkMode = on
                    val ctx: Context = applicationContext
                    Thread { WidgetUpdater.updateAll(ctx, false) }.start()
                }
            },
        )
        column.addView(
            android.widget.CheckBox(this).apply {
                text = "Screensaver borders white (off = black)"
                textSize = 16f
                setTextColor(android.graphics.Color.BLACK)
                isChecked = settings.fillWhite
                setOnCheckedChangeListener { _, on -> settings.fillWhite = on }
            },
        )
        column.addView(
            android.widget.CheckBox(this).apply {
                text = "Make screensavers for new books automatically"
                textSize = 16f
                setTextColor(android.graphics.Color.BLACK)
                isChecked = settings.autoScreensavers
                setOnCheckedChangeListener { _, on -> settings.autoScreensavers = on }
            },
        )
        column.addView(
            android.widget.CheckBox(this).apply {
                text = "Keep one picture of the book I read last up to date (for a device screensaver)"
                textSize = 16f
                setTextColor(android.graphics.Color.BLACK)
                isChecked = settings.currentBookOn
                setOnCheckedChangeListener { _, on ->
                    settings.currentBookOn = on
                    saveFolders()
                    val ctx: Context = applicationContext
                    Thread { WidgetUpdater.updateAll(ctx, false) }.start()
                }
            },
        )
        column.addView(label("Folder for that picture (not set = the Pictures folder)", 14f))
        currentDirField = field("Current book folder", settings.currentBookDir)
        column.addView(currentDirField)
        column.addView(label("Its file name", 14f))
        currentNameField = field("File name", settings.currentBookName)
        column.addView(currentNameField)
        column.addView(
            Button(this).apply {
                text = "Make the current book picture now"
                setOnClickListener {
                    saveFolders()
                    val ctx: Context = applicationContext
                    status.text = "Making ${TaleSettings(ctx).currentBookFile().path} ..."
                    Thread {
                        val s = TaleSettings(ctx)
                        s.currentBookStamp = "" // force it
                        WidgetUpdater.updateAll(ctx, false)
                        runOnUiThread {
                            status.text = if (s.currentBookFile().isFile) "Current book picture: ${s.currentBookFile().path}"
                            else "Could not make it: switch it on above, and check the book has a cover."
                        }
                    }.start()
                }
            },
        )
        column.addView(
            Button(this).apply {
                text = "Make e-ink covers for books"
                setOnClickListener { runCovers(false) }
            },
        )
        column.addView(
            Button(this).apply {
                text = "Make screensavers for every book"
                setOnClickListener { runCovers(true) }
            },
        )
        column.addView(label("Reading goal (minutes a day, books and games together)", 14f))
        column.addView(
            EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(settings.goalMinutes.toString())
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun afterTextChanged(e: android.text.Editable?) {
                        e?.toString()?.toIntOrNull()?.let { if (it > 0) settings.goalMinutes = it }
                    }
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                })
            },
        )
        column.addView(
            Button(this).apply {
                fun names() = "Week starts on: " + java.time.DayOfWeek.of(settings.weekStart)
                    .getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())
                text = names()
                setOnClickListener { settings.weekStart = settings.weekStart + 1; text = names() }
            },
        )
        column.addView(
            Button(this).apply {
                fun names() = "Stats widget shows (default): " + settings.statsRange
                text = names()
                setOnClickListener {
                    settings.statsRange = when (settings.statsRange) { "week" -> "fortnight"; "fortnight" -> "month"; else -> "week" }
                    text = names()
                }
            },
        )
        column.addView(
            Button(this).apply {
                text = "Reading calendar"
                setOnClickListener { startActivity(Intent(this@MainActivity, CalendarActivity::class.java)) }
            },
        )
        column.addView(
            Button(this).apply {
                text = "Completed books"
                setOnClickListener { startActivity(Intent(this@MainActivity, CompletedActivity::class.java)) }
            },
        )
        column.addView(
            Button(this).apply {
                text = "Make screensavers from the pictures in TTinbox"
                setOnClickListener { runInbox() }
            },
        )
        column.addView(
            Button(this).apply {
                text = "Save folders and refresh"
                setOnClickListener {
                    settings.koreaderDir = koreaderField.text.toString()
                    settings.booksDir = booksField.text.toString()
                    settings.fabDir = fabField.text.toString()
                    saveFolders()
                    refresh()
                }
            },
        )
        column.addView(
            Button(this).apply {
                text = "Refresh now"
                setOnClickListener { refresh() }
            },
        )

        list = label("")
        column.addView(list)

        setContentView(ScrollView(this).apply { addView(column) })
    }

    override fun onResume() {
        super.onResume()
        updateAccessUi()
        if (Access.hasAllFiles(this)) refresh() else showList(emptyList())
    }

    private fun updateAccessUi() {
        val ok = Access.hasAllFiles(this)
        allowButton.visibility = if (ok) View.GONE else View.VISIBLE
        if (!ok) status.text = "Tale Tally needs access to all files, to read KOReader's and Fabularium's folders."
    }

    private fun askForAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            try {
                startActivity(intent)
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            requestPermissions(
                arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE),
                1,
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        updateAccessUi()
        if (Access.hasAllFiles(this)) refresh()
    }

    /** The real screen in pixels, upright (short side = width). */
    private fun screenPixels(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
        val (a, b) = if (Build.VERSION.SDK_INT >= 30) {
            val r = wm.maximumWindowMetrics.bounds
            r.width() to r.height()
        } else {
            val m = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
        return minOf(a, b) to maxOf(a, b)
    }

    /** [screensavers] false = the e-ink covers, true = the screensavers. */
    /** Keeps what is typed in the folder boxes, so a button pressed before "Save folders" uses the new folders. */
    private fun saveFolders() {
        val settings = TaleSettings(applicationContext)
        settings.koreaderDir = koreaderField.text.toString()
        settings.booksDir = booksField.text.toString()
        settings.fabDir = fabField.text.toString()
        settings.screensaverDir = ssField.text.toString()
        settings.currentBookDir = currentDirField.text.toString()
        settings.currentBookName = currentNameField.text.toString()
    }

    private fun runCovers(screensavers: Boolean) {
        val ctx: Context = applicationContext
        saveFolders()
        val (w, h) = screenPixels()
        val where = TaleSettings(ctx).screensaverOutDir().path
        status.text = if (screensavers) "Making screensavers (${w}x$h) in $where ..." else "Making e-ink covers..."
        Thread {
            val progress = Covers.Progress { done, total ->
                runOnUiThread { status.text = (if (screensavers) "Screensavers" else "E-ink covers") + ": $done of $total" + (if (screensavers) "\nin $where" else "") }
            }
            val result = try {
                if (screensavers) Covers.makeScreensavers(ctx, w, h, progress) else Covers.makeEinkCovers(ctx, progress)
            } catch (e: RuntimeException) {
                null
            }
            val message = if (result == null) "That did not finish." else (if (screensavers) "Screensavers: " else "E-ink covers: ") + result + (if (screensavers) "\nin $where" else "")
            runOnUiThread { status.text = message }
            if (!screensavers) WidgetUpdater.updateAll(ctx, false)
        }.start()
    }

    /** Pictures in TTinbox (sent from KOReader with "To Tale Tally", or dropped in by you) become screensavers. */
    private fun runInbox() {
        val ctx: Context = applicationContext
        saveFolders()
        val (w, h) = screenPixels()
        val where = TaleSettings(ctx).screensaverOutDir().path
        status.text = "Converting the pictures in ${Covers.inboxDir(ctx).path} ..."
        Thread {
            val result = try { Covers.convertInbox(ctx, w, h) } catch (e: RuntimeException) { null }
            val message = if (result == null) "That did not finish." else
                (if (result.made + result.failed == 0) "Nothing in ${Covers.inboxDir(ctx).path}." else "Pictures from TTinbox: made ${result.made}, failed ${result.failed}\nin $where")
            runOnUiThread { status.text = message }
        }.start()
    }

    private fun refresh() {
        status.text = "Reading KOReader and Fabularium..."
        val ctx: Context = applicationContext
        Thread {
            var text: String
            var items: List<Item> = emptyList()
            val store = Store.open(ctx)
            if (store == null) {
                text = Store.lastError ?: "Could not open the database."
            } else {
                try {
                    store.use { s ->
                        val report = Importer(ctx).run(s)
                        items = s.allItems()
                        text = "Found ${report.books} books and ${report.games} games."
                        if (report.notes.isNotEmpty()) text += "\n" + report.notes.joinToString("\n")
                    }
                } catch (e: RuntimeException) {
                    text = "Refresh failed: ${e.message}"
                }
            }
            val shown = items
            val message = text
            runOnUiThread {
                status.text = message
                showList(shown)
            }
            WidgetUpdater.updateAll(ctx, false)
            if (TaleSettings(ctx).autoScreensavers && Access.hasAllFiles(ctx)) {
                val (w, h) = screenPixels()
                try {
                    val made = Covers.makeScreensavers(ctx, w, h).made + Covers.convertInbox(ctx, w, h).made
                    if (made > 0) runOnUiThread { status.text = message + "\nMade $made new screensavers." }
                } catch (e: RuntimeException) {
                    // screensavers are optional: a failure here must not break the refresh
                }
            }
        }.start()
    }

    private fun showList(items: List<Item>) {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val sb = StringBuilder()
        for (item in items) {
            sb.append(if (item.isGame) "[game] " else "[book] ").append(item.displayTitle)
            item.author?.let { sb.append(" - ").append(it) }
            sb.append('\n')
            val bits = ArrayList<String>()
            if (item.totalSeconds > 0) bits.add(Rules.duration(item.totalSeconds))
            item.progress?.let { bits.add("${Math.round(it * 100)}%") }
            item.leftSeconds?.let { bits.add("left " + Rules.duration(it)) }
            item.status?.let { bits.add(it) }
            if (item.lastOpen > 0) bits.add("last " + fmt.format(Date(item.lastOpen * 1000)))
            sb.append("    ").append(bits.joinToString(" | ")).append("\n\n")
        }
        list.text = sb.toString()
    }
}
