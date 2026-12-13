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

/** The text sizes (sp) and which optional parts to show. [fits] is false when even the last resort did not fit. */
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
    val headlineLines: Int,
    val showTime: Boolean,
    val bottomGapDp: Float,
    val fits: Boolean,
)

/**
 * Chooses text sizes and which rows to show for a widget of a given size.
 *
 * Starting sizes (scale 1.0): title 32sp, or 28sp when it needs a second line (the whole title drops, both lines);
 * headline 8sp below the final title size; author 24sp; rank, score and time values 16sp; time labels 12sp. One
 * scale factor k lowers every size together when the widget is too small (1.0 down to 0.6).
 *
 * The time rows are optional: they show only when everything else fits and there is room left, so when height is
 * short they go first, and only then does k come down. If it still does not fit at k = 0.6, the headline's second
 * line goes (ending its first line with "..."), then the headline altogether, then whatever is left gets clipped.
 * Plain Kotlin so it can be tested on a PC.
 */
object Fit {
    const val TITLE_SP = 32f
    const val TITLE_TWO_LINES_SP = 28f
    const val HEADLINE_LESS_SP = 8f
    const val AUTHOR_SP = 24f
    const val BODY_SP = 16f
    const val TIME_VALUE_SP = 16f
    const val TIME_LABEL_SP = 12f
    const val TIME_VALUE_MIN_SP = 11f
    const val MIN_SP = 8f
    const val MIN_K = 0.6f

    const val TITLE_TO_HEADLINE_DP = 4f
    const val TO_AUTHOR_DP = 3f
    const val BOTTOM_GAP_DP = 12f
    const val BOTTOM_GAP_TIGHT_DP = 6f
    const val TIME_TO_NEXT_DP = 8f
    const val TIME_VALUE_TO_LABEL_DP = 4f
    const val ROW_GAP_DP = 4f
    const val BAR_DP = 12f

    /** Width and height (dp) of the text column for a widget of the given size (dp). Matches widget_front.xml. */
    fun textColumn(widthDp: Float, heightDp: Float): Pair<Float, Float> =
        Pair(((widthDp - 30f) * 0.6f).coerceAtLeast(40f), (heightDp - 20f).coerceAtLeast(40f))

    private fun sp(v: Float, k: Float): Float = Math.round(v * k).toFloat().coerceAtLeast(MIN_SP)

    fun plan(c: FitInput, colW: Float, colH: Float, m: TextMeasurer): FitPlan {
        val steps = 9 // 1.00, 0.95 ... 0.60
        // First choice: keep the time row and shrink everything else's size until it fits (time read / left matter most).
        if (c.timeRead != null) {
            for (i in 0 until steps) {
                val k = 1f - 0.05f * i
                for (gap in listOf(BOTTOM_GAP_DP, BOTTOM_GAP_TIGHT_DP)) {
                    build(c, colW, colH, m, k, gap, c.headline != null, 2, mustShowTime = true)?.let { return it }
                }
            }
            // Still no room at the smallest size: give up the headline's second line, then the headline, before the times.
            if (c.headline != null) build(c, colW, colH, m, MIN_K, BOTTOM_GAP_TIGHT_DP, true, 1, mustShowTime = true)?.let { return it }
            build(c, colW, colH, m, MIN_K, BOTTOM_GAP_TIGHT_DP, false, 1, mustShowTime = true)?.let { return it }
        }
        // Times cannot fit at all: the old order, times only when there is room left over.
        for (i in 0 until steps) {
            val k = 1f - 0.05f * i
            for (gap in listOf(BOTTOM_GAP_DP, BOTTOM_GAP_TIGHT_DP)) {
                build(c, colW, colH, m, k, gap, c.headline != null, 2)?.let { return it }
            }
        }
        // Last resort at the smallest size: the headline's second line, then the headline.
        val gap = BOTTOM_GAP_TIGHT_DP
        if (c.headline != null) build(c, colW, colH, m, MIN_K, gap, true, 1)?.let { return it }
        build(c, colW, colH, m, MIN_K, gap, false, 1)?.let { return it }
        // Still too big: show it at the smallest size and let it clip.
        return build(c, colW, colH, m, MIN_K, gap, false, 1, force = true)!!
    }

    private fun build(
        c: FitInput, colW: Float, colH: Float, m: TextMeasurer, k: Float, gap: Float,
        withHeadline: Boolean, headlineLines: Int, force: Boolean = false, mustShowTime: Boolean = false,
    ): FitPlan? {
        val big = sp(TITLE_SP, k)
        val titleSp = if (m.measure(c.title, big, true, false, colW, 2).lines > 1) sp(TITLE_TWO_LINES_SP, k) else big
        val headlineSp = (titleSp - Math.round(HEADLINE_LESS_SP * k)).coerceAtLeast(MIN_SP)
        val authorSp = sp(AUTHOR_SP, k)
        val bodySp = sp(BODY_SP, k)
        val labelSp = sp(TIME_LABEL_SP, k)

        // Time row: two equal columns. Values keep their size unless one would not fit in its half; labels become
        // "Read" and "Left" when "Time read" or "Time left" would not fit.
        val half = colW / 2f
        var valueSp = sp(TIME_VALUE_SP, k)
        val valueMin = minOf(TIME_VALUE_MIN_SP, valueSp)
        while (valueSp > valueMin && listOfNotNull(c.timeRead, c.timeLeft).any { m.measure(it, valueSp, false, false, half, 2).lines > 1 }) valueSp -= 1f
        val shortLabels = m.measure("Time read", labelSp, false, false, half, 2).lines > 1 ||
            m.measure("Time left", labelSp, false, false, half, 2).lines > 1

        var top = m.measure(c.title, titleSp, true, false, colW, 2).heightDp
        if (withHeadline && c.headline != null) top += TITLE_TO_HEADLINE_DP + m.measure(c.headline, headlineSp, false, false, colW, headlineLines).heightDp
        if (c.author != null) top += TO_AUTHOR_DP + m.measure(c.author, authorSp, false, true, colW, 1).heightDp

        val bodyLine = m.measure("Ag", bodySp, false, false, colW, 1).heightDp
        var bottom = 0f
        if (c.hasRankScore) bottom += bodyLine
        if (c.hasProgress) bottom += (if (c.hasRankScore) ROW_GAP_DP else 0f) + maxOf(BAR_DP, bodyLine)

        val required = top + (if (bottom > 0f) gap else 0f) + bottom
        val timeH = if (c.timeRead != null) {
            m.measure("Ag", valueSp, false, false, colW, 1).heightDp + TIME_VALUE_TO_LABEL_DP +
                m.measure("Ag", labelSp, false, false, colW, 1).heightDp
        } else 0f
        // Space the time row needs: its own height plus the gap that separates it from what follows (or from the top block).
        val timeNeed = timeH + (if (bottom > 0f) TIME_TO_NEXT_DP else gap)

        if (mustShowTime) {
            if (c.timeRead == null || required + timeNeed > colH) return null
            return FitPlan(k, titleSp, headlineSp, authorSp, bodySp, valueSp, labelSp, shortLabels,
                withHeadline && c.headline != null, headlineLines, true, gap, true)
        }
        if (required > colH && !force) return null

        var showTime = false
        if (required <= colH && c.timeRead != null) showTime = required + timeNeed <= colH
        return FitPlan(k, titleSp, headlineSp, authorSp, bodySp, valueSp, labelSp, shortLabels,
            withHeadline && c.headline != null, headlineLines, showTime, gap, required <= colH)
    }
}
