package io.github.oldmatex.taletally.logic

import java.time.Instant
import java.time.ZoneId

/** Plain rules with no Android in them, so they can be tested on a PC. */
object Rules {

    /** "Swordheart: 2", or just the series name when there is no number. */
    fun seriesText(series: String?, index: Double?): String? {
        val s = series?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (index == null) return s
        val n = if (index == Math.floor(index) && !index.isInfinite()) index.toLong().toString() else index.toString()
        return "$s: $n"
    }

    /**
     * The rank/score line: (left, right). With a rank: the rank on the left and the score ("2/125") on the right.
     * Without a rank: "Score: 2/125" on the left. Neither: nothing.
     */
    fun rankScore(rank: String?, score: Int?, maxScore: Int?): Pair<String?, String?> {
        val r = rank?.trim()?.takeIf { it.isNotEmpty() }
        val s = score?.let { if (maxScore != null) "$it/$maxScore" else "$it" }
        return when {
            r != null -> Pair(r, s)
            s != null -> Pair("Score: $s", null)
            else -> Pair(null, null)
        }
    }

    /**
     * Progress of a game: score over maximum score when both are known, otherwise play time over the estimate
     * (kept just below 100%), otherwise unknown. No bar is better than a wrong bar.
     */
    fun gameProgress(score: Int?, maxScore: Int?, playSeconds: Long, estimatedMinutes: Int?): Double? {
        if (score != null && maxScore != null && maxScore > 0) {
            return (score.toDouble() / maxScore).coerceIn(0.0, 1.0)
        }
        if (estimatedMinutes != null && estimatedMinutes > 0) {
            return (playSeconds / (estimatedMinutes * 60.0)).coerceIn(0.0, 0.99)
        }
        return null
    }

    /** Time left in a book at the reader's own pace so far; unknown until there is enough reading to go on. */
    fun bookSecondsLeft(progress: Double?, pages: Int?, readSeconds: Long, readPages: Int?): Long? {
        if (progress == null || progress >= 1.0 || pages == null || pages <= 0) return null
        if (readPages == null || readPages < 20 || readSeconds < 300) return null
        return ((1.0 - progress) * pages * readSeconds / readPages).toLong()
    }

    /** Time left in a game, only when it has an estimated length that has not been used up yet. */
    fun gameSecondsLeft(estimatedMinutes: Int?, playSeconds: Long): Long? {
        if (estimatedMinutes == null || estimatedMinutes <= 0) return null
        val left = estimatedMinutes * 60L - playSeconds
        return if (left > 0) left else null
    }

    private const val MIN_SECONDS_FOR_LEFT = 30 * 60L

    /** A time left, rounded for display: under 60 minutes to the nearest 10 (never below 10), otherwise the nearest 30. */
    fun aboutText(seconds: Long): String {
        val minutes = seconds / 60.0
        val rounded = if (minutes < 60) maxOf(10L, Math.round(minutes / 10.0) * 10L) else Math.round(minutes / 30.0) * 30L
        return "About " + duration(rounded * 60)
    }

    private fun paceLeft(readSeconds: Long, percent: Int): Long = readSeconds * (100 - percent) / percent

    /**
     * Time left for a book from its whole-number percent and the time read: "Finished", "Calculating" while there is
     * too little to go on, otherwise "About 3h 30m". Nothing when the percent is unknown.
     */
    fun bookTimeLeft(percent: Int?, readSeconds: Long): String? {
        if (percent == null) return null
        if (percent >= 100) return "Finished"
        if (percent < 5 || readSeconds < MIN_SECONDS_FOR_LEFT) return "Calculating"
        return aboutText(paceLeft(readSeconds, percent))
    }

    /**
     * Time left for a game, first rule that works: by score (at 5% or more and 30 minutes or more played, "Finished" at
     * 100%), then by the estimated length when play time is below it, otherwise nothing. Never "Calculating".
     */
    fun gameTimeLeft(score: Int?, maxScore: Int?, playSeconds: Long, estimatedMinutes: Int?): String? {
        if (score != null && maxScore != null && maxScore > 0) {
            val percent = (score.toLong() * 100 / maxScore).toInt().coerceIn(0, 100)
            if (percent >= 100) return "Finished"
            if (percent >= 5 && playSeconds >= MIN_SECONDS_FOR_LEFT) return aboutText(paceLeft(playSeconds, percent))
        }
        if (estimatedMinutes != null && estimatedMinutes > 0 && playSeconds < estimatedMinutes * 60L) {
            return aboutText(estimatedMinutes * 60L - playSeconds)
        }
        return null
    }

    /** The time left shown on the widget for this item. */
    fun timeLeft(item: Item): String? =
        if (item.isBook) bookTimeLeft(item.progress?.let { Math.round(it * 100).toInt() }, item.totalSeconds)
        else gameTimeLeft(item.score, item.maxScore, item.totalSeconds, item.estimatedMinutes)

    /** "3h 12m", "5m" or "<1m". */
    fun duration(seconds: Long): String {
        if (seconds < 60) return "<1m"
        val minutes = seconds / 60
        val h = minutes / 60
        val m = minutes % 60
        return if (h > 0) "${h}h ${m.toString().padStart(2, '0')}m" else "${m}m"
    }

    /** Spoken form for screen readers: "3 hours 12 minutes". */
    fun spokenDuration(seconds: Long): String {
        val minutes = seconds / 60
        val h = minutes / 60
        val m = minutes % 60
        val parts = ArrayList<String>()
        if (h > 0) parts.add(if (h == 1L) "1 hour" else "$h hours")
        if (m > 0 || h == 0L) parts.add(if (m == 1L) "1 minute" else "$m minutes")
        return parts.joinToString(" ")
    }

    /** The calendar day (yyyy-MM-dd) a Unix time falls on, in the given time zone. */
    fun dayKey(epochSeconds: Long, zone: ZoneId): String =
        Instant.ofEpochSecond(epochSeconds).atZone(zone).toLocalDate().toString()

    fun mimeFor(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "epub" -> "application/epub+zip"
        "pdf" -> "application/pdf"
        "mobi", "azw", "azw3" -> "application/x-mobipocket-ebook"
        "fb2" -> "application/x-fictionbook+xml"
        "djvu", "djv" -> "image/vnd.djvu"
        "cbz" -> "application/vnd.comicbook+zip"
        "txt" -> "text/plain"
        "html", "htm" -> "text/html"
        else -> "application/octet-stream"
    }

    /** The book to show: the most recently opened one that is not finished or abandoned. */
    fun frontBook(items: List<Item>): Item? {
        val books = items.filter { it.isBook }
        return books.filter { it.status != "complete" && it.status != "abandoned" && it.lastOpen > 0 }
            .maxByOrNull { it.lastOpen }
            ?: books.maxByOrNull { it.lastOpen }
    }

    /** The game to show: the most recently played one. */
    fun frontGame(items: List<Item>): Item? = items.filter { it.isGame }.maxByOrNull { it.lastOpen }

    /** The "front all" item: the front book or the front game, whichever was opened last. */
    fun frontAll(items: List<Item>): Item? = listOfNotNull(frontBook(items), frontGame(items)).maxByOrNull { it.lastOpen }

    /** What a screen reader says for the picture the widget draws. */
    fun describe(item: Item): String {
        val parts = ArrayList<String>()
        parts.add(item.displayTitle)
        item.headlineText?.let { parts.add(it) }
        item.author?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        if (item.isGame) {
            if (item.score != null) {
                parts.add(if (item.maxScore != null) "score ${item.score} of ${item.maxScore}" else "score ${item.score}")
            }
            item.rank?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add("rank $it") }
        }
        item.progress?.let { parts.add("${Math.round(it * 100)} percent") }
        if (item.totalSeconds > 0) {
            parts.add(spokenDuration(item.totalSeconds) + if (item.isBook) " read" else " played")
        }
        timeLeft(item)?.let { parts.add("time left: $it") }
        return parts.joinToString(", ")
    }

    class CoverPlan(val outW: Int, val outH: Int, val cropToFill: Boolean)

    /**
     * How a cover is fitted into its box. A cover close to 2:3 (within 20%) fills the box; any other shape keeps
     * its own proportions, sits at the top, and is shrunk if it would be taller than the box.
     */
    fun coverPlan(srcW: Int, srcH: Int, boxW: Int, boxH: Int): CoverPlan {
        val ratio = srcW.toDouble() / srcH
        val target = 2.0 / 3.0
        if (Math.abs(ratio / target - 1.0) <= 0.20) return CoverPlan(boxW, boxH, true)
        var w = boxW
        var h = Math.round(boxW * srcH.toDouble() / srcW).toInt()
        if (h > boxH) {
            h = boxH
            w = Math.round(boxH * srcW.toDouble() / srcH).toInt()
        }
        return CoverPlan(w.coerceAtLeast(1), h.coerceAtLeast(1), false)
    }
}
