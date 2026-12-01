package app.braindump.ui

/**
 * Undo and redo for the write-up. Keeps whole snapshots (cheap for a day's writing) and groups
 * a burst of typing into one step, the way a notes app does: a pause, a new line (see [breakGroup]), switching between
 * typing and deleting, or moving the cursor starts a new step. Cut, paste, photos and formatting are
 * always steps of their own.
 */
class EditHistory<S>(private val limit: Int = 300, private val pauseMs: Long = 1500) {
    enum class Kind { Insert, Delete, Other }

    private val undos = ArrayDeque<S>()
    private val redos = ArrayDeque<S>()
    private var lastKind: Kind? = null
    private var lastAt = 0L

    val canUndo get() = undos.isNotEmpty()
    val canRedo get() = redos.isNotEmpty()

    /** Called just before a typed change. [before] is only taken when this change starts a new step. */
    fun record(kind: Kind, now: Long, before: () -> S) {
        val merge = kind != Kind.Other && kind == lastKind && now - lastAt < pauseMs
        if (!merge) push(before())
        redos.clear()
        lastKind = if (kind == Kind.Other) null else kind
        lastAt = now
    }

    /** A step on its own (cut, paste, photo, size, format). */
    fun checkpoint(before: S) {
        push(before); redos.clear(); lastKind = null
    }

    /** The next change starts a new step (cursor moved, etc). */
    fun breakGroup() { lastKind = null }

    fun undo(current: S): S? {
        val s = undos.removeLastOrNull() ?: return null
        redos.addLast(current); lastKind = null
        return s
    }

    fun redo(current: S): S? {
        val s = redos.removeLastOrNull() ?: return null
        undos.addLast(current); lastKind = null
        return s
    }

    private fun push(s: S) {
        undos.addLast(s)
        while (undos.size > limit) undos.removeFirst()
    }

    companion object {
        /** What kind of change replacing [count] characters with [after] characters is. */
        fun kindOf(count: Int, after: Int): Kind = when {
            after - count > 24 || count - after > 24 -> Kind.Other
            after >= count -> Kind.Insert
            else -> Kind.Delete
        }
    }
}
