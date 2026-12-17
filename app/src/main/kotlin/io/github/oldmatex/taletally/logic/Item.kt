package io.github.oldmatex.taletally.logic

/** One book or game, as kept in Tale Tally's own database. Everything here can be rebuilt from the sources. */
data class Item(
    val id: String,
    val kind: String,
    val title: String?,
    val author: String?,
    val series: String?,
    val seriesIndex: Double?,
    val headline: String?,
    val status: String?,
    val progress: Double?,
    val totalSeconds: Long,
    val leftSeconds: Long?,
    val lastOpen: Long,
    val estimatedMinutes: Int?,
    val score: Int?,
    val maxScore: Int?,
    val highScore: Int?,
    val rank: String?,
    val path: String?,
    val coverPath: String?,
    val finishedAt: Long?,
) {
    val isBook: Boolean get() = kind == KIND_BOOK
    val isGame: Boolean get() = kind == KIND_GAME

    /** The line under the title: "Series: No." for books, the game's headline for games. */
    val headlineText: String?
        get() = if (isBook) Rules.seriesText(series, seriesIndex) else headline?.trim()?.takeIf { it.isNotEmpty() }

    val displayTitle: String get() = title?.trim()?.takeIf { it.isNotEmpty() } ?: "Untitled"

    companion object {
        const val KIND_BOOK = "book"
        const val KIND_GAME = "game"
        /** Only used by the "Front all" widget: whichever of book and game was used last. */
        const val KIND_ALL = "all"
    }
}
