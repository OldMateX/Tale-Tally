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
 * @property k              The scale factor actually used (1.0 = full size, MIN_K = smallest).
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
 * @property showRankScore  Whether the rank/score row is visible (it is dropped only when the time row,
 *                          the headline and everything else have already gone and it still does not fit).
 * @property spareDp       Estimated empty height (dp) left over once everything shown is placed, on top of the
 *                          minimum gaps. The progress line takes half of it above and half below, up to
 *                          BAR_TO_BOTTOM_MAX_DP below.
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
    val showRankScore: Boolean = true,
    val spareDp: Float = 0f,
)

// ─────────────────────────────────────────────────────────────────────────────
// The fitting algorithm
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Chooses text sizes and which rows to show so the content fits a widget of a given size.
 *
 * ## What drops, in order, when the widget is too small
 *
 * Everything starts at full size (k = 1.0) with every row showing. As the widget gets smaller:
 *
 *  1. Everything shrinks together: `k` goes from 1.0 down to MIN_K (the time row stays visible).
 *  2. The headline's second line goes (the first line ends with "…").
 *  3. The whole headline goes (for a book the headline is the "Series: No." line).
 *  4. The time rows (time read / time left) go. Sizes are then worked out again from k = 1.0, because
 *     the freed height lets the rest grow back.
 *  5. The rank/score row goes (games only; a book has none, so this step is skipped).
 *  6. The progress bar is the last thing standing. If even it does not fit, the layout is forced and clips.
 *
 * The title and the author are never dropped. The progress bar is never dropped.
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
    const val TITLE_SP = 32f            // Title when it fits on one line
    const val TITLE_TWO_LINES_SP = 28f  // Title when it wraps to two lines (both lines use this size)
    const val HEADLINE_LESS_SP = 4f     // Headline = titleSp − this value
    const val AUTHOR_SP = 24f           // Author name
    const val BODY_SP = 20f             // Rank/score text, progress label
    const val TIME_VALUE_SP = 20f       // Time numbers ("3h 20m")
    const val TIME_LABEL_SP = 16f       // Time labels ("Time read", "Time left")
    const val MIN_SP = 8f               // Global floor for any font size

    // ── Minimum scale factor ────────────────────────────────────────────────
    const val MIN_K = 0.3f              // Smallest allowed value of k (30% of base sizes). Lower = text may get smaller.
    const val K_STEP = 0.05f            // How much k drops each time it is tried (1.00, 0.95, 0.90, ... down to MIN_K)

    // ── Vertical spacing (dp) ───────────────────────────────────────────────
    const val TITLE_TO_HEADLINE_DP = 0f    // Gap between title and headline
    const val TO_AUTHOR_DP = 2f            // Gap between last top row and author
    const val BOTTOM_GAP_DP = 8f          // Normal gap between top block and bottom block
    const val BOTTOM_GAP_TIGHT_DP = 4f     // Tight gap (tried when normal gap doesn't fit)
    const val TIME_TO_NEXT_DP = 2f         // Gap between time row and the block below it
    const val TIME_VALUE_TO_LABEL_DP = 0f  // Gap between time value and its label
    const val ROW_GAP_DP = 4f              // Gap between rank/score row and progress bar
    const val BAR_DP = 4f                  // Height of the progress bar (keep equal to widget_front.xml)

    // ── More settings (added in 0.3.3) ───────────────────────────────────────
    // A title that needs THREE lines drops a further 4sp: all three lines use this one size.
    const val TITLE_THREE_LINES_SP = TITLE_TWO_LINES_SP - 4f
    // Where k starts. 1.0 = the base sizes above are used when the widget has room.
    // Lower it (e.g. 0.8) to make ALL text smaller everywhere, whatever the widget size.
    const val MAX_K = 1.0f

    // ── Cover and text (0.4.4) ──
    // The gap between the cover and the text is always this wide, whatever shape the cover is (a square cover
    // leaves less room for the text than a 2:3 book cover).
    const val COVER_TEXT_GAP_DP = 20f
    // The cover is never wider than this share of the widget (inside its 10dp padding); a wider cover is scaled down.
    const val COVER_MAX_WIDTH_FRACTION = 0.4f

    // ── Progress line (0.3.6): midway in the empty space between the top text and the bottom block ──
    // The empty space is split equally above and below it. BOTTOM_GAP_DP / BOTTOM_GAP_TIGHT_DP are the
    // smallest gaps allowed above AND below it when the widget is short.
    // The line stays midway until the space below it would be more than this; after that it stays this far
    // above the bottom block and all the extra space goes above it.
    const val BAR_TO_BOTTOM_MAX_DP = 24f
    // BAR_DP above is now 6 (the line's height). It must match android:layout_height of the bar in widget_front.xml.
    // ROW_GAP_DP above is no longer used (the bar is not next to the rank/score row any more).

    // ── Public helpers ──────────────────────────────────────────────────────

    /**
     * Computes the width and height (dp) of the text column inside a widget of the given size.
     *
     * Mirrors the layout in `widget_front.xml`:
     * - Horizontal: 20 dp padding, then the cover (as wide as its shape allows, at most
     *   [COVER_MAX_WIDTH_FRACTION] of the widget), then [COVER_TEXT_GAP_DP], then the text.
     * - Vertical: 20 dp total padding/margins.
     * - Both are clamped to a minimum of 40 dp so the column never collapses.
     *
     * @return Pair(textColumnWidthDp, textColumnHeightDp)
     */
    fun textColumn(widthDp: Float, heightDp: Float, coverAspect: Float = 2f / 3f): Pair<Float, Float> {
        val boxH = (heightDp - 20f).coerceAtLeast(24f)
        val coverW = coverWidth(widthDp, heightDp, coverAspect)
        return Pair((widthDp - 20f - coverW - COVER_TEXT_GAP_DP).coerceAtLeast(24f), boxH)
    }

    /** Width (dp) the cover takes: as wide as its shape allows at the widget's height, but not past the maximum share. */
    fun coverWidth(widthDp: Float, heightDp: Float, coverAspect: Float): Float {
        val boxH = (heightDp - 20f).coerceAtLeast(24f)
        return minOf(boxH * coverAspect, COVER_MAX_WIDTH_FRACTION * (widthDp - 20f).coerceAtLeast(24f))
    }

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
        val steps = Math.round((MAX_K - MIN_K) / K_STEP) + 1 // number of k values to try, from MAX_K down to MIN_K
        val hasHeadline = c.headline != null
        val hasTime = c.timeRead != null

        // ── Steps 1-3: keep the time row; shrink k, then lose the headline ────
        // If there is no time to show, the same steps run with the time row simply absent.
        // Try each scale factor, and at each factor try both the normal and tight bottom gap.
        for (i in 0 until steps) {
            val k = (MAX_K - K_STEP * i).coerceAtLeast(MIN_K)  // 1.00, 0.95, … down to MIN_K
            for (gap in listOf(BOTTOM_GAP_DP, BOTTOM_GAP_TIGHT_DP)) {
                build(c, colW, colH, m, k, gap, hasHeadline, 2, mustShowTime = hasTime)?.let { return it }
            }
        }
        // Still no room at k = MIN_K: the headline's second line goes first (first line ends with "…").
        if (hasHeadline)
            build(c, colW, colH, m, MIN_K, BOTTOM_GAP_TIGHT_DP, true, 1, mustShowTime = hasTime)?.let { return it }
        // Then the whole headline goes.
        build(c, colW, colH, m, MIN_K, BOTTOM_GAP_TIGHT_DP, false, 1, mustShowTime = hasTime)?.let { return it }

        // ── Step 4: the time rows go (headline already gone) ─────────────────
        // Sizes are searched again from k = 1.0 because the freed height lets everything grow back.
        // The time row is only shown if there happens to be room left over.
        for (i in 0 until steps) {
            val k = (MAX_K - K_STEP * i).coerceAtLeast(MIN_K)
            for (gap in listOf(BOTTOM_GAP_DP, BOTTOM_GAP_TIGHT_DP)) {
                build(c, colW, colH, m, k, gap, false, 1)?.let { return it }
            }
        }

        // ── Step 5: the rank/score row goes (games only) ─────────────────────
        if (c.hasRankScore) {
            for (i in 0 until steps) {
                val k = (MAX_K - K_STEP * i).coerceAtLeast(MIN_K)
                for (gap in listOf(BOTTOM_GAP_DP, BOTTOM_GAP_TIGHT_DP)) {
                    build(c, colW, colH, m, k, gap, false, 1, withRankScore = false)?.let { return it }
                }
            }
        }

        // ── Step 6: force display (will clip) ────────────────────────────────
        // Only title, author and the progress bar are left and they still do not fit:
        // show them at the smallest size and let the widget clip the overflow.
        return build(c, colW, colH, m, MIN_K, BOTTOM_GAP_TIGHT_DP, false, 1, force = true, withRankScore = false)!!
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
     * @param withRankScore  Whether to include the rank/score row (false = it has been dropped).
     *
     * @return A [FitPlan] if the layout is valid, or null if it doesn't fit.
     */
    private fun build(
        c: FitInput, colW: Float, colH: Float, m: TextMeasurer, k: Float, gap: Float,
        withHeadline: Boolean, headlineLines: Int, force: Boolean = false, mustShowTime: Boolean = false,
        withRankScore: Boolean = true,
    ): FitPlan? {

        // ── Compute font sizes ──────────────────────────────────────────────

        // Title: start at the large size; if it wraps to 2 lines, drop the whole title
        // (both lines) to the smaller two-line size.
        val big = sp(TITLE_SP, k)
        // Three tiers, and the whole title always uses ONE size (never a different size per line):
        //   fits on 1 line            -> TITLE_SP
        //   needs 2 lines             -> TITLE_TWO_LINES_SP
        //   still needs 3 at that size -> TITLE_THREE_LINES_SP (a further 4sp smaller), up to 3 lines
        val titleSp = if (m.measure(c.title, big, bold = true, italic = false, colW, 3).lines <= 1) big else {
            val two = sp(TITLE_TWO_LINES_SP, k)
            if (m.measure(c.title, two, bold = true, italic = false, colW, 3).lines <= 2) two else sp(TITLE_THREE_LINES_SP, k)
        }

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

        // Do the two time values fit side by side on ONE line at their set size? (The gap text stands in for the
        // space between them.) If not, this k is too big: the plan fails here and a smaller k is tried, so the
        // times are never squeezed or cut off on their own — they only get smaller when everything does.
        val gapText = "    "
        val valuesFit = c.timeRead == null || c.timeLeft == null ||
            m.measure(c.timeRead + gapText + c.timeLeft, valueSp, false, false, colW, 2).lines <= 1

        // ── Compute total height of the TOP block (title + headline + author) ─
        var top = m.measure(c.title, titleSp, bold = true, italic = false, colW, 3).heightDp
        if (withHeadline && c.headline != null)
            top += TITLE_TO_HEADLINE_DP + m.measure(c.headline, headlineSp, false, false, colW, headlineLines).heightDp
        if (c.author != null)
            top += TO_AUTHOR_DP + m.measure(c.author, authorSp, false, italic = true, colW, 1).heightDp

        // The progress line sits midway in the empty space: at least the gap above it and the gap below it.
        val barBlock = if (c.hasProgress) gap + BAR_DP + gap else 0f

        // ── Compute total height of the BOTTOM block (rank/score only; the bar is in the top block) ─
        // "Ag" is a proxy string whose line height matches the font (avoids measuring real content).
        val bodyLine = m.measure("Ag", bodySp, false, false, colW, 1).heightDp
        var bottom = 0f
        if (c.hasRankScore && withRankScore) bottom += bodyLine

        // ── Total height without the time row ─────────────────────────────────
        // The gap is only counted if there is actually a bottom block to separate from.
        val required = top + barBlock + (if (bottom > 0f && !c.hasProgress) gap else 0f) + bottom

        // ── Height of the time row and the extra space it needs ───────────────
        // Time row = value line + gap + label line (each full-width, 1 line).
        val timeH = if (c.timeRead != null) {
            m.measure("Ag", valueSp, false, false, colW, 1).heightDp +
                TIME_VALUE_TO_LABEL_DP +
                m.measure("Ag", labelSp, false, false, colW, 1).heightDp
        } else 0f

        // Space the time row needs = its own height + the gap that separates it
        // from the bottom block (TIME_TO_NEXT_DP) or from the top block (gap) if there's no bottom.
        val timeNeed = timeH + (if (bottom > 0f) TIME_TO_NEXT_DP else if (c.hasProgress) 0f else gap)

        // ── Decision logic ────────────────────────────────────────────────────

        if (mustShowTime) {
            // Time is mandatory: fail if it's absent or if total height exceeds the column.
            if (c.timeRead == null || !valuesFit || required + timeNeed > colH) return null
            return FitPlan(k, titleSp, headlineSp, authorSp, bodySp, valueSp, labelSp, shortLabels,
                withHeadline && c.headline != null, headlineLines, showTime = true, gap, fits = true, showRankScore = withRankScore || !c.hasRankScore,
                spareDp = (colH - required - timeNeed).coerceAtLeast(0f))
        }

        // Time is optional: fail if the base layout doesn't fit (unless forced).
        if (required > colH && !force) return null

        // Show the time row only if there is enough leftover room after everything else.
        var showTime = false
        if (required <= colH && c.timeRead != null && valuesFit) showTime = required + timeNeed <= colH

        return FitPlan(k, titleSp, headlineSp, authorSp, bodySp, valueSp, labelSp, shortLabels,
            withHeadline && c.headline != null, headlineLines, showTime, gap, fits = required <= colH, showRankScore = withRankScore || !c.hasRankScore,
            spareDp = (colH - required - (if (showTime) timeNeed else 0f)).coerceAtLeast(0f))
    }
}
