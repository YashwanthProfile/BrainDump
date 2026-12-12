package app.braindump.data

/** A crop of a photo, as fractions of its width and height (0 = left/top edge, 1 = right/bottom edge). */
data class CropRect(val l: Float, val t: Float, val r: Float, val b: Float) {
    val width get() = r - l
    val height get() = b - t

    companion object {
        val Full = CropRect(0f, 0f, 1f, 1f)
        const val MIN = 0.1f

        /**
         * The biggest centred crop with [ratio] (width ÷ height in pixels) for a photo whose own ratio is
         * [photoRatio]. A null ratio means the whole photo.
         */
        fun fit(ratio: Float?, photoRatio: Float): CropRect {
            if (ratio == null) return Full
            val k = ratio / photoRatio // crop width fraction ÷ crop height fraction
            return if (k >= 1f) { val h = 1f / k; CropRect(0f, (1f - h) / 2f, 1f, (1f + h) / 2f) }
            else { val w = k; CropRect((1f - w) / 2f, 0f, (1f + w) / 2f, 1f) }
        }
    }

    /** Slides the whole crop, staying inside the photo. */
    fun moved(dx: Float, dy: Float): CropRect {
        val x = dx.coerceIn(-l, 1f - r)
        val y = dy.coerceIn(-t, 1f - b)
        return CropRect(l + x, t + y, r + x, b + y)
    }

    enum class Corner { TopLeft, TopRight, BottomLeft, BottomRight }

    /**
     * Drags one corner; the opposite corner stays put. With a [ratio] the crop keeps that shape
     * (photoRatio is the photo's own width ÷ height).
     */
    fun dragged(corner: Corner, dx: Float, dy: Float, ratio: Float? = null, photoRatio: Float = 1f): CropRect {
        val left = corner == Corner.TopLeft || corner == Corner.BottomLeft
        val top = corner == Corner.TopLeft || corner == Corner.TopRight
        var nl = l; var nt = t; var nr = r; var nb = b
        if (left) nl = (l + dx).coerceIn(0f, r - MIN) else nr = (r + dx).coerceIn(l + MIN, 1f)
        if (top) nt = (t + dy).coerceIn(0f, b - MIN) else nb = (b + dy).coerceIn(t + MIN, 1f)
        if (ratio != null) {
            val k = photoRatio / ratio // height fraction = width fraction × k
            var w = nr - nl
            var h = w * k
            val room = if (top) nb else 1f - nt
            if (h > room) { h = room; w = h / k }
            if (h < MIN) { h = MIN; w = h / k }
            if (left) nl = nr - w else nr = nl + w
            if (top) nt = nb - h else nb = nt + h
            if (nl < 0f) { nr -= nl; nl = 0f }
            if (nr > 1f) { nl -= nr - 1f; nr = 1f }
        }
        return CropRect(nl, nt, nr, nb)
    }
}
