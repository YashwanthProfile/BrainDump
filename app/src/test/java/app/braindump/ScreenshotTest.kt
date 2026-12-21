package app.braindump

import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.braindump.data.Dates
import app.braindump.data.Repository
import app.braindump.data.ThemeMode
import app.braindump.ui.*
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Renders the main screens with sample data so the design can be reviewed without a phone.
 * Run with: ./gradlew recordRoborazziDebug   (images land in app/build/screenshots)
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun settle() {
        repeat(12) {
            Thread.sleep(80)
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
        }
    }

    private fun seed(repo: Repository) = runBlocking {
        val today = LocalDate.now()
        fun at(d: LocalDate, h: Int, m: Int = 0) = Dates.at(d.toString(), h * 60 + m)
        val lines = listOf(
            "Slow start, tea by the window while the street woke up.",
            "Finished the thing I'd been putting off all week. Felt light.",
            "Lunch with an old friend, talked for two hours.",
            "Long walk by the river, the light was golden.",
            "Read thirty pages before bed.",
        )
        // Past days, so the calendars have something to show.
        listOf(1, 2, 4, 5, 8, 9, 11, 15, 16, 19, 22, 26, 30, 33, 37, 41).forEach { back ->
            val d = today.minusDays(back.toLong())
            repo.addEntry(lines[back % lines.size], at(d, 9 + back % 8))
            repo.addEntry(lines[(back + 2) % lines.size], at(d, 18))
        }
        repo.addEntry(lines[0], at(today, 7, 40))
        repo.addEntry(lines[1], at(today, 11, 15))
        repo.addEntry(lines[2], at(today, 13, 30))
        val y = today.minusDays(1)
        val photo = samplePhoto()
        val photoId = repo.addDayPhoto(y.toString(), android.net.Uri.fromFile(photo))!!
        repo.saveDayNotes(y.toString(), "A **quiet, good day**. I noticed I'm ==calmer== when I start without the phone. Someone once told me \"slow mornings make good days\" and I'm starting to believe it.\n[[photo:$photoId|80]]\nThis week:\n1. No phone before breakfast\n2. Walk after lunch\n3. Bed by 11:30")
        repo.addEntry("Woke up at 7 without an alarm, first time in weeks.", at(y, 7, 5))
        repo.addEntry("Morning run, 4 km along the river. Legs heavy but happy.", at(y, 7, 50))
        repo.addEntry("Two hours of deep work, phone in the other room.", at(y, 10, 30))
        repo.addEntry("Cooked dinner at home and called family.", at(y, 20, 15))

        val big = app.braindump.data.LifeThread(title = "Taking the job abroad", expectation = "- Settled in by spring\n- A few real friends there\n- Still glad I went", major = true, createdAt = at(today.minusDays(120), 21))
        repo.saveThread(big)
        listOf(
            120 to "I want to see how I do somewhere new, without the safety net. Staying would be easier, but I'd always wonder.",
            60 to "Harder than I thought. The work is fine, the evenings are lonely.",
            35 to "Lowest point so far. Comparing myself to friends back home.",
            10 to "Joined a running group. It finally feels like my city too. Glad I came.",
        ).forEach { (back, text) -> repo.saveThreadNote(app.braindump.data.ThreadNote(threadId = big.id, at = at(today.minusDays(back.toLong()), 21), text = text)) }
        repo.saveThread(app.braindump.data.LifeThread(title = "Changing careers", hidden = true, createdAt = at(today.minusDays(40), 21)))
        repo.startThread("Selling the car", "Cycling to work instead. Worth it if I still like it after the rainy season.", "")
        // A few days with photos, so the month calendar shows them.
        listOf(2 to 0xFF2F7FA3.toInt(), 5 to 0xFF4E7A55.toInt(), 9 to 0xFFB98E6A.toInt()).forEach { (back, tint) ->
            val d = today.minusDays(back.toLong()).toString()
            val id = repo.addDayPhoto(d, android.net.Uri.fromFile(samplePhoto(tint, "p$back.jpg")))!!
            repo.saveDayNotes(d, "A good walk.\n[[photo:$id]]")
        }
        // A day with no moments, only a long write-up: it should still look full.
        val dump = today.minusDays(3).toString()
        repo.saveDayNotes(dump, List(40) { "Couldn't sleep, so I wrote everything down: work, home, the plan for next week." }.joinToString(" "))
        repo.saveDayTitle(dump, "Late-night brain dump")
        repo.saveDayTitle(y.toString(), "The calm morning")
        repo.saveDayTitle(today.minusDays(2).toString(), "River walk and a long talk")
        repo.saveDayTitle(today.minusDays(5).toString(), "Finally done")
        repo.saveDayTitle(today.minusDays(9).toString(), "Rainy Sunday, slow reading")
    }

    /** A made-up "photo" (a sunset), drawn here so no real picture is needed. */
    private fun samplePhoto(ground: Int = 0xFF2B3A55.toInt(), name: String = "sunset.jpg"): java.io.File {
        val w = 1200; val h = 900
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h * 0.7f, 0xFF3B4A7A.toInt(), 0xFFF2A07B.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = 0xFFFFE3A3.toInt(); c.drawCircle(w * 0.62f, h * 0.62f, 110f, p)
        p.color = ground; c.drawRect(0f, h * 0.7f, w.toFloat(), h.toFloat(), p)
        p.color = 0x55FFE3A3; c.drawRect(w * 0.5f, h * 0.72f, w * 0.74f, h * 0.74f, p); c.drawRect(w * 0.54f, h * 0.77f, w * 0.7f, h * 0.785f, p)
        val f = java.io.File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, name)
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        return f
    }

    @Test
    fun screens() {
        val repo = Repository.get(ApplicationProvider.getApplicationContext())
        seed(repo)
        val yesterday = LocalDate.now().minusDays(1).toString()
        val threadId = runBlocking { repo.threads().first().first { it.title.startsWith("Taking") }.id }
        val emptyId = runBlocking { repo.startThread("Moving to a new city", "", "") }
        var mode by mutableStateOf(ThemeMode.LIGHT)
        var screen by mutableStateOf("journal")
        var editor: WriteUpController? = null
        val cropSample = android.graphics.BitmapFactory.decodeFile(samplePhoto().path)
        compose.setContent {
            BrainDumpTheme(mode) {
                androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    when (screen) {
                        "journal" -> JournalScreen(repo, onOpenMonth = {})
                        "month" -> MonthScreen(repo, LocalDate.now().toString().take(7), {}, {})
                        "day" -> DayScreen(repo, yesterday, {})
                        "threads" -> ThreadsScreen(repo, {}, {}, {})
                        "threads-hidden" -> ThreadsScreen(repo, {}, {}, {}, hiddenOnly = true)
                        "threads-select" -> ThreadsScreen(repo, {}, {}, {}, startSelecting = true)
                        "new-thread" -> androidx.compose.foundation.layout.Box(androidx.compose.foundation.layout.PaddingValues(top = 40.dp).let { androidx.compose.ui.Modifier.padding(it) }) { app.braindump.ui.NewThreadForm { _, _, _, _, _ -> } }
                        "thread" -> ThreadScreen(repo, threadId, {})
                        "thread-edit" -> ThreadScreen(repo, threadId, {}, startEditing = true)
                        "thread-empty" -> ThreadScreen(repo, emptyId, {})
                        "thread-empty-edit" -> ThreadScreen(repo, emptyId, {}, startEditing = true)
                        "search" -> SearchScreen(repo, {}, {}, initialQuery = "lake")
                        "crop" -> CropEditor(cropSample, {}, {})
                        "day-edit", "day-edit-photo", "day-edit-all" -> DayScreen(repo, yesterday, {}, startEditing = true, editorHook = { editor = it })
                    }
                }
            }
        }
        val shots = listOf("journal", "month", "day", "day-edit", "day-edit-photo", "day-edit-all", "crop", "search", "threads", "threads-hidden", "threads-select", "new-thread", "thread", "thread-edit", "thread-empty", "thread-empty-edit")
        for (m in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            for (s in shots) {
                if (s == "threads-hidden") app.braindump.ui.HiddenLock.unlocked = true
                mode = m; screen = s
                settle()
                // Tap-to-select a photo (corner handle + size bar), and Select all (the photo is part of it).
                if (s == "day-edit-photo") { compose.runOnUiThread { editor?.selectPhotoAt(0) }; settle() }
                if (s == "day-edit-all") { compose.runOnUiThread { editor?.selectAll() }; settle() }
                compose.onRoot().captureRoboImage("build/screenshots/${m.name.lowercase()}-$s.png")
            }
        }
    }
}
