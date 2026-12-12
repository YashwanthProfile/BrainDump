@file:OptIn(ExperimentalMaterial3Api::class)

package app.braindump.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import app.braindump.data.newId
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.braindump.data.Attachment
import app.braindump.data.Dates
import app.braindump.data.Entry
import app.braindump.data.Repository
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val dayName = DateTimeFormatter.ofPattern("EEEE")
private val dayLong = DateTimeFormatter.ofPattern("d MMMM yyyy")

/**
 * One day, in two halves:
 *  - the moments, as a timeline (with a small + to add a moment or a photo),
 *  - the write-up underneath, read like a blog post.
 * Opens in Read mode so nothing changes by accident; the Edit button bottom-right switches modes.
 */
@Composable
fun DayScreen(
    repo: Repository, date: String, onBack: () -> Unit, startEditing: Boolean = false,
    editorHook: ((WriteUpController) -> Unit)? = null,
) {
    val entries by repo.entries(date).collectAsStateWithLifecycle(emptyList())
    val day by repo.day(date).collectAsStateWithLifecycle(null)
    // Null until loaded, so the editor never starts without knowing the day's photos.
    val allNotePhotos by repo.dayPhotosWithRemoved(date).collectAsStateWithLifecycle(null)
    val entryPhotos by repo.entryPhotos(date).collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val accent = Hues.Journal
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    var edit by rememberSaveable { mutableStateOf(startEditing) }
    BackHandler(enabled = edit) { edit = false }

    var editing by remember { mutableStateOf<Entry?>(null) }
    var adding by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    var savingPhoto by remember { mutableStateOf<Attachment?>(null) }
    var cropping by remember { mutableStateOf<Attachment?>(null) }

    // Title and write-up are edited locally and saved shortly after typing pauses.
    var title by remember { mutableStateOf<String?>(null) }
    var notes by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(300); loaded = true }
    LaunchedEffect(day, loaded) {
        if (notes == null && (day != null || loaded)) { notes = day?.notes ?: ""; title = day?.title ?: "" }
    }
    LaunchedEffect(notes) {
        val n = notes ?: return@LaunchedEffect
        if (n == (day?.notes ?: "")) return@LaunchedEffect
        delay(500); repo.saveDayNotes(date, n)
    }
    LaunchedEffect(title) {
        val t = title ?: return@LaunchedEffect
        if (t == (day?.title ?: "")) return@LaunchedEffect
        delay(500); repo.saveDayTitle(date, t)
    }
    // Leaving the page right after typing still saves the last words.
    val latestNotes by rememberUpdatedState(notes)
    val latestTitle by rememberUpdatedState(title)
    val savedDay by rememberUpdatedState(day)
    DisposableEffect(date) {
        onDispose {
            val n = latestNotes; val t = latestTitle
            if (n != null && n != (savedDay?.notes ?: "")) repo.background.launch { repo.saveDayNotes(date, n) }
            if (t != null && t != (savedDay?.title ?: "")) repo.background.launch { repo.saveDayTitle(date, t) }
        }
    }

    val notePhotos = allNotePhotos.orEmpty().filter { it.removedAt == null }
    val photoFiles = remember(allNotePhotos) { allNotePhotos.orEmpty().associate { it.id to repo.fileFor(it) } }
    val placed = remember(notes) { photoIds(notes ?: "").toSet() }
    val unplaced = notePhotos.filter { it.id !in placed }

    // While editing, the write-up is one text field with the photos inside it.
    val editor = remember { WriteUpController() }
    LaunchedEffect(editor) { editorHook?.invoke(editor) }
    val adopt: (String) -> String = { id ->
        if (allNotePhotos.orEmpty().any { it.id == id }) id
        else newId().also { fresh -> repo.background.launch { repo.copyPhotoToDay(id, date, fresh) } }
    }

    // Pinch with two fingers to make the writing bigger or smaller; it's remembered.
    val savedScale = LocalTextScale.current
    var scale by remember(savedScale) { mutableStateOf(savedScale) }

    val nowAt = { if (date == Dates.today()) System.currentTimeMillis() else Dates.at(date, 12 * 60) }
    val pickMomentPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { repo.addPhotoMoment(date, nowAt(), uri) }
    }
    val pickNotePhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            // The photo is copied into the app, so it stays even if you delete it from the gallery.
            val id = repo.addDayPhoto(date, uri) ?: return@launch
            if (editor.isOpen) editor.insertPhoto(id)
            else notes = (notes ?: "").trimEnd('\n').let { if (it.isEmpty()) "[[photo:$id]]" else "$it\n[[photo:$id]]" }
        }
    }
    val imageOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    val onSaveTarget: (android.net.Uri?) -> Unit = { uri ->
        val p = savingPhoto
        savingPhoto = null
        if (uri != null && p != null) scope.launch {
            val msg = try { repo.savePhotoTo(p, uri); "Photo saved to ${readableLocation(uri)}" } catch (e: Exception) { "Couldn't save the photo: ${e.message}" }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }
    // Saving out goes through the phone's own "save as" screen: no storage permission, nothing leaves the phone.
    val saveJpeg = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg"), onSaveTarget)
    val savePng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png"), onSaveTarget)
    fun startSave(p: Attachment) {
        savingPhoto = p
        val png = p.mime.endsWith("png")
        val name = "BrainDump-$date-${p.id.take(6)}.${if (png) "png" else "jpg"}"
        if (png) savePng.launch(name) else saveJpeg.launch(name)
    }

    val d = LocalDate.parse(date)
    val scroll = rememberScrollState()

    androidx.compose.runtime.CompositionLocalProvider(LocalTextScale provides scale) {
    val prose = ProseText.copy(color = MaterialTheme.colorScheme.onSurface)
    Box(Modifier.fillMaxSize().imePadding()) {
        Column(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    var pinched = false
                    do {
                        val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (ev.changes.count { it.pressed } >= 2) {
                            val z = ev.calculateZoom()
                            if (z != 1f) {
                                scale = (scale * z).coerceIn(0.8f, 1.4f); pinched = true
                                ev.changes.forEach { it.consume() }
                            }
                        }
                    } while (ev.changes.any { it.pressed })
                    if (pinched) scope.launch { repo.settings.update(repo.settings.current().copy(textScale = scale)) }
                }
            }.verticalScroll(scroll).padding(bottom = 120.dp),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            // Header: date, then the day's title.
            Column(Modifier.padding(horizontal = 22.dp).padding(top = 4.dp, bottom = 18.dp)) {
                Text("${d.format(dayName).uppercase()}  ·  ${d.format(dayLong).uppercase()}", style = MarkText)
                Gap(10)
                val titleStyle = MaterialTheme.typography.displaySmall.copy(fontSize = 30.sp, lineHeight = 38.sp)
                if (edit) {
                    PlainField(title ?: "", { title = it }, "Give the day a title", titleStyle.copy(color = MaterialTheme.colorScheme.onSurface), singleLine = true)
                } else {
                    Text(
                        (title ?: "").ifBlank { d.format(dayLong) },
                        style = titleStyle,
                        color = if ((title ?: "").isBlank()) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // First: the write-up, read like a blog post.
            Column(Modifier.padding(horizontal = 22.dp)) {
                val n = notes
                val photosLoaded = allNotePhotos
                if (edit && n != null && photosLoaded != null) {
                    // Photos from before they could sit inside the writing join the end of it, so they can be moved too.
                    val initial = remember {
                        val extra = unplaced.joinToString("\n") { "[[photo:${it.id}]]" }
                        if (extra.isEmpty()) n else if (n.isBlank()) extra else n.trimEnd('\n') + "\n" + extra
                    }
                    WriteUpEditor(editor, initial, photoFiles, prose, onChange = { notes = it }, adoptPhoto = adopt)
                } else if (!edit && !n.isNullOrBlank()) {
                    WriteUpReader(n, allNotePhotos.orEmpty(), repo, prose, onPhotoTap = { viewing = it })
                } else if (!edit && unplaced.isEmpty()) {
                    Text("Nothing written yet. Tap Edit to write about the day.", style = prose.copy(color = quiet.copy(alpha = 0.7f)))
                }
            }
            // Photos from before they could sit inside the writing.
            if (!edit) unplaced.forEach { p ->
                WriteUpPhoto(repo.fileFor(p), 100, Modifier.padding(horizontal = 22.dp, vertical = 10.dp)) { viewing = p }
            }
            // The divide between the two halves.
            Row(Modifier.fillMaxWidth().padding(vertical = 30.dp), horizontalArrangement = Arrangement.Center) {
                repeat(3) {
                    Box(Modifier.padding(horizontal = 6.dp).size(4.dp).clip(CircleShape).background(quiet.copy(alpha = 0.5f)))
                }
            }

            // Below: the moments, as a timeline.
            entries.forEach { e ->
                key(e.id) {
                    Moment(
                        e, entryPhotos.filter { it.ownerId == e.id }, repo,
                        onClick = if (edit) ({ editing = e }) else null,
                        onPhotoTap = { viewing = it },
                        accent = accent,
                    )
                }
            }
            Row(Modifier.padding(start = 22.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)).clickable { addMenu = true },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Add, contentDescription = "Add a moment", tint = accent, modifier = Modifier.size(20.dp)) }
                    DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                        DropdownMenuItem(text = { Text("Moment") }, onClick = { addMenu = false; adding = true })
                        DropdownMenuItem(text = { Text("Photo") }, onClick = { addMenu = false; pickMomentPhoto.launch(imageOnly) })
                    }
                }
                if (entries.isEmpty()) {
                    Spacer(Modifier.width(12.dp))
                    Text("Add what happened today", style = QuietText)
                }
            }
        }

        BoxWithConstraints(Modifier.fillMaxWidth().align(Alignment.BottomCenter).navigationBarsPadding()) {
            val roomy = maxWidth >= 400.dp
            if (edit) Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 20.dp)) {
                editor.selectedPhoto?.let { ref ->
                    PhotoBar(
                        width = ref.width,
                        onSize = { editor.resizeSelected(it) },
                        onSave = { allNotePhotos.orEmpty().firstOrNull { it.id == ref.id }?.let { startSave(it) } },
                        onRemove = { editor.removeSelectedPhoto() },
                        onCrop = { cropping = allNotePhotos.orEmpty().firstOrNull { it.id == ref.id } },
                    )
                    Spacer(Modifier.height(10.dp))
                }
                FormatBar(
                    onBold = { editor.format("**") },
                    onItalic = { editor.format("_") },
                    onHighlight = { editor.format("==") },
                    onPhoto = { pickNotePhoto.launch(imageOnly) },
                    onUndo = { editor.undo() }, onRedo = { editor.redo() },
                    canUndo = editor.canUndo, canRedo = editor.canRedo,
                )
            }
            // Read / Edit switch.
            val fabColor = if (edit) accent else MaterialTheme.colorScheme.surfaceContainerHigh
            val fabInk = if (edit) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface
            val fabMod = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 20.dp)
            val noLift = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)
            if (edit && !roomy) {
                FloatingActionButton(onClick = { edit = false }, modifier = fabMod, containerColor = fabColor, contentColor = fabInk, elevation = noLift, shape = CircleShape) {
                    Icon(Icons.Rounded.Check, contentDescription = "Done")
                }
            } else {
                ExtendedFloatingActionButton(
                    onClick = { edit = !edit },
                    modifier = fabMod,
                    containerColor = fabColor, contentColor = fabInk, elevation = noLift,
                    icon = { Icon(if (edit) Icons.Rounded.Check else Icons.Rounded.Edit, contentDescription = null) },
                    text = { Text(if (edit) "Done" else "Edit") },
                )
            }
        }
    }
    }

    editing?.let { e ->
        EntryDialog(
            title = "Edit moment", initialText = e.text, initialDetails = e.details,
            initialMinute = Dates.minuteOfDay(e.happenedAt),
            onDismiss = { editing = null },
            onDelete = { scope.launch { repo.deleteEntry(e) }; editing = null },
            allowEmpty = e.kind == "photo",
        ) { text, details, minute ->
            scope.launch { repo.saveEntry(e.copy(text = text.trim(), details = details.trim(), happenedAt = Dates.at(date, minute))) }
            editing = null
        }
    }
    if (adding) {
        EntryDialog(
            title = "Add a moment", initialText = "", initialDetails = "",
            initialMinute = Dates.minuteOfDay(nowAt()),
            onDismiss = { adding = false },
        ) { text, details, minute ->
            scope.launch { repo.saveEntry(Entry(date = date, happenedAt = Dates.at(date, minute), text = text.trim(), details = details.trim())) }
            adding = false
        }
    }
    cropping?.let { p ->
        CropDialog(repo.fileFor(p), onCancel = { cropping = null }) { rect ->
            cropping = null
            if (rect != app.braindump.data.CropRect.Full) scope.launch {
                // The crop is a new photo; the original is kept aside, so Undo brings it back.
                val id = repo.cropPhoto(p, rect, date)
                if (id != null) editor.replacePhoto(p.id, id)
                else Toast.makeText(context, "Couldn't crop this photo", Toast.LENGTH_LONG).show()
            }
        }
    }
    viewing?.let { p ->
        PhotoViewer(repo.fileFor(p), onSave = { startSave(p) }, onDismiss = { viewing = null })
    }
}

/** A text area with no box around it, like a notes app. */
@Composable
private fun PlainField(value: String, onChange: (String) -> Unit, placeholder: String, style: TextStyle, singleLine: Boolean = false) {
    BasicTextField(
        value = value, onValueChange = onChange, textStyle = style, singleLine = singleLine,
        cursorBrush = SolidColor(Hues.Journal),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(placeholder, style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)))
                inner()
            }
        },
    )
}

/** One moment on the timeline: a dot, a thread to the next, the time, the words and any photo. */
@Composable
private fun Moment(e: Entry, photos: List<Attachment>, repo: Repository, onClick: (() -> Unit)?, onPhotoTap: (Attachment) -> Unit, accent: androidx.compose.ui.graphics.Color) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 28.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(20.dp).fillMaxHeight()) {
            Spacer(Modifier.height(5.dp))
            Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
            Box(Modifier.padding(top = 4.dp).width(2.dp).weight(1f).background(accent.copy(alpha = 0.22f)))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(bottom = 18.dp)) {
            Text(Dates.time(e.happenedAt), style = MarkText)
            if (e.text.isNotBlank()) FormattedText(e.text, style = MaterialTheme.typography.bodyLarge)
            if (e.details.isNotBlank()) FormattedText(e.details, style = QuietText)
            photos.forEach { p ->
                Gap(6)
                AsyncImage(
                    model = repo.fileFor(p), contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.small)
                        .then(if (onClick == null) Modifier.clickable { onPhotoTap(p) } else Modifier),
                )
            }
        }
    }
}
