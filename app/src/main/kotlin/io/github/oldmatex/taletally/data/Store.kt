package io.github.oldmatex.taletally.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import io.github.oldmatex.taletally.logic.Item
import java.io.Closeable

/**
 * Tale Tally's own database (taletally.sqlite3). Version 1 keeps one row per book or game and the seconds
 * spent on each calendar day. It uses the plain rollback journal, so the file can be copied while the app is idle.
 */
class Store private constructor(private val db: SQLiteDatabase) : Closeable {

    companion object {
        private const val VERSION = 1
        private const val COLUMNS = "id, kind, title, author, series, series_index, headline, status, progress, " +
            "total_seconds, left_seconds, last_open, estimated_minutes, score, max_score, high_score, rank, " +
            "path, cover_path, finished_at"

        /** Why the last open failed, for showing on screen. */
        @Volatile
        var lastError: String? = null

        /** Opens (and creates) the database, or returns null when file access is not allowed yet. */
        fun open(ctx: Context): Store? {
            lastError = null
            if (!Access.hasAllFiles(ctx)) {
                lastError = "File access is not allowed yet."
                return null
            }
            val file = Settings(ctx).dbFile
            return try {
                file.parentFile?.mkdirs()
                val db = SQLiteDatabase.openDatabase(
                    file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY,
                )
                db.disableWriteAheadLogging()
                migrate(db)
                Store(db)
            } catch (e: RuntimeException) {
                lastError = "Could not open ${file.path}: ${e.message}"
                null
            }
        }

        private fun migrate(db: SQLiteDatabase) {
            val v = db.version
            if (v > VERSION) {
                throw IllegalStateException("database is version $v, this app only knows version $VERSION")
            }
            if (v < 1) {
                db.beginTransaction()
                try {
                    db.execSQL(
                        "CREATE TABLE item (" +
                            "id TEXT PRIMARY KEY, kind TEXT NOT NULL, title TEXT, author TEXT, series TEXT, " +
                            "series_index REAL, headline TEXT, status TEXT, progress REAL, " +
                            "total_seconds INTEGER NOT NULL DEFAULT 0, left_seconds INTEGER, " +
                            "last_open INTEGER NOT NULL DEFAULT 0, estimated_minutes INTEGER, score INTEGER, " +
                            "max_score INTEGER, high_score INTEGER, rank TEXT, path TEXT, cover_path TEXT, " +
                            "finished_at INTEGER)",
                    )
                    db.execSQL(
                        "CREATE TABLE day_time (" +
                            "item_id TEXT NOT NULL, day TEXT NOT NULL, seconds INTEGER NOT NULL, " +
                            "PRIMARY KEY (item_id, day))",
                    )
                    db.execSQL("CREATE INDEX day_time_day ON day_time(day)")
                    db.version = 1
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }
    }

    fun <T> inTransaction(block: () -> T): T {
        db.beginTransaction()
        try {
            val r = block()
            db.setTransactionSuccessful()
            return r
        } finally {
            db.endTransaction()
        }
    }

    fun replaceItem(item: Item) {
        val v = ContentValues()
        v.put("id", item.id)
        v.put("kind", item.kind)
        v.put("title", item.title)
        v.put("author", item.author)
        v.put("series", item.series)
        v.put("series_index", item.seriesIndex)
        v.put("headline", item.headline)
        v.put("status", item.status)
        v.put("progress", item.progress)
        v.put("total_seconds", item.totalSeconds)
        v.put("left_seconds", item.leftSeconds)
        v.put("last_open", item.lastOpen)
        v.put("estimated_minutes", item.estimatedMinutes)
        v.put("score", item.score)
        v.put("max_score", item.maxScore)
        v.put("high_score", item.highScore)
        v.put("rank", item.rank)
        v.put("path", item.path)
        v.put("cover_path", item.coverPath)
        v.put("finished_at", item.finishedAt)
        db.insertWithOnConflict("item", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /**
     * Moves a book to a new id: its KOReader checksum changed because its metadata was saved into the EPUB.
     * The days read are merged into the new id (the larger of the two for any day both have), and nothing is lost.
     */
    fun rekey(oldId: String, newId: String) {
        if (oldId == newId) return
        inTransaction {
            val oldDays = ArrayList<Pair<String, Long>>()
            db.rawQuery("SELECT day, seconds FROM day_time WHERE item_id = ?", arrayOf(oldId)).use { c ->
                while (c.moveToNext()) oldDays.add(c.getString(0) to c.getLong(1))
            }
            for ((day, seconds) in oldDays) setDayMax(newId, day, seconds)
            db.execSQL("DELETE FROM day_time WHERE item_id = ?", arrayOf<Any?>(oldId))
            val hasNew = db.rawQuery("SELECT 1 FROM item WHERE id = ?", arrayOf(newId)).use { it.moveToFirst() }
            if (hasNew) {
                db.execSQL("DELETE FROM item WHERE id = ?", arrayOf<Any?>(oldId))
            } else {
                db.execSQL("UPDATE item SET id = ? WHERE id = ?", arrayOf<Any?>(newId, oldId))
            }
        }
    }

    /** Keeps the larger of the old and new seconds, so a source that was reset never makes history shrink. */
    fun setDayMax(itemId: String, day: String, seconds: Long) {
        val v = ContentValues()
        v.put("item_id", itemId)
        v.put("day", day)
        v.put("seconds", seconds)
        db.insertWithOnConflict("day_time", null, v, SQLiteDatabase.CONFLICT_IGNORE)
        db.execSQL(
            "UPDATE day_time SET seconds = MAX(seconds, ?) WHERE item_id = ? AND day = ?",
            arrayOf<Any?>(seconds, itemId, day),
        )
    }

    fun allItems(): List<Item> {
        val out = ArrayList<Item>()
        db.rawQuery("SELECT $COLUMNS FROM item ORDER BY last_open DESC", null).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    /** Seconds read per day (yyyy-MM-dd), summed over every book and game, for days from [from] to [to]. */
    fun dayTotals(from: String, to: String): Map<String, Long> {
        val out = HashMap<String, Long>()
        db.rawQuery(
            "SELECT day, SUM(seconds) FROM day_time WHERE day >= ? AND day <= ? GROUP BY day",
            arrayOf(from, to),
        ).use { c -> while (c.moveToNext()) out[c.getString(0)] = c.getLong(1) }
        return out
    }

    fun item(id: String): Item? =
        db.rawQuery("SELECT $COLUMNS FROM item WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) read(c) else null
        }

    private fun read(c: Cursor): Item {
        fun str(i: Int): String? = if (c.isNull(i)) null else c.getString(i)
        fun dbl(i: Int): Double? = if (c.isNull(i)) null else c.getDouble(i)
        fun lng(i: Int): Long? = if (c.isNull(i)) null else c.getLong(i)
        fun int(i: Int): Int? = if (c.isNull(i)) null else c.getInt(i)
        return Item(
            id = c.getString(0),
            kind = c.getString(1),
            title = str(2),
            author = str(3),
            series = str(4),
            seriesIndex = dbl(5),
            headline = str(6),
            status = str(7),
            progress = dbl(8),
            totalSeconds = c.getLong(9),
            leftSeconds = lng(10),
            lastOpen = c.getLong(11),
            estimatedMinutes = int(12),
            score = int(13),
            maxScore = int(14),
            highScore = int(15),
            rank = str(16),
            path = str(17),
            coverPath = str(18),
            finishedAt = lng(19),
        )
    }

    override fun close() {
        db.close()
    }
}
