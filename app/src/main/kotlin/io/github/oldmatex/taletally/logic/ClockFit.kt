package io.github.oldmatex.taletally.logic

/** Sizes for the clock widget so the time is as big as fits. Plain Kotlin, no Android. */
object ClockFit {
    /** Text sizes in dp (the widget sets them as dp, so the tablet's font-size setting cannot make them bigger). The status row (icons and battery %) uses [statusSp] for its height. */
    /** [inline]: the date shares the status line (when both are shown and they fit). */
    data class Plan(val timeSp: Float, val dateSp: Float, val statusSp: Float, val inline: Boolean = false)

    /**
     * Real text widths in multiples of the text size, measured in the device's own font (see ClockDraw):
     * the time ("00:00" or "00:00 AM"), the date ("Wed 30 May") and "100%".
     */
    data class Metrics(val timeEm: Float, val dateEm: Float, val pctEm: Float) {
        /** The status items (charge icon, %, Wi-Fi, Bluetooth, with their gaps), in multiples of their own text size. */
        val statusEm: Float get() = 1.1f + 0.2f + pctEm + 1.0f + 1.1f + 0.6f + 1.1f
        /** The status items and the date on one line (everything on, so the layout does not jump). */
        val rowEm: Float get() = statusEm + 1.0f + dateEm
    }

    /** Rough widths, for when nothing was measured. */
    val ESTIMATE = Metrics(timeEm = 3.0f, dateEm = 5.6f, pctEm = 2.3f)

    const val DATE_RATIO = 0.40f
    const val STATUS_RATIO = 0.40f
    private const val PAD_W_DP = 2f
    private const val PAD_H_DP = 6f
    /** Line heights as multiples of the text size, on the generous side so nothing is pushed out of the widget. */
    private const val TIME_LINE = 1.3f
    private const val STATUS_LINE = 1.4f
    const val MIN_SP = 8f
    const val MAX_SP = 220f

    fun plan(
        widthDp: Float, heightDp: Float, showDate: Boolean, showStatus: Boolean, metrics: Metrics = ESTIMATE,
    ): Plan {
        val w = (widthDp - PAD_W_DP).coerceAtLeast(10f)
        val h = (heightDp - PAD_H_DP).coerceAtLeast(10f)
        val timeW = metrics.timeEm
        if (showDate && showStatus) {
            val oneLine = TIME_LINE + STATUS_RATIO * STATUS_LINE + 0.05f
            val t0 = minOf(w / timeW, h / oneLine).coerceIn(MIN_SP, MAX_SP)
            if (STATUS_RATIO * t0 * metrics.rowEm <= w) return Plan(t0, t0 * STATUS_RATIO, t0 * STATUS_RATIO, true)
        }
        var t = w / timeW
        if (showDate) t = minOf(t, w / (DATE_RATIO * metrics.dateEm))
        if (showStatus) t = minOf(t, w / (STATUS_RATIO * metrics.statusEm))
        // Heights: see TIME_LINE and STATUS_LINE, plus a little spacing.
        val lines = TIME_LINE + (if (showDate) DATE_RATIO * STATUS_LINE else 0f) + (if (showStatus) STATUS_RATIO * STATUS_LINE else 0f) + 0.05f
        t = minOf(t, h / lines).coerceIn(MIN_SP, MAX_SP)
        return Plan(t, t * DATE_RATIO, t * STATUS_RATIO)
    }
}
