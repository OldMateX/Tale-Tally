package io.github.oldmatex.taletally.logic

/** What a piece of text measured to: how many lines it took and how tall it was, in dp. */
data class Measured(val lines: Int, val heightDp: Float)

/** Measures text with the real fonts. The Android side implements it; tests use a fake. */
interface TextMeasurer {
    fun measure(text: String, sizeSp: Float, bold: Boolean, italic: Boolean, widthDp: Float, maxLines: Int): Measured
}

/** What the widget wants to show. A null text means that row does not exist. */
data class FitInput(
    val title: String,
    val headline: String?,
    val author: String?,
    val timeRead: String?,
    val timeLeft: String?,
    val hasRankScore: Boolean,
    val hasProgress: Boolean,
)

/** The text sizes (sp) and which optional parts to show. [fits] is false when even the smallest size was too big. */
data class FitPlan(
    val k: Float,
    val titleSp: Float,
    val headlineSp: Float,
    val authorSp: Float,
    val bodySp: Float,
    val timeValueSp: Float,
    val timeLabelSp: Float,
    val shortLabels: Boolean,
    val showHeadline: Boolean,
    val showTime: Boolean,
    val bottomGapDp: Float,
    val fits: Boolean,
)

/**
 * Chooses the text sizes for a widget from its size, like Front Book does: one scale factor k (1.0 down to 0.6),
 * fixed sizes from it, and the optional time row shown only when there is room left. Plain Kotlin so it can be
 * tested on a PC.
 */
object Fit {
    const val TITLE_SP = 30f
    const val TITLE_TWO_LINES_SP = 28f
    const val HEADLINE_LESS_SP = 8f
    const val AUTHOR_SP = 24f
    const val BODY_SP = 16f
    const val TIME_LABEL_SP = 13f
    const val TIME_VALUE_MIN_SP = 11f
    const val TIME_VALUE_TO_LABEL_DP = 4f
    const val MIN_K = 0.6f

    const val TITLE_TO_HEADLINE_DP = 4f
    const val TO_AUTHOR_DP = 3f
    const val BOTTOM_GAP_DP = 12f
    const val BOTTOM_GAP_TIGHT_DP = 6f
    const val TIME_TO_NEXT_DP = 8f
    const val ROW_GAP_DP = 4f
    const val BAR_DP = 12f

    /** Width and height (dp) of the text column for a widget of the given size (dp). Matches widget_front.xml. */
    fun textColumn(widthDp: Float, heightDp: Float): Pair<Float, Float> =
        Pair(((widthDp - 30f) * 0.6f).coerceAtLeast(40f), (heightDp - 20f).coerceAtLeast(40f))

    fun plan(c: FitInput, colW: Float, colH: Float, m: TextMeasurer): FitPlan {
        val steps = 9 // 1.00, 0.95 ... 0.60
        for (withHeadline in listOf(true, false)) {
            if (!withHeadline && c.headline == null) break
            for (i in 0 until steps) {
                val k = 1f - 0.05f * i
                for (tight in listOf(false, true)) {
                    attempt(c, colW, colH, m, k, tight, withHeadline)?.let { return it }
                }
            }
        }
        // Nothing fits: use the smallest size and say so.
        return build(c, colW, colH, m, MIN_K, true, false).copy(fits = false, showTime = false)
    }

    private fun attempt(c: FitInput, colW: Float, colH: Float, m: TextMeasurer, k: Float, tight: Boolean, withHeadline: Boolean): FitPlan? {
        val p = build(c, colW, colH, m, k, tight, withHeadline)
        return if (p.fits) p else null
    }

    private fun sp(v: Float, k: Float): Float = Math.round(v * k).toFloat().coerceAtLeast(8f)

    private fun build(c: FitInput, colW: Float, colH: Float, m: TextMeasurer, k: Float, tight: Boolean, withHeadline: Boolean): FitPlan {
        val big = sp(TITLE_SP, k)
        val titleSp = if (m.measure(c.title, big, true, false, colW, 2).lines > 1) sp(TITLE_TWO_LINES_SP, k) else big
        val headlineSp = (titleSp - Math.round(HEADLINE_LESS_SP * k)).coerceAtLeast(8f)
        val authorSp = sp(AUTHOR_SP, k)
        val bodySp = sp(BODY_SP, k)
        val labelSp = sp(TIME_LABEL_SP, k)

        // Time row: two equal columns. Values keep the body size unless one would not fit in its half; labels
        // become "Read" and "Left" when "Time read" or "Time left" would not fit.
        val half = colW / 2f
        var valueSp = bodySp
        while (valueSp > TIME_VALUE_MIN_SP && listOfNotNull(c.timeRead, c.timeLeft).any { m.measure(it, valueSp, false, false, half, 2).lines > 1 }) valueSp -= 1f
        val shortLabels = m.measure("Time read", labelSp, false, false, half, 2).lines > 1 ||
            m.measure("Time left", labelSp, false, false, half, 2).lines > 1

        var top = m.measure(c.title, titleSp, true, false, colW, 2).heightDp
        val headline = if (withHeadline) c.headline else null
        if (headline != null) top += TITLE_TO_HEADLINE_DP + m.measure(headline, headlineSp, false, false, colW, 2).heightDp
        if (c.author != null) top += TO_AUTHOR_DP + m.measure(c.author, authorSp, false, true, colW, 1).heightDp

        val bodyLine = m.measure("Ag", bodySp, false, false, colW, 1).heightDp
        var bottom = 0f
        if (c.hasRankScore) bottom += bodyLine
        if (c.hasProgress) bottom += (if (c.hasRankScore) ROW_GAP_DP else 0f) + maxOf(BAR_DP, bodyLine)

        val gap = if (tight) BOTTOM_GAP_TIGHT_DP else BOTTOM_GAP_DP
        val required = top + (if (bottom > 0f) gap else 0f) + bottom
        val fits = required <= colH

        var showTime = false
        if (fits && c.timeRead != null) {
            val timeH = m.measure("Ag", valueSp, false, false, colW, 1).heightDp + TIME_VALUE_TO_LABEL_DP +
                m.measure("Ag", labelSp, false, false, colW, 1).heightDp
            val extra = timeH + (if (bottom > 0f) TIME_TO_NEXT_DP else gap)
            showTime = required + extra <= colH
        }
        return FitPlan(k, titleSp, headlineSp, authorSp, bodySp, valueSp, labelSp, shortLabels, withHeadline && c.headline != null, showTime, gap, fits)
    }
}
