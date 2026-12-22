package io.github.oldmatex.taletally.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import io.github.oldmatex.taletally.logic.Item
import io.github.oldmatex.taletally.logic.Lua
import io.github.oldmatex.taletally.logic.Lua.number
import io.github.oldmatex.taletally.logic.Lua.string
import io.github.oldmatex.taletally.logic.Rules
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

/**
 * Reads KOReader and Fabularium and brings Tale Tally's database up to date. It only ever reads the other apps'
 * files (it works on copies of their databases), so nothing of theirs can be damaged. Safe to run again at any time.
 */
class Importer(private val ctx: Context) {

    private val settings = Settings(ctx)

    class Report(val books: Int, val games: Int, val notes: List<String>)

    private class KoBook(
        val md5: String,
        var title: String?,
        var authors: String?,
        var series: String?,
        var lastOpen: Long,
        var pages: Int,
        var readPages: Int,
    ) {
        var seconds = 0L
        val days = HashMap<String, Long>()
    }

    private class Sidecar(
        val md5: String,
        val docPath: String?,
        val title: String?,
        val authors: String?,
        val series: String?,
        val seriesIndex: Double?,
        val percent: Double?,
        val status: String?,
        val docPages: Int?,
        val modified: Long,
        val customCover: File?,
    )

    private class FabGame(
        val dbId: Long,
        val ifid: String,
        val title: String?,
        val authors: String?,
        val headline: String?,
        val series: String?,
        val file: String?,
        val estimatedMinutes: Int?,
        val totalSeconds: Long,
        val lastOpen: Long,
        val score: Int?,
        val highScore: Int?,
        val maxScore: Int?,
        val rank: String?,
        val finishedAt: Long?,
    )

    fun run(store: Store): Report {
        val notes = ArrayList<String>()
        val items = ArrayList<Item>()
        val days = ArrayList<Triple<String, String, Long>>()
        val zone = ZoneId.systemDefault()
        applyChecksumChanges(store, notes)
        importKoreader(zone, items, days, notes)
        importFabularium(zone, items, days, notes)
        store.inTransaction {
            for (item in items) store.replaceItem(item)
            for ((id, day, seconds) in days) store.setDayMax(id, day, seconds)
        }
        return Report(items.count { it.isBook }, items.count { it.isGame }, notes)
    }

    /**
     * The KOReader patch's "Save to EPUB" changes a book's checksum (its id here is k:<checksum>) and leaves
     * "old<TAB>new<TAB>path" lines in Pictures/TTinbox/checksum-changes.txt (or the old TTinbox inside the Books folder). Move each book's records to its new id first, so
     * the import that follows finds them there instead of starting a second copy of the book.
     */
    private fun applyChecksumChanges(store: Store, notes: MutableList<String>) {
        val hex = Regex("[0-9a-f]{32}")
        var moved = 0
        for (dir in Covers.inboxDirs(ctx)) {
            val file = File(dir, "checksum-changes.txt")
            if (!file.isFile) continue
            try {
                for (line in file.readLines()) {
                    val parts = line.split('\t')
                    if (parts.size < 2) continue
                    val old = parts[0].trim().lowercase()
                    val new = parts[1].trim().lowercase()
                    if (!hex.matches(old) || !hex.matches(new)) continue
                    store.rekey("k:$old", "k:$new")
                    moved++
                }
                file.delete()
            } catch (e: IOException) {
                notes.add("Could not read ${file.path}: ${e.message}")
            }
        }
        if (moved > 0) notes.add("$moved book(s) saved to their EPUB with new metadata: records moved to the new checksum")
    }

    // ---------------------------------------------------------------- KOReader

    private fun importKoreader(zone: ZoneId, items: MutableList<Item>, days: MutableList<Triple<String, String, Long>>, notes: MutableList<String>) {
        val dir = File(settings.koreaderDir)
        val stats = File(dir, "settings/statistics.sqlite3")
        val books = LinkedHashMap<String, KoBook>()
        if (stats.isFile) {
            readKoreaderStats(stats, zone, books, notes)
        } else {
            notes.add("KOReader statistics not found: ${stats.path}")
        }
        val sidecars = findSidecars(listOf(File(settings.booksDir), File(dir, "docsettings"), File(dir, "hashdocsettings")))
        if (sidecars.isEmpty()) notes.add("No KOReader book folders (.sdr) found under ${settings.booksDir}")

        val md5s = LinkedHashSet<String>()
        md5s.addAll(books.keys)
        md5s.addAll(sidecars.keys)
        for (md5 in md5s) {
            val st = books[md5]
            val sc = sidecars[md5]
            val progress = if (sc?.status == "complete") 1.0 else sc?.percent
            val seconds = st?.seconds ?: 0L
            val pages = st?.pages?.takeIf { it > 0 } ?: sc?.docPages
            val id = "k:$md5"
            items.add(
                Item(
                    id = id,
                    kind = Item.KIND_BOOK,
                    title = sc?.title ?: st?.title,
                    author = sc?.authors ?: st?.authors,
                    series = sc?.series ?: st?.series,
                    seriesIndex = sc?.seriesIndex,
                    headline = null,
                    status = sc?.status,
                    progress = progress,
                    totalSeconds = seconds,
                    leftSeconds = Rules.bookSecondsLeft(progress, pages, seconds, st?.readPages),
                    lastOpen = st?.lastOpen ?: sc?.modified ?: 0L,
                    estimatedMinutes = null,
                    score = null,
                    maxScore = null,
                    highScore = null,
                    rank = null,
                    path = sc?.docPath,
                    coverPath = sc?.customCover?.path,
                    finishedAt = if (sc?.status == "complete" && sc.modified > 0) sc.modified else null,
                ),
            )
            st?.days?.forEach { (day, secs) -> days.add(Triple(id, day, secs)) }
        }
    }

    private fun readKoreaderStats(stats: File, zone: ZoneId, books: MutableMap<String, KoBook>, notes: MutableList<String>) {
        val copy = copyDb(stats, "ko")
        if (copy == null) {
            notes.add("Could not copy KOReader statistics")
            return
        }
        var db: SQLiteDatabase? = null
        try {
            db = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE)
            val byId = HashMap<Long, KoBook>()
            db.rawQuery("SELECT id, title, authors, series, md5, last_open, pages, total_read_pages FROM book", null).use { c ->
                while (c.moveToNext()) {
                    val md5 = c.getString(4)?.trim().orEmpty()
                    if (md5.isEmpty()) continue
                    val lastOpen = c.getLong(5)
                    var book = books[md5]
                    if (book == null) {
                        book = KoBook(md5, clean(c.getString(1)), clean(c.getString(2)), clean(c.getString(3)), lastOpen, c.getInt(6), c.getInt(7))
                        books[md5] = book
                    } else {
                        // The same book can have two rows (for example after a title was edited): the newer one names it.
                        if (lastOpen >= book.lastOpen) {
                            book.title = clean(c.getString(1)) ?: book.title
                            book.authors = clean(c.getString(2)) ?: book.authors
                            book.series = clean(c.getString(3)) ?: book.series
                        }
                        book.lastOpen = maxOf(book.lastOpen, lastOpen)
                        book.pages = maxOf(book.pages, c.getInt(6))
                        book.readPages = maxOf(book.readPages, c.getInt(7))
                    }
                    byId[c.getLong(0)] = book
                }
            }
            db.rawQuery("SELECT id_book, start_time, duration FROM page_stat_data", null).use { c ->
                while (c.moveToNext()) {
                    val book = byId[c.getLong(0)] ?: continue
                    val duration = c.getLong(2)
                    if (duration <= 0) continue
                    book.seconds += duration
                    val day = Rules.dayKey(c.getLong(1), zone)
                    book.days[day] = (book.days[day] ?: 0L) + duration
                }
            }
        } catch (e: RuntimeException) {
            notes.add("KOReader statistics could not be read: ${e.message}")
        } finally {
            db?.close()
        }
    }

    /** Title and authors as the book's KOReader folder (.sdr) has them, edits included; null if it has none. */
    fun sidecarNames(sdr: File): Pair<String?, String?>? = readSidecar(sdr)?.let { it.title to it.authors }

    private fun findSidecars(roots: List<File>): Map<String, Sidecar> {
        val out = HashMap<String, Sidecar>()
        for (root in roots) walk(root, 0, out)
        return out
    }

    private fun walk(dir: File, depth: Int, out: MutableMap<String, Sidecar>) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (!child.isDirectory) continue
            if (child.name.endsWith(".sdr")) {
                readSidecar(child)?.let { out[it.md5] = it }
            } else if (depth < 8 && !child.name.startsWith(".") && child.name != "Android") {
                walk(child, depth + 1, out)
            }
        }
    }

    private fun readSidecar(dir: File): Sidecar? {
        val files = dir.listFiles() ?: return null
        val meta = files
            .filter { it.isFile && it.name.startsWith("metadata.") && it.name.endsWith(".lua") }
            .maxByOrNull { it.lastModified() } ?: return null
        val t = try {
            Lua.parse(meta.readText())
        } catch (e: Exception) {
            return null
        }
        val md5 = t.string("partial_md5_checksum") ?: return null
        // The book information you edit in KOReader is kept in custom_metadata.lua. The edited values are in
        // "custom_props"; its "doc_props" only keeps the ORIGINAL values (so KOReader can restore them), so those
        // must not be used. An edited value wins over the book file's own (metadata.*.lua "doc_props").
        val custom = files.firstOrNull { it.name == "custom_metadata.lua" }?.let {
            try {
                Lua.parse(it.readText())
            } catch (e: Exception) {
                null
            }
        }
        fun text(key: String): String? = clean(custom?.string("custom_props", key) ?: t.string("doc_props", key))
        val series = text("series")
        val index = looseNumber(custom?.at("custom_props", "series_index"))
            ?: looseNumber(t.at("doc_props", "series_index"))
        val authors = (custom?.string("custom_props", "authors") ?: t.string("doc_props", "authors"))
            ?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }?.joinToString(", ")?.takeIf { it.isNotEmpty() }
        return Sidecar(
            md5 = md5,
            docPath = t.string("doc_path"),
            title = text("title"),
            authors = authors,
            series = series,
            seriesIndex = index,
            percent = t.number("percent_finished"),
            status = t.string("summary", "status"),
            docPages = t.number("doc_pages")?.toInt(),
            modified = parseDay(t.string("summary", "modified")),
            // KOReader saves a picked cover as cover.<ext> in the .sdr (cover.orig.<ext> is only a backup).
            customCover = files.firstOrNull { it.isFile && it.name.substringBeforeLast('.', "") == "cover" },
        )
    }

    private fun Map<*, *>.at(vararg path: Any): Any? = with(Lua) { this@at.at(*path) }

    private fun looseNumber(v: Any?): Double? = when (v) {
        is Long -> v.toDouble()
        is Double -> v
        is String -> v.trim().toDoubleOrNull()
        else -> null
    }

    private fun parseDay(s: String?): Long = try {
        if (s == null) 0L else LocalDate.parse(s.trim()).atTime(12, 0).atZone(ZoneId.systemDefault()).toEpochSecond()
    } catch (e: Exception) {
        0L
    }

    // ------------------------------------------------------------- Fabularium

    private fun importFabularium(zone: ZoneId, items: MutableList<Item>, days: MutableList<Triple<String, String, Long>>, notes: MutableList<String>) {
        val dir = File(settings.fabDir)
        val stats = File(dir, "statistics.sqlite3")
        if (!stats.isFile) {
            notes.add("Fabularium statistics not found: ${stats.path}")
            return
        }
        val copy = copyDb(stats, "fab")
        if (copy == null) {
            notes.add("Could not copy Fabularium statistics")
            return
        }
        val folders = HashMap<String, File>()
        File(dir, "GameData").listFiles()?.forEach { if (it.isDirectory) folders[it.name.lowercase()] = it }

        var db: SQLiteDatabase? = null
        try {
            db = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE)
            val games = ArrayList<FabGame>()
            db.rawQuery("SELECT * FROM game", null).use { c ->
                fun idx(n: String) = c.getColumnIndex(n)
                fun str(n: String): String? = idx(n).let { i -> if (i < 0 || c.isNull(i)) null else clean(c.getString(i)) }
                fun lng(n: String): Long? = idx(n).let { i -> if (i < 0 || c.isNull(i)) null else c.getLong(i) }
                while (c.moveToNext()) {
                    val ifid = str("ifid") ?: continue
                    games.add(
                        FabGame(
                            dbId = lng("id") ?: continue,
                            ifid = ifid,
                            title = str("title"),
                            authors = str("authors"),
                            headline = str("headline"),
                            series = str("series"),
                            file = str("file"),
                            estimatedMinutes = lng("estimated_minutes")?.toInt(),
                            totalSeconds = lng("total_play_time") ?: 0L,
                            lastOpen = lng("last_open") ?: 0L,
                            score = lng("score")?.toInt(),
                            highScore = lng("high_score")?.toInt(),
                            maxScore = lng("max_score")?.toInt(),
                            rank = str("rank"),
                            finishedAt = lng("finished_at"),
                        ),
                    )
                }
            }
            val byDbId = games.associateBy { it.dbId }
            val perDay = HashMap<Pair<Long, String>, Long>()
            db.rawQuery("SELECT id_game, start_time, duration FROM play_session", null).use { c ->
                while (c.moveToNext()) {
                    val g = byDbId[c.getLong(0)] ?: continue
                    val duration = c.getLong(2)
                    if (duration <= 0) continue
                    val key = Pair(g.dbId, Rules.dayKey(c.getLong(1), zone))
                    perDay[key] = (perDay[key] ?: 0L) + duration
                }
            }
            for (g in games) {
                val folder = g.file?.let { folders[it.lowercase()] }
                // What you edit by hand in info.ini [metadata] is the freshest, so it is read again here.
                val ini = folder?.let { readIni(File(it, "info.ini"), "metadata") } ?: emptyMap()
                val estimate = ini["estimated_minutes"]?.trim()?.toIntOrNull() ?: g.estimatedMinutes
                val cover = folder?.let { f ->
                    listOf("cover.png", "cover.jpg", "cover.jpeg").map { File(f, it) }.firstOrNull { it.isFile }
                }
                val id = "f:${g.ifid}"
                items.add(
                    Item(
                        id = id,
                        kind = Item.KIND_GAME,
                        title = clean(ini["title"]) ?: g.title ?: g.file,
                        author = clean(ini["author"]) ?: g.authors,
                        series = clean(ini["series"]) ?: g.series,
                        seriesIndex = null,
                        headline = clean(ini["headline"]) ?: g.headline,
                        status = if (g.finishedAt != null) "complete" else null,
                        progress = Rules.gameProgress(g.score, g.maxScore, g.totalSeconds, estimate),
                        totalSeconds = g.totalSeconds,
                        leftSeconds = Rules.gameSecondsLeft(estimate, g.totalSeconds),
                        lastOpen = g.lastOpen,
                        estimatedMinutes = estimate,
                        score = g.score,
                        maxScore = g.maxScore,
                        highScore = g.highScore,
                        rank = g.rank,
                        path = null,
                        coverPath = cover?.path,
                        finishedAt = g.finishedAt,
                    ),
                )
            }
            for ((key, seconds) in perDay) {
                val g = byDbId[key.first] ?: continue
                days.add(Triple("f:${g.ifid}", key.second, seconds))
            }
        } catch (e: RuntimeException) {
            notes.add("Fabularium statistics could not be read: ${e.message}")
        } finally {
            db?.close()
        }
    }

    /** Reads one [section] of an .ini file as key to value. Lines starting with # are comments. */
    private fun readIni(file: File, section: String): Map<String, String> {
        val out = HashMap<String, String>()
        if (!file.isFile) return out
        var current = ""
        try {
            for (raw in file.readLines()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                if (line.startsWith("[") && line.endsWith("]")) {
                    current = line.substring(1, line.length - 1).lowercase()
                } else if (current == section) {
                    val eq = line.indexOf('=')
                    if (eq > 0) out[line.substring(0, eq).trim().lowercase()] = line.substring(eq + 1).trim().replace("\\n", "\n")
                }
            }
        } catch (e: IOException) {
            // unreadable: ignore, the database copy still has the values
        }
        return out
    }

    // ----------------------------------------------------------------- common

    /**
     * Copies a database together with its -wal and -shm files (KOReader keeps recent reading in the -wal file),
     * so the original is never opened, locked or changed.
     */
    private fun copyDb(src: File, tag: String): File? = try {
        val dir = File(ctx.cacheDir, "import-$tag")
        dir.deleteRecursively()
        dir.mkdirs()
        val dst = File(dir, src.name)
        src.copyTo(dst, overwrite = true)
        for (suffix in listOf("-wal", "-shm")) {
            val extra = File(src.path + suffix)
            if (extra.isFile) extra.copyTo(File(dir, src.name + suffix), overwrite = true)
        }
        dst
    } catch (e: IOException) {
        null
    }

    private fun clean(s: String?): String? {
        val t = s?.trim()
        return if (t.isNullOrEmpty() || t == "N/A") null else t
    }
}
