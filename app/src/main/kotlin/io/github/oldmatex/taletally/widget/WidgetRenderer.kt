package io.github.oldmatex.taletally.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import io.github.oldmatex.taletally.cover.CoverProvider
import io.github.oldmatex.taletally.logic.Item
import io.github.oldmatex.taletally.logic.Rules

/**
 * Draws a widget as one pure black-and-white picture, so e-ink gets crisp text and the layout can drop lines
 * when space is short (the time row and rank go first; the score and progress stay).
 * Sizes: title 30sp (28sp when it wraps), headline 6sp smaller than the title, author 20sp italic,
 * rank / score / progress 16sp, time labels 13sp. All text is black.
 */
object WidgetRenderer {

    private enum class RowKind { RANK, SCORE, TIME, PROGRESS }

    private class Row(val kind: RowKind, val height: Float)

    fun render(ctx: Context, item: Item?, w: Int, h: Int, message: String? = null): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val dm = ctx.resources.displayMetrics
        fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, dm)
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm)

        fun paint(sizeSp: Float, bold: Boolean = false, italic: Boolean = false): TextPaint {
            val style = (if (bold) Typeface.BOLD else 0) or (if (italic) Typeface.ITALIC else 0)
            return TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = sp(sizeSp)
                typeface = Typeface.create(Typeface.SANS_SERIF, style)
            }
        }

        fun layout(text: String, p: TextPaint, width: Int, maxLines: Int): StaticLayout =
            StaticLayout.Builder.obtain(text, 0, text.length, p, width)
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setIncludePad(false)
                .build()

        fun wraps(text: String, p: TextPaint, width: Int): Boolean =
            StaticLayout.Builder.obtain(text, 0, text.length, p, width).setIncludePad(false).build().lineCount > 1

        fun lineHeight(p: TextPaint): Float = p.fontMetrics.let { it.descent - it.ascent }

        val pad = dp(10f)
        val gap = dp(10f)

        if (item == null) {
            val p = paint(18f)
            val width = (w - 2 * pad).toInt().coerceAtLeast(10)
            val l = layout(message ?: "Tale Tally", p, width, 6)
            canvas.save()
            canvas.translate(pad, (h - l.height) / 2f)
            l.draw(canvas)
            canvas.restore()
            return bmp
        }

        val boxL = pad
        val boxT = pad
        val boxR = w - pad
        val boxB = h - pad
        val boxH = boxB - boxT

        // Cover on the left: a fixed width that never depends on the text.
        val coverW = minOf(boxH * 2f / 3f, (boxR - boxL) * 0.42f).toInt().coerceAtLeast(1)
        val coverBoxH = (coverW * 1.5f).toInt().coerceAtMost(boxH.toInt()).coerceAtLeast(1)
        val cover = CoverProvider.get(ctx, item, coverW, coverBoxH)
        if (cover != null) {
            canvas.drawBitmap(cover, boxL, boxT, null)
        } else {
            val stroke = Paint().apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = dp(1.5f) }
            canvas.drawRect(boxL, boxT, boxL + coverW, boxT + coverBoxH, stroke)
            val p = paint(13f)
            val l = layout("No cover", p, (coverW - dp(8f)).toInt().coerceAtLeast(1), 2)
            canvas.save()
            canvas.translate(boxL + dp(4f), boxT + (coverBoxH - l.height) / 2f)
            l.draw(canvas)
            canvas.restore()
        }

        val textL = boxL + coverW + gap
        val textW = (boxR - textL).toInt().coerceAtLeast(10)
        var y = boxT

        fun drawLayout(l: StaticLayout) {
            canvas.save()
            canvas.translate(textL, y)
            l.draw(canvas)
            canvas.restore()
            y += l.height
        }

        // Title (30sp, or 28sp when it wraps), headline (6sp smaller), author (20sp italic).
        val title = item.displayTitle
        val bigWraps = wraps(title, paint(30f, bold = true), textW)
        val titleSp = if (bigWraps) 28f else 30f
        drawLayout(layout(title, paint(titleSp, bold = true), textW, 2))
        item.headlineText?.let {
            y += dp(2f)
            drawLayout(layout(it, paint(titleSp - 6f), textW, 2))
        }
        item.author?.trim()?.takeIf { it.isNotEmpty() }?.let {
            y += dp(2f)
            drawLayout(layout(it, paint(20f, italic = true), textW, 1))
        }

        // Info block. Rows in order: rank, score, time, progress.
        val p16 = paint(16f)
        val p13 = paint(13f)
        val rank = item.rank?.trim()?.takeIf { it.isNotEmpty() }
        val scoreText = item.score?.let { if (item.maxScore != null) "Score: $it/${item.maxScore}" else "Score: $it" }
        val timeLeft = if (item.totalSeconds > 0) (if (item.isBook) "Read " else "Played ") + Rules.duration(item.totalSeconds) else null
        val timeRight = item.leftSeconds?.let { "Left " + Rules.duration(it) }
        val progress = item.progress
        val barH = dp(12f)

        val rowGap = dp(4f)
        val rows = ArrayList<Row>()
        if (rank != null) rows.add(Row(RowKind.RANK, lineHeight(p16)))
        if (scoreText != null) rows.add(Row(RowKind.SCORE, lineHeight(p16)))
        if (timeLeft != null) rows.add(Row(RowKind.TIME, lineHeight(p13)))
        if (progress != null) rows.add(Row(RowKind.PROGRESS, maxOf(barH, lineHeight(p16))))

        val full = rows
        val reduced = rows.filter { it.kind == RowKind.SCORE || it.kind == RowKind.PROGRESS }
        val minimal = rows.filter { it.kind == RowKind.PROGRESS }
        val infoTop = y + dp(8f)
        val available = boxB - infoTop

        fun need(list: List<Row>): Float = list.sumOf { it.height.toDouble() }.toFloat() + rowGap * (list.size - 1).coerceAtLeast(0)
        val chosen = listOf(full, reduced, minimal).firstOrNull { need(it) <= available } ?: emptyList()

        var ry = infoTop
        for (row in chosen) {
            when (row.kind) {
                RowKind.RANK -> {
                    val t = TextUtils.ellipsize(rank ?: "", p16, textW.toFloat(), TextUtils.TruncateAt.END).toString()
                    canvas.drawText(t, textL, ry - p16.fontMetrics.ascent, p16)
                }
                RowKind.SCORE -> canvas.drawText(scoreText ?: "", textL, ry - p16.fontMetrics.ascent, p16)
                RowKind.TIME -> {
                    val base = ry - p13.fontMetrics.ascent
                    canvas.drawText(timeLeft ?: "", textL, base, p13)
                    if (timeRight != null) {
                        val rw = p13.measureText(timeRight)
                        if (p13.measureText(timeLeft ?: "") + gap + rw <= textW) {
                            canvas.drawText(timeRight, textL + textW - rw, base, p13)
                        }
                    }
                }
                RowKind.PROGRESS -> {
                    val pct = "${Math.round((progress ?: 0.0) * 100)}%"
                    val labelW = p16.measureText("100%")
                    val barW = textW - labelW - gap
                    val barTop = ry + (row.height - barH) / 2f
                    val outline = Paint().apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = dp(1.5f) }
                    val fill = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
                    canvas.drawRect(textL, barTop, textL + barW, barTop + barH, outline)
                    val filled = (barW * (progress ?: 0.0).coerceIn(0.0, 1.0)).toFloat()
                    if (filled > 0f) canvas.drawRect(textL, barTop, textL + filled, barTop + barH, fill)
                    canvas.drawText(pct, textL + textW - p16.measureText(pct), ry + (row.height - lineHeight(p16)) / 2f - p16.fontMetrics.ascent, p16)
                }
            }
            ry += row.height + rowGap
        }
        return bmp
    }
}
