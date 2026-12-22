package io.github.oldmatex.taletally.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import io.github.oldmatex.taletally.logic.Eink
import io.github.oldmatex.taletally.logic.EpubCover
import io.github.oldmatex.taletally.logic.Item
import io.github.oldmatex.taletally.logic.ScreenFit
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Makes the extra pictures for the books in the Books folder:
 *  - cover-eink.png in each book's .sdr folder (the e-ink version of its cover), and
 *  - one screensaver picture per book in the screensaver folder you choose, named "Title -- Author.png".
 * Nothing is ever changed in a book or in the cover KOReader uses. Slow work: call from a background thread.
 */
object Covers {

    const val SCREENSAVERS = "screensavers"
    private const val INDEX = ".taletally-screensavers.tsv"
    private const val EINK_COVER = "cover-eink.png"
    private const val SIGNATURE_VERSION = 1

    class Result {
        var made = 0
        var skipped = 0
        var failed = 0
        override fun toString() = "made $made, already up to date or no cover $skipped, failed $failed"
    }

    fun interface Progress {
        fun update(done: Int, total: Int)
    }

    /** One book file, and its KOReader folder (<name>.sdr next to it) if it has one. */
    class Book(val epub: File, val sdr: File?) {
        /** The cover picked in KOReader: cover.<ext> (cover.orig.<ext> is only a backup). */
        val cover: File? by lazy {
            sdr?.listFiles()?.firstOrNull { it.isFile && it.name.substringBeforeLast('.', "") == "cover" }
        }

        fun sourceBytes(): ByteArray? = try {
            cover?.readBytes() ?: EpubCover.find(epub)
        } catch (e: IOException) {
            null
        }

        fun sourceTime(): Long = cover?.lastModified() ?: epub.lastModified()
    }

    fun findBooks(booksDir: File): List<Book> {
        val out = ArrayList<Book>()
        fun walk(dir: File, depth: Int) {
            val kids = dir.listFiles()?.sortedBy { it.name.lowercase() } ?: return
            for (k in kids) {
                if (k.isDirectory) {
                    val skip = k.name.startsWith(".") || k.name.endsWith(".sdr") ||
                        (depth == 0 && k.name.equals(SCREENSAVERS, ignoreCase = true))
                    if (!skip && depth < 8) walk(k, depth + 1)
                } else if (k.name.endsWith(".epub", ignoreCase = true)) {
                    out.add(Book(k, File(dir, k.nameWithoutExtension + ".sdr").takeIf { it.isDirectory }))
                }
            }
        }
        walk(booksDir, 0)
        return out
    }

    // ------------------------------------------------------------ e-ink covers

    /** cover-eink.png in the .sdr of every book that has one. Up-to-date ones are skipped. */
    fun makeEinkCovers(ctx: Context, progress: Progress? = null): Result {
        val r = Result()
        val books = findBooks(File(Settings(ctx).booksDir)).filter { it.sdr != null }
        for ((i, b) in books.withIndex()) {
            val dst = File(b.sdr, EINK_COVER)
            if (dst.isFile && dst.lastModified() >= b.sourceTime()) {
                r.skipped++
            } else {
                val bytes = b.sourceBytes()
                if (bytes == null) {
                    r.skipped++ // the book has no cover at all
                } else if (writeEink(bytes, dst)) {
                    r.made++
                } else {
                    r.failed++
                }
            }
            progress?.update(i + 1, books.size)
        }
        return r
    }

    private fun writeEink(bytes: ByteArray, dst: File): Boolean {
        val bmp = decode(bytes, 4096) ?: return false
        return try {
            val w = bmp.width
            val h = bmp.height
            val argb = IntArray(w * h)
            bmp.getPixels(argb, 0, w, 0, 0, w, h)
            bmp.recycle()
            val grey = Eink.toGray(argb, w, h)
            writeAtomically(dst) { Eink.writeGrayPng(it, grey, w, h) }
        } catch (e: OutOfMemoryError) {
            false
        }
    }

    // ------------------------------------------------------------ screensavers

    /**
     * One picture per book in the screensaver folder chosen in Settings, sized to the screen ([screenW] x [screenH]). Books whose
     * pictures are already made (same book, cover, title/author and settings) are skipped.
     */
    fun makeScreensavers(ctx: Context, screenW: Int, screenH: Int, progress: Progress? = null): Result {
        val r = Result()
        val settings = Settings(ctx)
        val booksDir = File(settings.booksDir)
        val outDir = settings.screensaverOutDir()
        if (!outDir.isDirectory && !outDir.mkdirs()) {
            r.failed++
            return r
        }
        val eink = settings.einkMode
        val white = settings.fillWhite
        val signature = "$SIGNATURE_VERSION|${screenW}x$screenH|${if (white) "white" else "black"}|${if (eink) "eink" else "colour"}"
        val indexFile = File(outDir, INDEX)
        // A run that was cut off may have left half-written pictures behind: remove them.
        outDir.listFiles { f -> f.name.endsWith(".png.tmp") }?.forEach { it.delete() }
        val old = readIndex(indexFile)
        val fresh = LinkedHashMap<String, Pair<String, String>>() // book path -> (stamp, file name)
        val importer = Importer(ctx)
        val used = HashSet<String>()
        val books = findBooks(booksDir)
        for ((i, b) in books.withIndex()) {
            val stamp = signature + "|" + stampOf(b)
            val before = old[b.epub.path]
            if (before != null && before.first == stamp && File(outDir, before.second).isFile && used.add(before.second.lowercase())) {
                fresh[b.epub.path] = before
                r.skipped++
            } else {
                var name = uniqueName(displayName(importer, b), used)
                val dst = File(outDir, "$name.png")
                val bytes = b.sourceBytes()
                if (bytes == null) {
                    used.remove(name.lowercase())
                    r.skipped++ // no cover to make a picture from
                } else if (render(bytes, screenW, screenH, white, eink, dst)) {
                    if (before != null && before.second != "$name.png") File(outDir, before.second).delete() // title or author changed
                    fresh[b.epub.path] = stamp to "$name.png"
                    appendIndex(indexFile, b.epub.path, stamp, "$name.png") // saved now, so a cut-off run keeps its progress
                    r.made++
                } else {
                    used.remove(name.lowercase())
                    r.failed++
                }
            }
            progress?.update(i + 1, books.size)
        }
        writeIndex(File(outDir, INDEX), fresh)
        return r
    }

    // ------------------------------------------------------------ current book

    /**
     * Saves the screensaver picture of [item] (the book read last) as one file, at the place and under the name chosen in
     * Settings, so a device can use that one file as its screensaver. Rewritten only when the book, its cover or a setting
     * changed. Returns true if the file was (re)written.
     */
    fun makeCurrentBook(ctx: Context, item: Item?, screenW: Int, screenH: Int): Boolean {
        val settings = Settings(ctx)
        if (item == null || !settings.currentBookOn) return false
        val book = bookOf(settings, item) ?: return false
        val dst = settings.currentBookFile()
        val white = settings.fillWhite
        val eink = settings.einkMode
        val stamp = "$SIGNATURE_VERSION|${screenW}x$screenH|${if (white) "white" else "black"}|${if (eink) "eink" else "colour"}|" +
            "${book.epub.path}|${stampOf(book)}|${dst.path}"
        if (stamp == settings.currentBookStamp && dst.isFile) return false
        val dir = dst.parentFile ?: return false
        if (!dir.isDirectory && !dir.mkdirs()) return false
        val bytes = book.sourceBytes() ?: return false // no cover picture: leave the old file as it is
        if (!render(bytes, screenW, screenH, white, eink, dst)) return false
        settings.currentBookStamp = stamp
        return true
    }

    /** The book file of an item: its saved path, or failing that a book of the same file name in the Books folder. */
    private fun bookOf(settings: Settings, item: Item): Book? {
        val path = item.path ?: return null
        val direct = File(path)
        fun make(f: File) = Book(f, File(f.parentFile, f.nameWithoutExtension + ".sdr").takeIf { it.isDirectory })
        if (direct.isFile) return make(direct)
        return findBooks(File(settings.booksDir)).firstOrNull { it.epub.name.equals(direct.name, ignoreCase = true) }
    }

    /** The screen size in pixels, portrait way round (the same as the screensavers made from the app). */
    fun screenPixels(ctx: Context): Pair<Int, Int> {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
        val (a, b) = if (android.os.Build.VERSION.SDK_INT >= 30) {
            val r = wm.maximumWindowMetrics.bounds
            r.width() to r.height()
        } else {
            val m = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
        return minOf(a, b) to maxOf(a, b)
    }

    const val INBOX = Settings.INBOX
    private val PICTURES = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif", "heic", "heif")

    /** The folder pictures go in (the KOReader patch saves there too): Pictures/TTinbox on the main storage. */
    fun inboxDir(ctx: Context): File = Settings(ctx).inboxDir()

    /** Every inbox to read: the current one, then the old one inside the Books folder if it is still there. */
    fun inboxDirs(ctx: Context): List<File> {
        val s = Settings(ctx)
        return listOf(s.inboxDir(), s.oldInboxDir()).distinctBy { it.absolutePath }
    }

    /**
     * Turns every picture in the inbox (sent from KOReader, or dropped in by you) into a screensaver in the screensaver
     * folder, keeping the name it has, then removes it from the inbox. A picture that cannot be read stays.
     */
    fun convertInbox(ctx: Context, screenW: Int, screenH: Int): Result {
        val r = Result()
        val inbox = inboxDir(ctx)
        if (!inbox.exists()) inbox.mkdirs() // so there is a folder to drop pictures in
        val files = inboxDirs(ctx)
            .flatMap { d -> d.listFiles { f -> f.isFile && f.extension.lowercase() in PICTURES }?.toList() ?: emptyList() }
            .sortedBy { it.name }
        if (files.isEmpty()) return r
        val settings = Settings(ctx)
        val outDir = settings.screensaverOutDir()
        if (!outDir.isDirectory && !outDir.mkdirs()) {
            r.failed += files.size
            return r
        }
        for (f in files) {
            val base = fileSafe(f.nameWithoutExtension).ifEmpty { "Image" }
            var name = base
            var n = 2
            while (File(outDir, "$name.png").exists()) name = "$base ($n)".also { n++ }
            val bytes = try { f.readBytes() } catch (e: IOException) { null }
            if (bytes != null && render(bytes, screenW, screenH, settings.fillWhite, settings.einkMode, File(outDir, "$name.png"))) {
                f.delete()
                r.made++
            } else {
                r.failed++
            }
        }
        return r
    }

    /** What decides the picture: the book file, its cover, and the title/author files. Same text = nothing to redo. */
    private fun stampOf(b: Book): String {
        val sdrFiles = b.sdr?.listFiles()
        val meta = sdrFiles?.filter { it.isFile && (it.name == "custom_metadata.lua" || (it.name.startsWith("metadata.") && it.name.endsWith(".lua"))) }
            ?.joinToString(",") { "${it.name}:${it.lastModified()}" } ?: "-"
        val cover = b.cover?.let { "${it.name}:${it.length()}:${it.lastModified()}" } ?: "-"
        return "${b.epub.length()}:${b.epub.lastModified()}|$cover|$meta"
    }

    /** "Title -- Author": from the book's .sdr, then the book's own metadata; the file name if there is no title. */
    private fun displayName(importer: Importer, b: Book): String {
        val sc = b.sdr?.let { importer.sidecarNames(it) }
        var title = sc?.first
        var author = sc?.second
        if (title == null || author == null) {
            val m = EpubCover.meta(b.epub)
            if (title == null) title = m.first
            if (author == null) author = m.second
        }
        val t = title ?: b.epub.nameWithoutExtension
        val raw = if (author != null) "$t -- $author" else t
        return fileSafe(raw).ifEmpty { fileSafe(b.epub.nameWithoutExtension).ifEmpty { "Book" } }
    }

    private fun fileSafe(s: String): String =
        s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "").replace(Regex("\\s+"), " ").trim().trimEnd('.').take(150).trim()

    private fun uniqueName(base: String, used: MutableSet<String>): String {
        var name = base
        var n = 2
        while (!used.add(name.lowercase())) name = "$base ($n)".also { n++ }
        return name
    }

    private fun render(bytes: ByteArray, w: Int, h: Int, white: Boolean, eink: Boolean, dst: File): Boolean {
        val src = decode(bytes, maxOf(w, h) * 2) ?: return false
        return try {
            val p = ScreenFit.place(src.width, src.height, w, h)
            val art = Bitmap.createScaledBitmap(src, p.w, p.h, true)
            val fill = if (white) Color.WHITE else Color.BLACK
            if (eink) {
                val argb = IntArray(p.w * p.h)
                art.getPixels(argb, 0, p.w, 0, 0, p.w, p.h)
                val grey = Eink.toGray(argb, p.w, p.h)
                val full = ByteArray(w * h)
                java.util.Arrays.fill(full, (if (white) 255 else 0).toByte())
                for (y in 0 until p.h) System.arraycopy(grey, y * p.w, full, (p.y + y) * w + p.x, p.w)
                writeAtomically(dst) { Eink.writeGrayPng(it, full, w, h) }
            } else {
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                canvas.drawColor(fill)
                canvas.drawBitmap(art, p.x.toFloat(), p.y.toFloat(), null)
                val ok = writeAtomically(dst) { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                out.recycle()
                ok
            }
        } catch (e: OutOfMemoryError) {
            false
        } finally {
            src.recycle()
        }
    }

    // ------------------------------------------------------------ helpers

    /** Decoded at the biggest size that is not above [cap] on its longest side (halving when needed). */
    private fun decode(bytes: ByteArray, cap: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > cap) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /** Written to a temporary file first, so a half-written picture is never left behind. */
    private fun writeAtomically(dst: File, write: (java.io.OutputStream) -> Unit): Boolean {
        val tmp = File(dst.parentFile, dst.name + ".tmp")
        return try {
            BufferedOutputStream(FileOutputStream(tmp)).use { write(it) }
            dst.delete()
            tmp.renameTo(dst)
        } catch (e: IOException) {
            tmp.delete()
            false
        } catch (e: SecurityException) {
            tmp.delete()
            false
        }
    }

    private fun readIndex(f: File): Map<String, Pair<String, String>> {
        val out = HashMap<String, Pair<String, String>>()
        try {
            if (f.isFile) {
                for (line in f.readLines()) {
                    val parts = line.split('\t')
                    if (parts.size == 3) out[parts[0]] = parts[1] to parts[2] // a later line for the same book wins
                }
            }
        } catch (e: IOException) {
            // an unreadable list just means everything is checked again
        }
        return out
    }

    /** One finished book added to the list at once (the list is tidied up at the end of a complete run). */
    private fun appendIndex(f: File, book: String, stamp: String, name: String) {
        try {
            f.appendText("$book\t$stamp\t$name\n")
        } catch (e: IOException) {
            // not saved: this book is made again next time
        }
    }

    private fun writeIndex(f: File, entries: Map<String, Pair<String, String>>) {
        try {
            f.writeText(entries.entries.joinToString("\n") { "${it.key}\t${it.value.first}\t${it.value.second}" })
        } catch (e: IOException) {
            // not saved: the next run checks everything again
        }
    }
}
