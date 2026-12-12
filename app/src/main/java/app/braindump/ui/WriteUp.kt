@file:OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package app.braindump.ui

import android.graphics.Typeface
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.braindump.data.Attachment
import app.braindump.data.PhotoMarkers
import app.braindump.data.PhotoRef
import app.braindump.data.Repository
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * The day's write-up is plain text where a line like [[photo:ID]] (or [[photo:ID|60]], 60% wide) places a photo.
 * For reading it's split into blocks: words, photo, words…
 */
sealed interface Block {
    data class Words(val text: String) : Block
    data class Photo(val ref: PhotoRef) : Block
}

fun photoIds(notes: String): List<String> = PhotoMarkers.ids(notes)

fun toBlocks(notes: String): List<Block> {
    val out = mutableListOf<Block>()
    val buf = mutableListOf<String>()
    fun flush() { out += Block.Words(buf.joinToString("\n")); buf.clear() }
    notes.lines().forEach { l ->
        val ref = PhotoMarkers.parse(l)
        if (ref != null) { flush(); out += Block.Photo(ref) } else buf += l
    }
    flush()
    return out
}

/** What the screen around the editor can do with it: undo/redo, formatting, photos. */
class WriteUpController {
    val history = EditHistory<WriteUpEditText.Snap>()
    internal var view: WriteUpEditText? = null

    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    var selectedPhoto by mutableStateOf<PhotoRef?>(null); private set

    internal fun sync() {
        canUndo = history.canUndo; canRedo = history.canRedo
        selectedPhoto = view?.selectedPhoto()
    }

    val isOpen get() = view != null
    fun undo() { view?.undo(); sync() }
    fun redo() { view?.redo(); sync() }
    fun format(mark: String) { view?.format(mark) }
    fun insertPhoto(id: String) { view?.insertPhoto(id) }
    fun resizeSelected(width: Int) { view?.resizeSelected(width) }
    fun removeSelectedPhoto() { view?.removeSelectedPhoto() }
    fun replacePhoto(oldId: String, newId: String) { view?.replacePhoto(oldId, newId) }
    fun selectPhotoAt(index: Int) { view?.selectPhotoAt(index) }
    fun selectAll() { view?.let { it.requestFocus(); it.selectAll() } }
}

/**
 * One text field for the whole write-up, photos included. [initial] is only read when the field is created;
 * after that the field owns the text and reports every change through [onChange] (in saved form).
 */
@Composable
fun WriteUpEditor(
    controller: WriteUpController,
    initial: String,
    photos: Map<String, File>,
    style: TextStyle,
    onChange: (String) -> Unit,
    adoptPhoto: (String) -> String,
    modifier: Modifier = Modifier,
) {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val scheme = MaterialTheme.colorScheme
    val look = remember(style, scheme) {
        Look(
            sizeSp = style.fontSize.value,
            lineHeightPx = with(density) { style.lineHeight.toPx() }.toInt(),
            face = if (style.fontFamily == FontFamily.Serif) Typeface.SERIF else Typeface.DEFAULT,
            ink = (if (style.color == Color.Unspecified) scheme.onSurface else style.color).toArgb(),
            hintInk = scheme.onSurfaceVariant.copy(alpha = 0.55f).toArgb(),
            accent = Hues.Journal.toArgb(),
            faint = scheme.onSurfaceVariant.copy(alpha = 0.4f).toArgb(),
            quote = scheme.onSurface.copy(alpha = 0.78f).toArgb(),
            mark = HighlightColor.toArgb(),
        )
    }
    val latestChange by rememberUpdatedState(onChange)
    val latestAdopt by rememberUpdatedState(adoptPhoto)

    fun bring(r: android.graphics.Rect) {
        scope.launch {
            requester.bringIntoView(androidx.compose.ui.geometry.Rect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()))
        }
    }

    AndroidView(
        factory = { ctx ->
            WriteUpEditText(ctx).apply {
                history = controller.history
                photoFiles = photos
                look.applyTo(this)
                setStored(initial)
                setHint("Write about the day…")
                onTextChange = { latestChange(it); controller.sync() }
                onSelectionChange = { controller.sync() }
                onBringIntoView = { bring(it) }
                this.adoptPhoto = { latestAdopt(it) }
                controller.view = this
                controller.sync()
            }
        },
        update = { v ->
            v.photoFiles = photos
            look.applyTo(v)
        },
        onRelease = { if (controller.view === it) { controller.view = null; controller.sync() } },
        modifier = modifier.fillMaxWidth().bringIntoViewRequester(requester),
    )

    // When the keyboard opens, keep the line you're writing on above it.
    val imeOpen = WindowInsets.isImeVisible
    LaunchedEffect(imeOpen) {
        if (!imeOpen) return@LaunchedEffect
        delay(250)
        controller.view?.takeIf { it.hasFocus() }?.cursorRect()?.let { bring(it) }
    }
}

private data class Look(
    val sizeSp: Float, val lineHeightPx: Int, val face: Typeface,
    val ink: Int, val hintInk: Int, val accent: Int, val faint: Int, val quote: Int, val mark: Int,
) {
    fun applyTo(v: WriteUpEditText) = v.applyLook(sizeSp, lineHeightPx, face, ink, hintInk, accent, faint, quote, mark)
}

/** A photo in the write-up, as wide as it was set, cropped only if it's very tall. */
@Composable
fun WriteUpPhoto(file: File, width: Int, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    var ratio by remember(file) { mutableStateOf(4f / 3f) }
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val w = maxWidth * (width / 100f)
        val h = min(w / ratio, 520.dp)
        AsyncImage(
            model = file, contentDescription = "Photo", contentScale = ContentScale.Crop,
            onSuccess = { s -> s.painter.intrinsicSize.let { if (it.width > 0 && it.height > 0) ratio = it.width / it.height } },
            modifier = Modifier.size(w, h).clip(MaterialTheme.shapes.small)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        )
    }
}

@Composable
fun WriteUpReader(notes: String, photos: List<Attachment>, repo: Repository, style: TextStyle, onPhotoTap: (Attachment) -> Unit = {}) {
    Column {
        toBlocks(notes).forEach { b ->
            when (b) {
                is Block.Words -> if (b.text.isNotBlank()) FormattedText(b.text.trim('\n'), style = style)
                is Block.Photo -> photos.firstOrNull { it.id == b.ref.id }?.let { p ->
                    WriteUpPhoto(repo.fileFor(p), b.ref.width, Modifier.padding(vertical = 14.dp)) { onPhotoTap(p) }
                }
            }
        }
    }
}

@Composable
internal fun BarButton(onClick: () -> Unit, enabled: Boolean = true, size: Int = 40, content: @Composable () -> Unit) =
    Box(
        Modifier.size(size.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }

/** A small, quiet bar while writing: undo, redo, bold, italic, highlight, photo. */
@Composable
fun FormatBar(
    onBold: () -> Unit, onItalic: () -> Unit, onHighlight: () -> Unit, onPhoto: () -> Unit,
    modifier: Modifier = Modifier,
    onUndo: () -> Unit = {}, onRedo: () -> Unit = {}, canUndo: Boolean = false, canRedo: Boolean = false,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val off = ink.copy(alpha = 0.28f)
    Row(
        modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(onUndo, enabled = canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, "Undo", tint = if (canUndo) ink else off, modifier = Modifier.size(20.dp)) }
        BarButton(onRedo, enabled = canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, "Redo", tint = if (canRedo) ink else off, modifier = Modifier.size(20.dp)) }
        Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(20.dp).background(ink.copy(alpha = 0.14f)))
        BarButton(onBold) { Text("B", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = ink) }
        BarButton(onItalic) { Text("I", fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif, fontSize = 18.sp, color = ink) }
        BarButton(onHighlight) {
            Text("A", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = ink,
                modifier = Modifier.background(HighlightColor, MaterialTheme.shapes.extraSmall).padding(horizontal = 5.dp))
        }
        BarButton(onPhoto) { Icon(Icons.Rounded.Image, "Add a photo here", tint = Hues.Journal, modifier = Modifier.size(20.dp)) }
    }
}

/** Shown while a photo is selected: pick a size (or drag its corner), crop it, save it to the phone, or take it out. */
@Composable
fun PhotoBar(width: Int, onSize: (Int) -> Unit, onSave: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier, onCrop: () -> Unit = {}) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(40 to "S", 60 to "M", 80 to "L", 100 to "Full").forEach { (w, label) ->
            val on = width == w
            Box(
                Modifier.height(40.dp).widthIn(min = 40.dp).clip(CircleShape)
                    .background(if (on) Hues.Journal else Color.Transparent)
                    .clickable { onSize(w) }.padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) Color.White else ink)
            }
        }
        Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(20.dp).background(ink.copy(alpha = 0.14f)))
        BarButton(onCrop) { Icon(Icons.Rounded.Crop, "Crop photo", tint = ink, modifier = Modifier.size(20.dp)) }
        BarButton(onSave) { Icon(Icons.Rounded.Download, "Save photo to phone", tint = ink, modifier = Modifier.size(20.dp)) }
        BarButton(onRemove) { Icon(Icons.Rounded.DeleteOutline, "Take photo out", tint = ink, modifier = Modifier.size(20.dp)) }
    }
}

/** A photo on its own, full screen, with a way to save it out of the app. */
@Composable
fun PhotoViewer(file: File, onSave: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.94f))) {
            AsyncImage(
                model = file, contentDescription = "Photo", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(vertical = 72.dp).clickable(onClick = onDismiss),
            )
            Row(
                Modifier.fillMaxWidth().align(Alignment.TopCenter).statusBarsPadding().padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BarButton(onDismiss, size = 48) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
                Row(
                    Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.14f)).clickable(onClick = onSave)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Download, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save to phone", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
