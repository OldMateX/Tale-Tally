package io.github.oldmatex.taletally.logic

/** Sizes for the clock widget so the time is as big as fits. Plain Kotlin, no Android. */
object ClockFit {
    /** Text sizes in sp. The status row (icons and battery %) uses [statusSp] for its height. */
    data class Plan(val timeSp: Float, val dateSp: Float, val statusSp: Float)

    const val DATE_RATIO = 0.30f
    const val STATUS_RATIO = 0.30f
    private const val PAD_DP = 8f
    const val MIN_SP = 8f
    const val MAX_SP = 220f

    fun plan(widthDp: Float, heightDp: Float, twelveHour: Boolean, showDate: Boolean, showStatus: Boolean): Plan {
        val w = (widthDp - PAD_DP).coerceAtLeast(10f)
        val h = (heightDp - PAD_DP).coerceAtLeast(10f)
        // Widths of the strings in multiples of the time size: "23:59" is about 3.0, "12:59 PM" about 4.6.
        val timeW = if (twelveHour) 4.6f else 3.0f
        var t = w / timeW
        if (showDate) t = minOf(t, w / (DATE_RATIO * 5.6f)) // "Wed 18 Dec"
        if (showStatus) t = minOf(t, w / (STATUS_RATIO * 6.0f)) // three icons and "100%"
        // Heights: time line 1.15, date and status lines 1.2 times their size, plus a little spacing.
        val lines = 1.15f + (if (showDate) DATE_RATIO * 1.2f else 0f) + (if (showStatus) STATUS_RATIO * 1.2f else 0f) + 0.05f
        t = minOf(t, h / lines).coerceIn(MIN_SP, MAX_SP)
        return Plan(t, t * DATE_RATIO, t * STATUS_RATIO)
    }
}
