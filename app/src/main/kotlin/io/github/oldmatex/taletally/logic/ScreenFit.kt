package io.github.oldmatex.taletally.logic

/**
 * Where a cover goes on a screen-sized screensaver. The cover is first scaled to fit the screen without
 * changing its shape. The shorter side may then be stretched by up to [MAX_STRETCH] (25%) to use more of the
 * screen, but never past the screen. Whatever is still empty is filled by the caller (black or white).
 */
object ScreenFit {

    /** Most a side may be stretched beyond the shape-preserving fit. */
    const val MAX_STRETCH = 1.25f

    class Place(val x: Int, val y: Int, val w: Int, val h: Int)

    fun place(imgW: Int, imgH: Int, screenW: Int, screenH: Int): Place {
        require(imgW > 0 && imgH > 0 && screenW > 0 && screenH > 0)
        val f = minOf(screenW.toFloat() / imgW, screenH.toFloat() / imgH)
        var w = imgW * f
        var h = imgH * f
        if (w >= screenW - 0.5f) {
            h = minOf(screenH.toFloat(), h * MAX_STRETCH) // the width fills the screen: the height may grow
        } else {
            w = minOf(screenW.toFloat(), w * MAX_STRETCH) // the height fills the screen: the width may grow
        }
        val pw = Math.round(w).coerceIn(1, screenW)
        val ph = Math.round(h).coerceIn(1, screenH)
        return Place((screenW - pw) / 2, (screenH - ph) / 2, pw, ph)
    }
}
