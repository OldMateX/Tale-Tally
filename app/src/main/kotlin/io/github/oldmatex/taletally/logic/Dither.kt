package io.github.oldmatex.taletally.logic

/** Turns a grey picture into pure black and white (Floyd-Steinberg error diffusion). */
object Dither {

    /** Bump this when the algorithm changes: every cached cover is then made again, and nothing else. */
    const val VERSION = 1

    /**
     * [gray] holds one 0..255 brightness per pixel, row by row. The result has true where the pixel is black.
     * The brightness range is first stretched so a washed-out cover still uses the full black-to-white range.
     */
    fun toBlackWhite(gray: IntArray, w: Int, h: Int): BooleanArray {
        require(gray.size == w * h) { "size mismatch" }
        val hist = IntArray(256)
        for (g in gray) hist[g.coerceIn(0, 255)]++
        val total = gray.size
        val lowCut = total / 100
        var acc = 0
        var lo = 0
        while (lo < 255) {
            acc += hist[lo]
            if (acc > lowCut) break
            lo++
        }
        acc = 0
        var hi = 255
        while (hi > 0) {
            acc += hist[hi]
            if (acc > lowCut) break
            hi--
        }
        val range = if (hi - lo < 16) 255f else (hi - lo).toFloat()
        val base = if (hi - lo < 16) 0f else lo.toFloat()

        val buf = FloatArray(total)
        for (i in 0 until total) buf[i] = ((gray[i] - base) / range * 255f).coerceIn(0f, 255f)

        val black = BooleanArray(total)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val old = buf[idx]
                val isWhite = old >= 127.5f
                black[idx] = !isWhite
                val err = old - (if (isWhite) 255f else 0f)
                if (x + 1 < w) buf[idx + 1] += err * 7f / 16f
                if (y + 1 < h) {
                    if (x > 0) buf[idx + w - 1] += err * 3f / 16f
                    buf[idx + w] += err * 5f / 16f
                    if (x + 1 < w) buf[idx + w + 1] += err * 1f / 16f
                }
            }
        }
        return black
    }
}
