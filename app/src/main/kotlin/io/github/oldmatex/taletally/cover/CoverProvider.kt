package io.github.oldmatex.taletally.cover

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import io.github.oldmatex.taletally.logic.Dither
import io.github.oldmatex.taletally.logic.EpubCover
import io.github.oldmatex.taletally.logic.Item
import io.github.oldmatex.taletally.logic.Rules
import io.github.oldmatex.taletally.data.Settings as TaleSettings
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Gives the cover for a book or game. A cover is made once, then kept; the saved picture is tagged with the
 * source file's size and time, the box size, the mode and the dithering version, so a changed cover or a
 * changed setting makes a new one and everything else is reused.
 *
 * E-ink mode OFF: the colour cover, only scaled.
 * E-ink mode ON: the cover-eink picture next to the cover (only scaled, it is already made for e-ink), or, when
 * there is none or it is older than the cover, a black-and-white version made here.
 */
object CoverProvider {

    /** Source order: a cover you picked in KOReader (or the game's cover.png), then the picture inside the EPUB. */
    fun get(ctx: Context, item: Item, boxW: Int, boxH: Int): Bitmap? {
        if (boxW < 16 || boxH < 16) return null
        val colour = sourceFile(item) ?: return null
        val eink = TaleSettings(ctx).einkMode
        val einkFile = if (eink) einkSibling(item, colour) else null
        val source = einkFile ?: colour
        val mode = if (einkFile != null) "G" else if (eink) "D" else "C"
        val key = sha1("${item.id}|${source.path}|${source.length()}|${source.lastModified()}|${Dither.VERSION}|$mode|${boxW}x$boxH")
        val dir = File(ctx.cacheDir, "covers")
        dir.mkdirs()
        val cached = File(dir, "$key.png")
        if (cached.isFile) {
            BitmapFactory.decodeFile(cached.path)?.let { return it }
        }
        val bytes = try {
            if (source.name.endsWith(".epub", ignoreCase = true)) EpubCover.find(source) else source.readBytes()
        } catch (e: IOException) {
            null
        } ?: return null
        val bmp = make(bytes, boxW, boxH, dither = mode == "D") ?: return null
        try {
            FileOutputStream(cached).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: IOException) {
            // not cached: it will be made again next time
        }
        return bmp
    }

    private fun sourceFile(item: Item): File? {
        item.coverPath?.let { p -> File(p).takeIf { it.isFile }?.let { return it } }
        item.path?.let { p -> File(p).takeIf { it.isFile && it.name.endsWith(".epub", ignoreCase = true) }?.let { return it } }
        return null
    }

    /** cover-eink.png / .jpg next to the cover file (same folder), if it is not older than the cover. */
    private fun einkSibling(item: Item, colour: File): File? {
        val picked = item.coverPath?.let { File(it) } ?: return null
        if (picked.path != colour.path) return null // the cover comes from inside the EPUB: nothing sits next to it
        val dir = colour.parentFile ?: return null
        return listOf("png", "jpg", "jpeg", "webp").map { File(dir, "cover-eink.$it") }
            .firstOrNull { it.isFile && it.lastModified() >= colour.lastModified() }
    }

    private fun make(bytes: ByteArray, boxW: Int, boxH: Int, dither: Boolean): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val plan = Rules.coverPlan(bounds.outWidth, bounds.outHeight, boxW, boxH)

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= plan.outW * 2 && bounds.outHeight / (sample * 2) >= plan.outH * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null

        val scaled = Bitmap.createBitmap(plan.outW, plan.outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(scaled)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        if (plan.cropToFill) {
            val scale = maxOf(plan.outW.toFloat() / src.width, plan.outH.toFloat() / src.height)
            val w = src.width * scale
            val h = src.height * scale
            canvas.save()
            canvas.translate((plan.outW - w) / 2f, (plan.outH - h) / 2f)
            canvas.scale(scale, scale)
            canvas.drawBitmap(src, 0f, 0f, paint)
            canvas.restore()
        } else {
            canvas.save()
            canvas.scale(plan.outW.toFloat() / src.width, plan.outH.toFloat() / src.height)
            canvas.drawBitmap(src, 0f, 0f, paint)
            canvas.restore()
        }
        src.recycle()
        if (!dither) return scaled // colour cover, or an e-ink cover that is already made for the screen

        val w = plan.outW
        val h = plan.outH
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        val gray = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = Color.alpha(p) / 255f
            val lum = 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)
            gray[i] = (lum * a + 255f * (1f - a)).toInt().coerceIn(0, 255)
        }
        scaled.recycle()
        val black = Dither.toBlackWhite(gray, w, h)
        for (i in pixels.indices) pixels[i] = if (black[i]) Color.BLACK else Color.WHITE
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
