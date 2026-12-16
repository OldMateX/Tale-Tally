package io.github.oldmatex.taletally.logic

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream

/**
 * The e-ink picture: greyscale, normalise, Floyd-Steinberg dither, snap to 14 shades. This is the same method as
 * Fabularium-Eink's EinkCover (itself a copy of the ImageMagick line
 * `magick cover -colorspace Gray -normalize -dither FloydSteinberg -remap gray14.pgm`), so a cover made here
 * looks like one made there. Plain Kotlin, no Android classes.
 */
object Eink {

    /** The 14 shades: black, 12 greys 17 apart (34..221), white. */
    val PALETTE = intArrayOf(0, 34, 51, 68, 85, 102, 119, 136, 153, 170, 187, 204, 221, 255)

    private const val BLACK_CLIP = 0.02
    private const val WHITE_CLIP = 0.01

    /** [argb] is 0xAARRGGBB per pixel, row by row. Returns one palette value (0..255) per pixel. */
    fun toGray(argb: IntArray, w: Int, h: Int): ByteArray {
        val n = w * h
        require(argb.size == n) { "size mismatch" }
        val g = FloatArray(n)
        // 1. Greyscale: Rec. 709 weights on the sRGB values; transparency flattened onto white.
        for (i in 0 until n) {
            val p = argb[i]
            val a = ((p ushr 24) and 0xFF) / 255f
            val r = ((p shr 16) and 0xFF) * a + 255f * (1 - a)
            val gr = ((p shr 8) and 0xFF) * a + 255f * (1 - a)
            val b = (p and 0xFF) * a + 255f * (1 - a)
            g[i] = 0.2126f * r + 0.7152f * gr + 0.0722f * b
        }
        // 2. Normalise: darkest 2% -> black, brightest 1% -> white.
        val sorted = g.clone()
        sorted.sort()
        val black = sorted[(BLACK_CLIP * n).toInt()]
        val white = sorted[minOf(n - 1, ((1 - WHITE_CLIP) * n).toInt())]
        if (white - black > 1e-3f) {
            val scale = 255f / (white - black)
            for (i in 0 until n) g[i] = ((g[i] - black) * scale).coerceIn(0f, 255f)
        }
        // 3 + 4. Serpentine Floyd-Steinberg, each pixel snapped to the nearest shade.
        val out = ByteArray(n)
        for (y in 0 until h) {
            val ltr = y % 2 == 0
            val d = if (ltr) 1 else -1
            for (k in 0 until w) {
                val x = if (ltr) k else w - 1 - k
                val i = y * w + x
                val old = g[i]
                val q = nearest(old)
                out[i] = q.toByte()
                val err = old - q
                if (x + d in 0 until w) g[i + d] += err * 7f / 16f
                if (y + 1 < h) {
                    val below = i + w
                    if (x - d in 0 until w) g[below - d] += err * 3f / 16f
                    g[below] += err * 5f / 16f
                    if (x + d in 0 until w) g[below + d] += err * 1f / 16f
                }
            }
        }
        return out
    }

    private fun nearest(v: Float): Int {
        var best = PALETTE[0]
        var bestDist = Math.abs(v - best)
        for (i in 1 until PALETTE.size) {
            val dist = Math.abs(v - PALETTE[i])
            if (dist < bestDist) {
                bestDist = dist
                best = PALETTE[i]
            }
        }
        return best
    }

    /** 8-bit greyscale PNG (Android's own PNG writer can only make colour ones, three times bigger). */
    fun writeGrayPng(out: OutputStream, grey: ByteArray, w: Int, h: Int) {
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 0x1A, 10))
        val ihdr = ByteArrayOutputStream()
        writeInt(ihdr, w)
        writeInt(ihdr, h)
        ihdr.write(byteArrayOf(8, 0, 0, 0, 0))
        chunk(out, "IHDR", ihdr.toByteArray())
        val raw = ByteArrayOutputStream()
        DeflaterOutputStream(raw).use { z ->
            for (y in 0 until h) {
                z.write(0)
                z.write(grey, y * w, w)
            }
        }
        chunk(out, "IDAT", raw.toByteArray())
        chunk(out, "IEND", ByteArray(0))
    }

    private fun chunk(out: OutputStream, type: String, data: ByteArray) {
        val t = type.toByteArray(Charsets.US_ASCII)
        writeInt(out, data.size)
        out.write(t)
        out.write(data)
        val crc = CRC32()
        crc.update(t)
        crc.update(data)
        writeInt(out, crc.value.toInt())
    }

    private fun writeInt(out: OutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }
}
