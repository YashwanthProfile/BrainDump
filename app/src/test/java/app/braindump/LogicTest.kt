package app.braindump

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.braindump.data.LifeThread
import app.braindump.data.ThreadNote
import app.braindump.ui.continueLists
import app.braindump.ui.dueThreads
import org.junit.Assert.assertEquals
import org.junit.Test

class LogicTest {
    private fun type(before: String, ch: Char): TextFieldValue {
        val old = TextFieldValue(before, TextRange(before.length))
        val new = TextFieldValue(before + ch, TextRange(before.length + 1))
        return continueLists(old, new)
    }

    @Test fun dashBecomesBullet() = assertEquals("•", type("-", ' ').text.trim())
    @Test fun nestedDashKeepsIndent() = assertEquals("  • ", type("  -", ' ').text)
    @Test fun dashMidLineStaysDash() = assertEquals("a - ", type("a -", ' ').text)
    @Test fun bulletContinues() = assertEquals("• one\n• ", type("• one", '\n').text)
    @Test fun numberCounts() = assertEquals("1. one\n2. ", type("1. one", '\n').text)
    @Test fun letterCounts() = assertEquals("a) one\nb) ", type("a) one", '\n').text)
    @Test fun checkboxContinuesUnchecked() = assertEquals("[x] done\n[ ] ", type("[x] done", '\n').text)
    @Test fun emptyItemEndsList() = assertEquals("• one\n", type("• one\n• ", '\n').text)
    @Test fun plainLineUntouched() = assertEquals("hello\n", type("hello", '\n').text)
    @Test fun cursorAfterNewBullet() = assertEquals(TextRange(8), type("• one", '\n').selection)

    private val day = 86_400_000L
    @Test fun dueAfterInterval() {
        val now = System.currentTimeMillis()
        val t = LifeThread(title = "x", expectation = "", revisitDays = 30, createdAt = now - 40 * day)
        assertEquals(1, dueThreads(listOf(t), emptyList()).size)
        val fresh = ThreadNote(threadId = t.id, text = "now", mood = "", at = now - 2 * day)
        assertEquals(0, dueThreads(listOf(t), listOf(fresh)).size)
        assertEquals(0, dueThreads(listOf(t.copy(revisitDays = 0)), emptyList()).size)
    }
}

class WriteUpTest {
    private val M = app.braindump.data.PhotoMarkers

    @Test fun readingSplitsAroundPhotos() {
        val blocks = app.braindump.ui.toBlocks("before\n[[photo:abc-1|60]]\nafter")
        assertEquals(3, blocks.size)
        assertEquals(app.braindump.data.PhotoRef("abc-1", 60), (blocks[1] as app.braindump.ui.Block.Photo).ref)
        assertEquals(listOf("abc-1"), app.braindump.ui.photoIds("before\n[[photo:abc-1]]\nafter"))
    }

    @Test fun oldMarkersStillWork() = assertEquals(app.braindump.data.PhotoRef("x", 100), M.parse("[[photo:x]]"))
    @Test fun widthIsKeptInRange() = assertEquals(25, M.parse("[[photo:x|3]]")!!.width)
    @Test fun fullWidthHasNoNumber() = assertEquals("[[photo:x]]", app.braindump.data.PhotoRef("x", 100).marker)

    @Test fun editorFormRoundTrips() {
        val s = "Above\n[[photo:p1|60]]\nBelow\n[[photo:p2]]"
        val (t, photos) = M.toEditor(s)
        assertEquals("Above\n\uFFFC\nBelow\n\uFFFC", t)
        val at = photos.toMap()
        assertEquals(s, M.fromEditor(t) { at[it] })
    }

    @Test fun photoAlwaysOnItsOwnLine() {
        val ref = app.braindump.data.PhotoRef("p")
        assertEquals("ab\n[[photo:p]]\ncd", M.fromEditor("ab\uFFFCcd") { ref })
    }

    @Test fun unknownObjectCharIsDropped() = assertEquals("ab", M.fromEditor("a\uFFFCb") { null })
    @Test fun plainTextDropsSizedPhotos() = assertEquals("hi\nthere", app.braindump.ui.plainText("hi\n[[photo:x|50]]\nthere"))

    @Test fun boldWrapsAndUnwraps() {
        val v = TextFieldValue("make this bold", TextRange(5, 9))
        val on = app.braindump.ui.toggleWrap(v, "**")
        assertEquals("make **this** bold", on.text)
        assertEquals("make this bold", app.braindump.ui.toggleWrap(on, "**").text)
    }

    @Test fun readingHidesMarkers() {
        val s = app.braindump.ui.styled("a **b** _c_ ==d== \"e\"", androidx.compose.ui.graphics.Color.Black)
        assertEquals("a b c d \"e\"", s.text)
    }

    @Test fun snakeCaseIsNotItalic() =
        assertEquals("my_file_name", app.braindump.ui.styled("my_file_name", androidx.compose.ui.graphics.Color.Black).text)

    @Test fun plainTextDropsPhotos() = assertEquals("hi\nthere", app.braindump.ui.plainText("hi\n[[photo:x]]\nthere"))
}

class EditHistoryTest {
    private val ins = app.braindump.ui.EditHistory.Kind.Insert
    private val del = app.braindump.ui.EditHistory.Kind.Delete

    @Test fun typingBurstIsOneStep() {
        val h = app.braindump.ui.EditHistory<String>()
        h.record(ins, 0) { "" }
        h.record(ins, 100) { "a" }
        h.record(ins, 200) { "ab" }
        assertEquals("", h.undo("abc"))
        assertEquals(false, h.canUndo)
        assertEquals("abc", h.redo(""))
    }

    @Test fun pauseStartsNewStep() {
        val h = app.braindump.ui.EditHistory<String>()
        h.record(ins, 0) { "" }
        h.record(ins, 5000) { "hello" }
        assertEquals("hello", h.undo("hello world"))
        assertEquals("", h.undo("hello"))
    }

    @Test fun deletingAfterTypingIsNewStep() {
        val h = app.braindump.ui.EditHistory<String>()
        h.record(ins, 0) { "" }
        h.record(del, 100) { "abc" }
        assertEquals("abc", h.undo("ab"))
    }

    @Test fun checkpointClearsRedo() {
        val h = app.braindump.ui.EditHistory<String>()
        h.checkpoint("a")
        h.undo("b")
        assertEquals(true, h.canRedo)
        h.checkpoint("a")
        assertEquals(false, h.canRedo)
    }
}
