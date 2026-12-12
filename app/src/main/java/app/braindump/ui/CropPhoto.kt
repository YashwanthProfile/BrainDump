package app.braindump.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.braindump.data.CropRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot

/** The crop shapes on offer: free, or a fixed width ÷ height. */
private val shapes = listOf<Pair<String, Float?>>("Free" to null, "Square" to 1f, "4:3" to 4f / 3f, "3:4" to 3f / 4f, "16:9" to 16f / 9f)

/** Crop a photo full screen. The photo you see is the photo you get; the original stays for undo. */
@Composable
fun CropDialog(file: File, onCancel: () -> Unit, onDone: (CropRect) -> Unit) {
    var bmp by remember(file) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file) { bmp = withContext(Dispatchers.IO) { WriteUpEditText.decode(file, 1600) } }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CropEditor(bmp, onCancel, onDone)
    }
}

@Composable
fun CropEditor(bitmap: Bitmap?, onCancel: () -> Unit, onDone: (CropRect) -> Unit) {
    var crop by remember(bitmap) { mutableStateOf(CropRect.Full) }
    var shape by remember(bitmap) { mutableStateOf(0) }
    val ratio = shapes[shape].second
    val photoRatio = bitmap?.let { it.width.toFloat() / it.height } ?: 1f
    val accent = Hues.Journal
    val grab = with(LocalDensity.current) { 36.dp.toPx() }

    Column(Modifier.fillMaxSize().background(Color(0xFF0E0F14)).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Cancel", color = Color.White, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onCancel).padding(horizontal = 16.dp, vertical = 12.dp))
            Spacer(Modifier.weight(1f))
            Text("Crop", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Text("Done", color = Color.White, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(CircleShape).background(accent).clickable(enabled = bitmap != null) { onDone(crop) }
                    .padding(horizontal = 18.dp, vertical = 10.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            if (bitmap == null) CircularProgressIndicator(color = accent)
            else Box(Modifier.aspectRatio(photoRatio)) {
                Image(bitmap.asImageBitmap(), contentDescription = "Photo to crop", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                var dragging by remember { mutableStateOf<CropRect.Corner?>(null) }
                var moving by remember { mutableStateOf(false) }
                Canvas(
                    Modifier.fillMaxSize().pointerInput(bitmap, ratio) {
                        detectDragGestures(
                            onDragStart = { p ->
                                val w = size.width.toFloat(); val h = size.height.toFloat()
                                val c = crop
                                val corners = listOf(
                                    CropRect.Corner.TopLeft to Offset(c.l * w, c.t * h),
                                    CropRect.Corner.TopRight to Offset(c.r * w, c.t * h),
                                    CropRect.Corner.BottomLeft to Offset(c.l * w, c.b * h),
                                    CropRect.Corner.BottomRight to Offset(c.r * w, c.b * h),
                                )
                                val near = corners.minBy { (_, o) -> hypot(o.x - p.x, o.y - p.y) }
                                dragging = near.first.takeIf { hypot(near.second.x - p.x, near.second.y - p.y) < grab }
                                moving = dragging == null && p.x in c.l * w..c.r * w && p.y in c.t * h..c.b * h
                            },
                            onDragEnd = { dragging = null; moving = false },
                            onDragCancel = { dragging = null; moving = false },
                        ) { change, d ->
                            change.consume()
                            val dx = d.x / size.width; val dy = d.y / size.height
                            val corner = dragging
                            crop = when {
                                corner != null -> crop.dragged(corner, dx, dy, ratio, photoRatio)
                                moving -> crop.moved(dx, dy)
                                else -> crop
                            }
                        }
                    },
                ) {
                    val w = size.width; val h = size.height
                    val l = crop.l * w; val t = crop.t * h; val r = crop.r * w; val b = crop.b * h
                    val dim = Color.Black.copy(alpha = 0.55f)
                    drawRect(dim, Offset(0f, 0f), Size(w, t))
                    drawRect(dim, Offset(0f, b), Size(w, h - b))
                    drawRect(dim, Offset(0f, t), Size(l, b - t))
                    drawRect(dim, Offset(r, t), Size(w - r, b - t))
                    // Thirds, to help line things up.
                    val faint = Color.White.copy(alpha = 0.35f)
                    for (i in 1..2) {
                        val x = l + (r - l) * i / 3f; val y = t + (b - t) * i / 3f
                        drawLine(faint, Offset(x, t), Offset(x, b), 1.dp.toPx())
                        drawLine(faint, Offset(l, y), Offset(r, y), 1.dp.toPx())
                    }
                    drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
                    // Corner handles.
                    val arm = 18.dp.toPx(); val sw = 4.dp.toPx()
                    listOf(Triple(l, t, 1f to 1f), Triple(r, t, -1f to 1f), Triple(l, b, 1f to -1f), Triple(r, b, -1f to -1f)).forEach { (x, y, s) ->
                        drawLine(accent, Offset(x, y), Offset(x + arm * s.first, y), sw)
                        drawLine(accent, Offset(x, y), Offset(x, y + arm * s.second), sw)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            shapes.forEachIndexed { i, (label, r) ->
                val on = i == shape
                Text(
                    label, style = MaterialTheme.typography.labelLarge,
                    color = if (on) Color.White else Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.clip(CircleShape).background(if (on) accent else Color.White.copy(alpha = 0.10f))
                        .clickable { shape = i; crop = CropRect.fit(r, photoRatio) }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }
    }
}
