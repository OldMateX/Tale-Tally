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
            Button(this).apply {
                text = "Save folders and refresh"
                setOnClickListener {
                    settings.koreaderDir = koreaderField.text.toString()
                    settings.booksDir = booksField.text.toString()
                    settings.fabDir = fabField.text.toString()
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
