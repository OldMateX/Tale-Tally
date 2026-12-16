package io.github.oldmatex.taletally.logic

import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document
import org.w3c.dom.Element

/** Finds the cover picture inside an EPUB file (read only; the book is never changed). */
object EpubCover {

    fun find(file: File): ByteArray? = try {
        ZipFile(file).use { find(it) }
    } catch (e: Exception) {
        null
    }

    fun find(zip: ZipFile): ByteArray? {
        val container = read(zip, "META-INF/container.xml") ?: return null
        val containerDoc = parse(container) ?: return null
        val opfPath = elements(containerDoc, "rootfile").firstNotNullOfOrNull { it.getAttribute("full-path").takeIf { p -> p.isNotEmpty() } }
            ?: return null
        val opf = parse(read(zip, opfPath) ?: return null) ?: return null
        val baseDir = opfPath.substringBeforeLast('/', "")

        val items = elements(opf, "item")
        fun hrefOf(item: Element): String = item.getAttribute("href")

        // 1. <meta name="cover" content="item-id">
        val metaCoverId = elements(opf, "meta")
            .firstOrNull { it.getAttribute("name") == "cover" }?.getAttribute("content")
        var coverItem: Element? = metaCoverId?.let { id -> items.firstOrNull { it.getAttribute("id") == id } }
        // 2. EPUB 3: properties="cover-image"
        if (coverItem == null) {
            coverItem = items.firstOrNull { it.getAttribute("properties").split(' ').contains("cover-image") }
        }
        // 3. any image whose id or file name says "cover"
        if (coverItem == null) {
            coverItem = items.firstOrNull {
                it.getAttribute("media-type").startsWith("image/") &&
                    (it.getAttribute("id").contains("cover", ignoreCase = true) || hrefOf(it).contains("cover", ignoreCase = true))
            }
        }
        val href = coverItem?.let { hrefOf(it) }?.takeIf { it.isNotEmpty() } ?: return null
        return read(zip, resolve(baseDir, percentDecode(href)))
    }

    /** The book's own title and author(s) from the EPUB's metadata (either may be null). */
    fun meta(file: File): Pair<String?, String?> = try {
        ZipFile(file).use { zip ->
            val container = parse(read(zip, "META-INF/container.xml") ?: return@use null to null)
            val opfPath = container?.let { c ->
                elements(c, "rootfile").firstNotNullOfOrNull { it.getAttribute("full-path").takeIf { p -> p.isNotEmpty() } }
            }
            val opf = opfPath?.let { parse(read(zip, it) ?: return@use null to null) }
            if (opf == null) {
                null to null
            } else {
                fun text(e: Element) = e.textContent.trim().replace(Regex("\\s+"), " ")
                val title = elements(opf, "title").map { text(it) }.firstOrNull { it.isNotEmpty() }
                val authors = elements(opf, "creator").map { text(it) }.filter { it.isNotEmpty() }.distinct()
                title to authors.joinToString(", ").takeIf { it.isNotEmpty() }
            }
        }
    } catch (e: Exception) {
        null to null
    }

    private fun read(zip: ZipFile, name: String): ByteArray? {
        var entry = zip.getEntry(name)
        if (entry == null) {
            entry = zip.entries().asSequence().firstOrNull { it.name.equals(name, ignoreCase = true) }
        }
        if (entry == null || entry.size > 40_000_000L) return null
        return zip.getInputStream(entry).use { it.readBytes() }
    }

    private fun parse(bytes: ByteArray): Document? = try {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = false
        f.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    } catch (e: Exception) {
        null
    }

    /** All elements with this local name, whatever namespace prefix the file uses. */
    private fun elements(doc: Document, localName: String): List<Element> {
        val all = doc.getElementsByTagName("*")
        val out = ArrayList<Element>()
        for (n in 0 until all.length) {
            val e = all.item(n) as Element
            if (e.tagName.substringAfter(':') == localName) out.add(e)
        }
        return out
    }

    internal fun resolve(baseDir: String, href: String): String {
        val parts = ArrayList<String>()
        if (baseDir.isNotEmpty()) parts.addAll(baseDir.split('/'))
        for (seg in href.substringBefore('#').split('/')) {
            when (seg) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    internal fun percentDecode(s: String): String {
        if (!s.contains('%')) return s
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        val bytes = s.toByteArray(Charsets.UTF_8)
        while (i < bytes.size) {
            val b = bytes[i].toInt()
            if (b == '%'.code && i + 2 < bytes.size) {
                val hex = String(bytes, i + 1, 2, Charsets.US_ASCII).toIntOrNull(16)
                if (hex != null) {
                    out.write(hex)
                    i += 3
                    continue
                }
            }
            out.write(b)
            i++
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}
