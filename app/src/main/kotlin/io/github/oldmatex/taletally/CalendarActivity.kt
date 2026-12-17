package io.github.oldmatex.taletally

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.oldmatex.taletally.cover.CoverProvider
import io.github.oldmatex.taletally.data.Settings
import io.github.oldmatex.taletally.data.Store
import io.github.oldmatex.taletally.logic.Item
import io.github.oldmatex.taletally.logic.Stats
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * The reading calendar, one month at a time. Each day is a square with a bar along the bottom: black for the
 * time read (up to the goal) on light grey. A day a book was finished shows that book's cover instead.
 */
class CalendarActivity : Activity() {
    private var month: YearMonth = YearMonth.now()
    private lateinit var body: LinearLayout
    private lateinit var title: TextView
    private lateinit var bar: LinearLayout
    private lateinit var prev: Button
    private lateinit var next: Button
    private val zone = ZoneId.systemDefault()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** White, square-cornered button with a black outline as thick as the grid lines. */
    private fun box(b: Button): Button {
        b.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.WHITE); setStroke(LINE, Color.BLACK); cornerRadius = 0f
        }
        b.setTextColor(Color.BLACK)
        return b
    }

    private companion object {
        /** Width of every outline, in pixels (three times the first version's 1px). */
        const val LINE = 3
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE); setPadding(dp(8), dp(8), dp(8), dp(8)) }
        title = TextView(this).apply { textSize = 20f; setTextColor(Color.BLACK); typeface = Typeface.DEFAULT_BOLD; setPadding(0, 0, 0, dp(6)) }
        root.addView(title)
        // The arrows sit exactly over the first and last day columns; the sizes are set once the grid width is known.
        prev = box(Button(this)).apply { text = "<"; setOnClickListener { month = month.minusMonths(1); draw() } }
        next = box(Button(this)).apply { text = ">"; setOnClickListener { month = month.plusMonths(1); draw() } }
        bar = LinearLayout(this)
        bar.addView(prev, LinearLayout.LayoutParams(0, -2))
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1))
        bar.addView(next, LinearLayout.LayoutParams(0, -2))
        // Its bottom outline lies on the grid's top line, so the two make one line.
        root.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = -LINE })
        // Black behind the grid: 1px lines show through around the outside and between the days.
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK); setPadding(LINE, LINE, 0, 0) }
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        draw()
    }

    /** First arrow over column 1, last arrow over column 7: same width and edges as those days, lines included. */
    private fun alignArrows() {
        val slot = (body.width - LINE) / 7f
        val end = (slot + LINE).toInt()
        (prev.layoutParams as LinearLayout.LayoutParams).width = end
        (next.layoutParams as LinearLayout.LayoutParams).width = end
        (bar.getChildAt(1).layoutParams as LinearLayout.LayoutParams).width = body.width - 2 * end
        bar.requestLayout()
    }

    private fun draw() {
        val s = Settings(applicationContext)
        val first = DayOfWeek.of(s.weekStart)
        val goal = s.goalMinutes * 60L
        val start = month.atDay(1)
        val end = month.atEndOfMonth()
        var totals: Map<String, Long> = emptyMap()
        val finishedBy = HashMap<String, Item>()
        Store.open(applicationContext)?.use { st ->
            totals = st.dayTotals(start.toString(), end.toString())
            for (it in st.allItems()) {
                val f = it.finishedAt ?: continue
                val key = io.github.oldmatex.taletally.logic.Rules.dayKey(f, zone)
                if (finishedBy[key] == null) finishedBy[key] = it
            }
        }
        title.text = month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + month.year +
            " - Goal " + Stats.goalText(s.goalMinutes) + " / day"
        body.post { alignArrows() }
        body.removeAllViews()
        val head = LinearLayout(this)
        for (l in Stats.letters(first)) {
            head.addView(TextView(this).apply { text = l; gravity = Gravity.CENTER; setTextColor(Color.BLACK); setBackgroundColor(Color.WHITE); textSize = 14f }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, 0, LINE, LINE) })
        }
        body.addView(head)
        val rows = Stats.rowsOfMonth(start, first)
        val gridStart = Stats.weekStartOf(start, first)
        val today = LocalDate.now(zone)
        for (r in 0 until rows) {
            val row = LinearLayout(this)
            for (c in 0 until 7) {
                val d = gridStart.plusDays((r * 7 + c).toLong())
                val cell = FrameLayout(this)
                cell.setBackgroundColor(Color.WHITE)
                val lp = LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(0, 0, LINE, LINE) }
                if (d.month == month.month && d.year == month.year) {
                    fill(cell, d, d.isAfter(today), totals[d.toString()] ?: 0L, goal, finishedBy[d.toString()])
                }
                row.addView(cell, lp)
            }
            body.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        }
    }

    private fun fill(cell: FrameLayout, d: LocalDate, future: Boolean, seconds: Long, goal: Long, book: Item?) {
        cell.setBackgroundColor(Color.WHITE)
        cell.post {
            val w = cell.width
            val h = cell.height
            if (book != null && w > 16 && h > 16) {
                val bmp: Bitmap? = CoverProvider.get(applicationContext, book, w, h)
                if (bmp != null) {
                    cell.addView(ImageView(this).apply { setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP }, FrameLayout.LayoutParams(-1, -1))
                }
            }
            cell.addView(TextView(this).apply {
                text = d.dayOfMonth.toString(); textSize = 16f; setTextColor(Color.BLACK); setBackgroundColor(Color.WHITE); setPadding(dp(3), 0, dp(3), 0)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
            if (!future) {
                val frac = Stats.fraction(seconds, goal)
                val barH = dp(8)
                val track = FrameLayout(this).apply { setBackgroundColor(Color.rgb(0xBB, 0xBB, 0xBB)) }
                track.addView(View(this).apply { setBackgroundColor(Color.BLACK) }, FrameLayout.LayoutParams((w * frac).toInt(), -1))
                cell.addView(track, FrameLayout.LayoutParams(-1, barH, Gravity.BOTTOM))
            }
        }
    }
}
