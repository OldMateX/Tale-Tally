package io.github.oldmatex.taletally.widget

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import io.github.oldmatex.taletally.logic.Measured
import io.github.oldmatex.taletally.logic.TextMeasurer

/** Measures text with the same fonts, density and font scale the widget's views will use. */
class AndroidMeasurer(ctx: Context) : TextMeasurer {
    private val dm = ctx.resources.displayMetrics

    override fun measure(text: String, sizeSp: Float, bold: Boolean, italic: Boolean, widthDp: Float, maxLines: Int): Measured {
        val style = (if (bold) Typeface.BOLD else 0) or (if (italic) Typeface.ITALIC else 0)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp, dm)
            typeface = Typeface.create(Typeface.DEFAULT, style)
        }
        val widthPx = (widthDp * dm.density).toInt().coerceAtLeast(1)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()
        // A small safety margin so a slightly different font never overflows the column.
        return Measured(layout.lineCount, layout.height / dm.density * 1.04f)
    }
}
