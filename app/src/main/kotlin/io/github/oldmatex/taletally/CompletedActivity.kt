package io.github.oldmatex.taletally

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.oldmatex.taletally.cover.CoverProvider
import io.github.oldmatex.taletally.data.Store
import io.github.oldmatex.taletally.logic.Item
import io.github.oldmatex.taletally.logic.Stats
import java.time.Instant
import java.time.ZoneId

/** Books and games you have finished, newest first, for a range you pick with the button on top. */
class CompletedActivity : Activity() {
    private val ranges = listOf(
        Triple("all", "All time", 0),
        Triple("week", "Last week", 0),
        Triple("fortnight", "Last fortnight", 0),
        Triple("month", "Last month", 0),
        Triple("weeks", "Last 6 weeks", 6),
        Triple("weeks", "Last 12 weeks", 12),
        Triple("year", "Last year", 0),
    )
    private var pick = 0
    private lateinit var button: Button
    private lateinit var list: LinearLayout
    private lateinit var count: TextView
    private val zone = ZoneId.systemDefault()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE); setPadding(dp(12), dp(12), dp(12), dp(12)) }
        button = Button(this).apply { setOnClickListener { pick = (pick + 1) % ranges.size; draw() } }
        col.addView(button)
        count = TextView(this).apply { textSize = 14f; setTextColor(Color.BLACK) }
        col.addView(count)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list)
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.WHITE); addView(col) })
    }

    override fun onResume() {
        super.onResume()
        draw()
    }

    private fun draw() {
        val (range, name, weeks) = ranges[pick]
        button.text = "$name  (tap to change)"
        var items: List<Item> = emptyList()
        Store.open(applicationContext)?.use { s ->
            items = Stats.completed(s.allItems(), range, weeks, System.currentTimeMillis() / 1000, zone)
        }
        count.text = "${items.size} finished"
        list.removeAllViews()
        for (it in items) {
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
            val bmp = CoverProvider.get(applicationContext, it, dp(60), dp(90))
            row.addView(ImageView(this).apply { if (bmp != null) setImageBitmap(bmp) }, LinearLayout.LayoutParams(dp(60), dp(90)))
            val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
            text.addView(TextView(this).apply { this.text = it.displayTitle; textSize = 18f; setTextColor(Color.BLACK); typeface = Typeface.DEFAULT_BOLD })
            if (!it.author.isNullOrBlank()) text.addView(TextView(this).apply { this.text = it.author; textSize = 15f; setTextColor(Color.BLACK) })
            val day = Instant.ofEpochSecond(it.finishedAt!!).atZone(zone).toLocalDate()
            text.addView(TextView(this).apply { this.text = (if (it.isGame) "Game, finished " else "Finished ") + day; textSize = 14f; setTextColor(Color.DKGRAY) })
            row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            list.addView(row)
        }
    }
}
