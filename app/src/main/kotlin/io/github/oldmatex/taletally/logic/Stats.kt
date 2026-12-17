package io.github.oldmatex.taletally.logic

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** Reading-goal maths for the stats widget, the calendar and the completed-books list. No Android in here. */
object Stats {
    const val RANGE_WEEK = "week"
    const val RANGE_FORTNIGHT = "fortnight"
    const val RANGE_MONTH = "month"

    /** One square: a day, the seconds read on it, and whether a book was finished on it. */
    data class Cell(val day: LocalDate, val seconds: Long, val finished: Boolean, val shown: Boolean)

    /** 0..1: how much of the goal was read. A goal of 0 counts as always met. */
    fun fraction(seconds: Long, goalSeconds: Long): Float =
        if (goalSeconds <= 0) 1f else (seconds.toFloat() / goalSeconds).coerceIn(0f, 1f)

    /** The first day of the week that contains [day]. */
    fun weekStartOf(day: LocalDate, first: DayOfWeek): LocalDate {
        var d = day
        while (d.dayOfWeek != first) d = d.minusDays(1)
        return d
    }

    /** The seven weekday letters, starting at [first]. */
    fun letters(first: DayOfWeek): List<String> =
        (0 until 7).map { "MTWTFSS"[first.plus(it.toLong()).value - 1].toString() }

    /** "20m", "1hr", "1hr20m". */
    fun goalText(minutes: Int): String =
        if (minutes < 60) "${minutes}m" else if (minutes % 60 == 0) "${minutes / 60}hr" else "${minutes / 60}hr${minutes % 60}m"

    const val BASE_LETTER_SP = 10f
    /** From this many times the widget's first width, the letters become short names (Mon, Tues ...). */
    const val NAMES_AT = 2f
    /** Size of the names at the moment they start. */
    const val NAMES_SP = 14f

    /** The weekday letters are 10sp at the width the widget was first placed with, and grow in step with the width up to [NAMES_AT] times it. */
    fun letterSp(widthDp: Float, baseDp: Float): Float {
        val s = widthDp / baseDp
        // Letters grow up to double the first width; there the names start at 14sp and grow from that.
        return if (s < NAMES_AT) BASE_LETTER_SP * maxOf(1f, s) else NAMES_SP * s / NAMES_AT
    }

    /** The seven weekday headings starting at [first]: letters, or short names from [NAMES_AT] times the first width. */
    fun headings(first: DayOfWeek, widthDp: Float, baseDp: Float): List<String> =
        if (widthDp / baseDp < NAMES_AT) letters(first)
        else (0 until 7).map { listOf("Mon", "Tues", "Wed", "Thu", "Fri", "Sat", "Sun")[first.plus(it.toLong()).value - 1] }

    /** How many rows each range draws for [today]. */
    fun rowCount(range: String, today: LocalDate, first: DayOfWeek): Int = when (range) {
        RANGE_FORTNIGHT -> 2
        RANGE_MONTH -> rowsOfMonth(today.withDayOfMonth(1), first)
        else -> 1
    }

    fun rowsOfMonth(firstOfMonth: LocalDate, first: DayOfWeek): Int {
        val start = weekStartOf(firstOfMonth, first)
        val last = firstOfMonth.plusMonths(1).minusDays(1)
        var rows = 1
        var d = start.plusDays(7)
        while (!d.isAfter(last)) { rows++; d = d.plusDays(7) }
        return rows
    }

    /** The grid, row by row (7 cells per row). Days outside the month, or after [today], have [Cell.shown] false. */
    fun grid(
        range: String, today: LocalDate, first: DayOfWeek,
        seconds: Map<String, Long>, finished: Set<String>,
    ): List<Cell> {
        val thisWeek = weekStartOf(today, first)
        val monthStart = today.withDayOfMonth(1)
        val start = when (range) {
            RANGE_FORTNIGHT -> thisWeek.minusDays(7)
            RANGE_MONTH -> weekStartOf(monthStart, first)
            else -> thisWeek
        }
        val rows = rowCount(range, today, first)
        return (0 until rows * 7).map { i ->
            val d = start.plusDays(i.toLong())
            val inMonth = range != RANGE_MONTH || (d.month == today.month && d.year == today.year)
            val key = d.toString()
            Cell(d, seconds[key] ?: 0L, key in finished, inMonth && !d.isAfter(today))
        }
    }

    /** The days on which something was finished (yyyy-MM-dd). */
    fun finishedDays(items: List<Item>, zone: ZoneId): Set<String> =
        items.mapNotNull { it.finishedAt }.map { Rules.dayKey(it, zone) }.toSet()

    const val DONE_ALL = "all"
    const val DONE_WEEK = "week"
    const val DONE_FORTNIGHT = "fortnight"
    const val DONE_MONTH = "month"
    const val DONE_YEAR = "year"

    /** Finished items in range, newest first. [weeks] is used by the "last N weeks" choice (range "weeks"). */
    fun completed(items: List<Item>, range: String, weeks: Int, now: Long, zone: ZoneId): List<Item> {
        val today = java.time.Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
        val from: LocalDate? = when (range) {
            DONE_WEEK -> today.minusDays(7)
            DONE_FORTNIGHT -> today.minusDays(14)
            DONE_MONTH -> today.minusMonths(1)
            DONE_YEAR -> today.minusYears(1)
            "weeks" -> today.minusWeeks(weeks.toLong())
            else -> null
        }
        return items.filter { it.finishedAt != null }
            .filter { from == null || !java.time.Instant.ofEpochSecond(it.finishedAt!!).atZone(zone).toLocalDate().isBefore(from) }
            .sortedByDescending { it.finishedAt }
    }
}
