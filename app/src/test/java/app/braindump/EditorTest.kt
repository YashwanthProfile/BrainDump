package app.braindump

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.braindump.ui.WriteUpEditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/** The write-up editor, driven the way a person would: select, cut, paste, undo, photos. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class EditorTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private fun editor(stored: String = "") = WriteUpEditText(activity).apply { setStored(stored) }
    private val clipboard get() = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private fun clipText() = clipboard.primaryClip!!.getItemAt(0).text.toString()

    private val day = "Woke up late.\nLong walk by the river.\n[[photo:p1|60]]\nCalled home in the evening."

    @Test fun selectAllAndCutTakesThePhotoToo() {
        val a = editor(day)
        a.selectAll()
        a.onTextContextMenuItem(android.R.id.cut)
        assertEquals("", a.stored())
        assertEquals(day, clipText())

        // Pasting on another day brings back the words and the photo, in the same place and size.
        val b = editor()
        b.onTextContextMenuItem(android.R.id.paste)
        assertEquals(day, b.stored())
    }

    @Test fun cuttingAcrossThePhotoKeepsEverythingSomewhere() {
        val a = editor(day)
        val start = a.text.indexOf("river")
        val end = a.text.indexOf("evening")
        a.setSelection(start, end)
        a.onTextContextMenuItem(android.R.id.cut)
        // Nothing silently disappears: what left the page is on the clipboard, photo included.
        assertEquals("river.\n[[photo:p1|60]]\nCalled home in the ", clipText())
        assertEquals("Woke up late.\nLong walk by the evening.", a.stored())
        a.undo()
        assertEquals(day, a.stored())
    }

    @Test fun undoAndRedoACut() {
        val a = editor(day)
        a.selectAll()
        a.onTextContextMenuItem(android.R.id.cut)
        a.undo()
        assertEquals(day, a.stored())
        a.redo()
        assertEquals("", a.stored())
    }

    @Test fun typingUndoesAsOneStep() {
        val a = editor("Start")
        a.setSelection(a.text.length)
        " of a long day".forEach { c -> a.text.insert(a.selectionEnd, c.toString()) }
        assertEquals("Start of a long day", a.stored())
        a.undo()
        assertEquals("Start", a.stored())
        a.redo()
        assertEquals("Start of a long day", a.stored())
    }

    @Test fun photoGoesWhereTheCursorIsAndCanBeUndone() {
        val a = editor("one two")
        a.setSelection(3)
        a.insertPhoto("p9")
        assertEquals("one\n[[photo:p9]]\n two", a.stored())
        a.undo()
        assertEquals("one two", a.stored())
    }

    @Test fun selectAResizeAndRemoveAPhoto() {
        val a = editor(day)
        a.selectPhotoAt(0)
        assertEquals("p1", a.selectedPhoto()?.id)
        a.resizeSelected(40)
        assertTrue(a.stored().contains("[[photo:p1|40]]"))
        a.removeSelectedPhoto()
        assertEquals("Woke up late.\nLong walk by the river.\nCalled home in the evening.", a.stored())
        a.undo()
        assertTrue(a.stored().contains("[[photo:p1|40]]"))
        a.undo()
        assertEquals(day, a.stored())
    }

    @Test fun listsKeepGoing() {
        val a = editor("• milk")
        a.setSelection(a.text.length)
        a.text.insert(a.selectionEnd, "\n")
        assertEquals("• milk\n• ", a.stored())
    }

    @Test fun pastedPhotoFromAnotherDayGetsItsOwnCopy() {
        val a = editor()
        a.adoptPhoto = { if (it == "other") "mine" else it }
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("x", "Look:\n[[photo:other|80]]"))
        a.onTextContextMenuItem(android.R.id.paste)
        assertEquals("Look:\n[[photo:mine|80]]", a.stored())
    }

    @Test fun croppedPhotoReplacesTheOriginalAndUndoBringsItBack() {
        val a = editor(day)
        a.selectPhotoAt(0)
        a.replacePhoto("p1", "p1-cropped")
        assertTrue(a.stored().contains("[[photo:p1-cropped|60]]"))
        a.undo()
        assertEquals(day, a.stored())
    }
}
