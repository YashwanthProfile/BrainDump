package app.braindump.data

/** A photo placed in the write-up, and how wide it is shown (percent of the text width). */
data class PhotoRef(val id: String, val width: Int = 100) {
    val marker: String get() = if (width >= 100) "[[photo:$id]]" else "[[photo:$id|$width]]"
}

/**
 * How photos sit inside a day's write-up.
 *
 * Saved form: a line `[[photo:ID]]` (or `[[photo:ID|60]]` for 60% wide) places a photo. It's plain text,
 * so it survives export and copy-paste.
 *
 * Editor form: each photo is one object character (U+FFFC) that the editor draws as the picture,
 * so it can be selected, cut, copied, pasted and undone together with the words around it.
 */
object PhotoMarkers {
    const val OBJ = '￼'
    const val MIN_WIDTH = 25

    val line = Regex("^\\[\\[photo:([A-Za-z0-9-]+)(?:\\|(\\d{1,3}))?]]$")

    fun parse(line: String): PhotoRef? = this.line.matchEntire(line.trim())?.let {
        PhotoRef(it.groupValues[1], it.groupValues[2].toIntOrNull()?.coerceIn(MIN_WIDTH, 100) ?: 100)
    }

    fun refs(stored: String): List<PhotoRef> = stored.lines().mapNotNull { parse(it) }
    fun ids(stored: String): List<String> = refs(stored).map { it.id }

    /** Saved text → editor text plus where each photo sits in it. */
    fun toEditor(stored: String): Pair<String, List<Pair<Int, PhotoRef>>> {
        val out = StringBuilder()
        val photos = mutableListOf<Pair<Int, PhotoRef>>()
        stored.split('\n').forEachIndexed { i, l ->
            if (i > 0) out.append('\n')
            val ref = parse(l)
            if (ref != null) { photos += out.length to ref; out.append(OBJ) } else out.append(l.replace(OBJ.toString(), ""))
        }
        return out.toString() to photos
    }

    /** Editor text → saved text. Every photo ends up on a line of its own. */
    fun fromEditor(text: CharSequence, photoAt: (Int) -> PhotoRef?): String {
        val out = StringBuilder()
        for (i in text.indices) {
            val c = text[i]
            if (c != OBJ) { out.append(c); continue }
            val ref = photoAt(i) ?: continue
            if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
            out.append(ref.marker)
            if (i + 1 < text.length && text[i + 1] != '\n') out.append('\n')
        }
        return out.toString()
    }
}
