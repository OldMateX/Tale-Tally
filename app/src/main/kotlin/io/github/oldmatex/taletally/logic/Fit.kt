package io.github.oldmatex.taletally.logic

// ─────────────────────────────────────────────────────────────────────────────
// Data types
// ─────────────────────────────────────────────────────────────────────────────

/**
 * The result of measuring a piece of text at a given size and width.
 *
 * @property lines    How many lines the text wrapped to (1 = single line, 2 = wrapped, etc.)
 * @property heightDp Total rendered height of the text block, in density-independent pixels.
 */
data class Measured(val lines: Int, val heightDp: Float)

/**
 * Abstraction over text measurement so the fitting algorithm is platform-independent.
 *
 * - On Android: implemented with [android.text.StaticLayout] or [android.text.TextPaint]
 *   to measure with the real fonts the widget will use.
 * - In unit tests: a fake that returns predictable values (e.g. 1 line, fixed height).
 */
interface TextMeasurer {
    /**
     * Measure [text] rendered at [sizeSp] with the given [bold]/[italic] flags,
     * constrained to [widthDp] wide and at most [maxLines] lines.
     *
     * @return the number of lines used and the total height in dp.
     */
    fun measure(text: String, sizeSp: Float, bold: Boolean, italic: Boolean, widthDp: Float, maxLines: Int): Measured
}

/**
 * Describes what content the widget wants to display.
 *
 * A `null` value means that row does not exist (e.g. no headline, no time left).
 *
 * @property title        Always shown — the book/game title.
 * @property headline     Optional subtitle or description line.
 * @property author       Optional author name.
 * @property timeRead     Optional elapsed reading time value (e.g. "3h 20m").
 * @property timeLeft     Optional remaining time value (e.g. "1h 05m").
 * @property hasRankScore Whether a rank/score row should be shown in the bottom block.
 * @property hasProgress  Whether a progress bar should be shown in the bottom block.
 */
data class FitInput(
    val title: String,
    val headline: String?,
    val author: String?,
    val timeRead: String?,
    val timeLeft: String?,
    val hasRankScore: Boolean,
    val hasProgress: Boolean,
)

/**
 * The output of the fitting algorithm: the chosen font sizes and which rows to show.
 *
 * @property k              The scale factor actually used (1.0 = full size, 0.6 = smallest).
 * @property titleSp        Final title font size in sp.
 * @property headlineSp     Final headline font size in sp.
 * @property authorSp       Final author font size in sp.
 * @property bodySp         Font size for rank/score text and progress label.
 * @property timeValueSp    Font size for the time numbers ("3h 20m").
 * @property timeLabelSp    Font size for the time labels ("Time read" / "Read").
 * @property shortLabels    If true, labels are "Read"/"Left" instead of "Time read"/"Time left".
 * @property showHeadline   Whether the headline row is visible.
 * @property headlineLines  Max lines allowed for the headline (2 = normal, 1 = truncated with "…").
 * @property showTime       Whether the time row (read + left) is visible.
 * @property bottomGapDp    Gap (dp) between the top text block and the bottom block.
 * @property fits           False only when even the last-resort (forced) layout overflows —
 *                          the widget will clip.
 */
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

// ─────────────────────────────────────────────────────────────────────────────
// The fitting algorithm
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Chooses text sizes and which rows to show so the content fits a widget of a given size.
 *
 * ## Strategy (in priority order)
 *
 * 1. **Time is king.** If a time value exists, the algorithm first tries to keep the time row
 *    visible while shrinking the global scale factor `k` from 1.0 → 0.6. It also tries a tighter
 *    bottom gap (6 dp instead of 12 dp) at each step.
 *
 * 2. **Sacrifice the headline before the time.** If even k = 0.6 can't fit everything with time
 *    visible, the headline's second line is dropped (first line ends with "…"), then the headline
 *    is removed entirely — still before giving up the time row.
 *
 * 3. **Time becomes optional.** Only if the time row truly cannot fit at any size does the
 *    algorithm fall back to the "old order": shrink k, and show time only if there is leftover
 *    height after everything else.
 *
 * 4. **Last resort.** At k = 0.6 with no headline, if it still doesn't fit, the layout is
 *    forced (`fits = false`) and the widget will clip.
 *
 * ## Font sizes at k = 1.0
 *
 * | Row           | Size          | Notes |
 * |---------------|---------------|-------|
 * | Title         | 32 sp         | Drops to 28 sp if it wraps to 2 lines (both lines shrink together) |
 * | Headline      | title − 8 sp  | Always smaller than the title |
 * | Author        | 20 sp         | Italic |
 * | Rank / Score  | 16 sp         | |
 * | Time value    | 16 sp         | Single full-width line (like rank/score) |
 * | Time label    | 12 sp         | Becomes "Read"/"Left" if "Time read / Time left" doesn't fit in full width |
 *
 * All sizes are scaled by `k` (rounded to integer sp, minimum 8 sp).
 *
 * Written in plain Kotlin (no Android imports) so it can be unit-tested on a PC.
 */
object Fit {

    // ── Base font sizes (sp, before scaling by k) ──────────────────────────
    const val TITLE_SP = 48f            // Title when it fits on one line
    const val TITLE_TWO_LINES_SP = 40f  // Title when it wraps to two lines (both lines use this size)
    const val HEADLINE_LESS_SP = 16f     // Headline = titleSp − this value
    const val AUTHOR_SP = 20f           // Author name
    const val BODY_SP = 16f             // Rank/score text, progress label
    const val TIME_VALUE_SP = 16f       // Time numbers ("3h 20m")
    const val TIME_LABEL_SP = 14f       // Time labels ("Time read", "Time left")
    const val MIN_SP = 8f               // Global floor for any font size

    // ── Minimum scale factor ────────────────────────────────────────────────
    const val MIN_K = 0.6f              // Smallest allowed value of k (60% of base sizes)

    // ── Vertical spacing (dp) ───────────────────────────────────────────────
    const val TITLE_TO_HEADLINE_DP = 4f    // Gap between title and headline
    const val TO_AUTHOR_DP = 3f            // Gap between last top row and author
    const val BOTTOM_GAP_DP = 12f          // Normal gap between top block and bottom block
    const val BOTTOM_GAP_TIGHT_DP = 6f     // Tight gap (tried when normal gap doesn't fit)
    const val TIME_TO_NEXT_DP = 8f         // Gap between time row and the block below it
    const val TIME_VALUE_TO_LABEL_DP = 4f  // Gap between time value and its label
    const val ROW_GAP_DP = 4f              // Gap between rank/score row and progress bar
    const val BAR_DP = 12f                 // Height of the progress bar

    // ── Public helpers ──────────────────────────────────────────────────────

    /**
     * Computes the width and height (dp) of the text column inside a widget of the given size.
     *
     * Mirrors the layout in `widget_front.xml`:
     * - Horizontal: 30 dp total padding/margins, text takes 60% of the remaining width.
     * - Vertical: 20 dp total padding/margins.
     * - Both are clamped to a minimum of 40 dp so the column never collapses.
     *
     * @return Pair(textColumnWidthDp, textColumnHeightDp)
     */
    fun textColumn(widthDp: Float, heightDp: Float): Pair<Float, Float> =
        Pair(((widthDp - 30f) * 0.6f).coerceAtLeast(40f), (heightDp - 20f).coerceAtLeast(40f))

    // ── Internal helpers ────────────────────────────────────────────────────

    /**
     * Scales a base font size by the factor [k], rounds to the nearest integer sp,
     * and clamps to [MIN_SP] (8 sp) so text never becomes unreadably small.
     */
    private fun sp(v: Float, k: Float): Float = Math.round(v * k).toFloat().coerceAtLeast(MIN_SP)

    // ── Main entry point ────────────────────────────────────────────────────

    /**
     * Compute the [FitPlan] for the given content and column size.
     *
     * @param c     What the widget wants to show.
     * @param colW  Width of the text column in dp (from [textColumn]).
     * @param colH  Height of the text column in dp.
     * @param m     The text measurer (real fonts on Android, fake in tests).
     *
     * @return A [FitPlan] that always has a valid layout (possibly with `fits = false`
     *         meaning the content will be clipped).
     */
    fun plan(c: FitInput, colW: Float, colH: Float, m: TextMeasurer): FitPlan {
        val steps = 9 // k values: 1.00, 0.95, 0.90, 0.85, 0.80, 0.75, 0.70, 0.65, 0.60

        // ── Phase 1: Time must be visible ─────────────────────────────────────
        // When a time value exists, we prioritise keeping it on screen.
        // Try each scale factor, and at each factor try both the normal and tight bottom gap.
        if (c.timeRead != null) {
            for (i in 0 until steps) {
                val k = 1f - 0.05f * i  // 1.00, 0.95, …, 0.60
                for (gap in listOf(BOTTOM_GAP_DP, BOTTOM_GAP_TIGHT_DP)) {
                    // Attempt a layout at this (k, gap) with headline at 2 lines, time mandatory.
                    build(c, colW, colH, m, k, gap, c.headline != null, 2, mustShowTime = true)
                        ?.let { return it }
                }
            }

            // Still no room at k = 0.6: sacrifice the headline before the time.
            // First try 1-line headline (first line ends with "…"):
            if (c.headline != null)
                build(c, colW, colH, m, MIN_K, BOTTOM_GAP_TIGHT_DP, true, 1, mustShowTime = true)
                    ?.let { return it }
            // Then drop the headline entirely:
            build(c, colW, colH, m, MIN_K, BOTTOM_GAP_TIGHT_DP, false, 1, mustShowTime = true)
                ?.let { return it }
        }

        // ── Phase 2: Time is optional (shown only if there's leftover room) ──
        // This is the "old order" — used when timeRead is null or Phase 1 exhausted all options.
        for (i in 0 until steps) {
            val k = 1f - 0.05f * i
            for (gap in listOf(BOTTOM_GAP_DP, BOTTOM_GAP_TIGHT_DP)) {
                build(c, colW, colH, m, k, gap, c.headline != null, 2)?.let { return it }
            }
        }

        // ── Phase 3: Last resort at minimum size ─────────────────────────────
        // Drop the headline's second line, then the headline itself.
        val gap = BOTTOM_GAP_TIGHT_DP
        if (c.headline != null)
            build(c, colW, colH, m, MIN_K, gap, true, 1)?.let { return it }
        build(c, colW, colH, m, MIN_K, gap, false, 1)?.let { return it }

        // ── Phase 4: Force display (will clip) ───────────────────────────────
        // Nothing fits; show at the smallest size and let the widget clip the overflow.
        return build(c, colW, colH, m, MIN_K, gap, false, 1, force = true)!!
    }

    // ── Core layout attempt ─────────────────────────────────────────────────

    /**
     * Tries to build a layout with the given parameters.
     *
     * @param c              Content to lay out.
     * @param colW           Text column width in dp.
     * @param colH           Text column height in dp.
     * @param m              Text measurer.
     * @param k              Global scale factor (1.0 = full size).
     * @param gap            Bottom gap between top and bottom blocks (dp).
     * @param withHeadline   Whether to include the headline row.
     * @param headlineLines  Max lines for the headline (2 = full, 1 = truncated).
     * @param force          If true, return a plan even if it overflows (sets `fits = false`).
     * @param mustShowTime   If true, return null (failure) unless the time row fits.
     *
     * @return A [FitPlan] if the layout is valid, or null if it doesn't fit.
     */
    private fun build(
        c: FitInput, colW: Float, colH: Float, m: TextMeasurer, k: Float, gap: Float,
        withHeadline: Boolean, headlineLines: Int, force: Boolean = false, mustShowTime: Boolean = false,
    ): FitPlan? {

        // ── Compute font sizes ──────────────────────────────────────────────

        // Title: start at the large size; if it wraps to 2 lines, drop the whole title
        // (both lines) to the smaller two-line size.
        val big = sp(TITLE_SP, k)
        val titleSp = if (m.measure(c.title, big, bold = true, italic = false, colW, 2).lines > 1)
            sp(TITLE_TWO_LINES_SP, k) else big

        // Headline: always 8 sp (scaled) below the final title size, floored at MIN_SP.
        val headlineSp = (titleSp - Math.round(HEADLINE_LESS_SP * k).toFloat()).coerceAtLeast(MIN_SP)

        // Author, body, and time label sizes.
        val authorSp = sp(AUTHOR_SP, k)
        val bodySp = sp(BODY_SP, k)
        val labelSp = sp(TIME_LABEL_SP, k)

        // ── Time row: single full-width line (like rank/score) ──────────────
        // The time values ("1h30 / 4h10") and labels ("Time read / Time left")
        // each get the full colW, same as the rank/score row. No half-columns,
        // no shrink loop. If the full label text doesn't fit on one line,
        // fall back to the shorter "Read / Left".
        val valueSp = sp(TIME_VALUE_SP, k)
        val shortLabels = m.measure("Time read / Time left", labelSp, false, false, colW, 1).lines > 1

        // ── Compute total height of the TOP block (title + headline + author) ─
        var top = m.measure(c.title, titleSp, bold = true, italic = false, colW, 2).heightDp
        if (withHeadline && c.headline != null)
            top += TITLE_TO_HEADLINE_DP + m.measure(c.headline, headlineSp, false, false, colW, headlineLines).heightDp
        if (c.author != null)
            top += TO_AUTHOR_DP + m.measure(c.author, authorSp, false, italic = true, colW, 1).heightDp

        // ── Compute total height of the BOTTOM block (rank/score + progress bar) ─
        // "Ag" is a proxy string whose line height matches the font (avoids measuring real content).
        val bodyLine = m.measure("Ag", bodySp, false, false, colW, 1).heightDp
        var bottom = 0f
        if (c.hasRankScore) bottom += bodyLine
        if (c.hasProgress) bottom += (if (c.hasRankScore) ROW_GAP_DP else 0f) + maxOf(BAR_DP, bodyLine)

        // ── Total height without the time row ─────────────────────────────────
        // The gap is only counted if there is actually a bottom block to separate from.
        val required = top + (if (bottom > 0f) gap else 0f) + bottom

        // ── Height of the time row and the extra space it needs ───────────────
        // Time row = value line + gap + label line (each full-width, 1 line).
        val timeH = if (c.timeRead != null) {
            m.measure("Ag", valueSp, false, false, colW, 1).heightDp +
                TIME_VALUE_TO_LABEL_DP +
                m.measure("Ag", labelSp, false, false, colW, 1).heightDp
        } else 0f

        // Space the time row needs = its own height + the gap that separates it
        // from the bottom block (TIME_TO_NEXT_DP) or from the top block (gap) if there's no bottom.
        val timeNeed = timeH + (if (bottom > 0f) TIME_TO_NEXT_DP else gap)

        // ── Decision logic ────────────────────────────────────────────────────

        if (mustShowTime) {
            // Time is mandatory: fail if it's absent or if total height exceeds the column.
            if (c.timeRead == null || required + timeNeed > colH) return null
            return FitPlan(k, titleSp, headlineSp, authorSp, bodySp, valueSp, labelSp, shortLabels,
                withHeadline && c.headline != null, headlineLines, showTime = true, gap, fits = true)
        }

        // Time is optional: fail if the base layout doesn't fit (unless forced).
        if (required > colH && !force) return null

        // Show the time row only if there is enough leftover room after everything else.
        var showTime = false
        if (required <= colH && c.timeRead != null) showTime = required + timeNeed <= colH

        return FitPlan(k, titleSp, headlineSp, authorSp, bodySp, valueSp, labelSp, shortLabels,
            withHeadline && c.headline != null, headlineLines, showTime, gap, fits = required <= colH)
    }
}   