package app.braindump.ui

import android.provider.Settings
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/**
 * The month as a calendar of squares, like the front page but with the dates inside.
 * A day with photos shows its photo, clear, with the date small in the corner (several photos fade
 * one into the next). Other days are tinted by how full they were. Tap a day to open it.
 */
@Composable
fun MonthCalendar(
    month: YearMonth,
    heat: Map<String, Int>,
    photos: Map<String, List<File>>,
    onOpenDay: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val today = LocalDate.now()
    val offset = month.atDay(1).dayOfWeek.value - 1
    val weeks = (offset + month.lengthOfMonth() + 6) / 7
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val context = LocalContext.current
    // Respect "remove animations": photos then stay still.
    val still = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    // One shared clock, so photo days change together, quietly, every few seconds.
    var tick by remember { mutableIntStateOf(0) }
    if (!still && photos.values.any { it.size > 1 }) LaunchedEffect(Unit) {
        while (true) { delay(4000); tick++ }
    }
    val gap = 6.dp
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                Text(it, style = MaterialTheme.typography.labelSmall, color = quiet, modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        for (w in 0 until weeks) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (c in 0 until 7) {
                    val n = w * 7 + c - offset + 1
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        if (n in 1..month.lengthOfMonth()) {
                            val date = month.atDay(n)
                            val key = date.toString()
                            DaySquare(
                                n, heat[key] ?: 0, photos[key].orEmpty(), tick,
                                future = date.isAfter(today), isToday = date == today,
                                onClick = { onOpenDay(key) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DaySquare(day: Int, heat: Int, photos: List<File>, tick: Int, future: Boolean, isToday: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    val accent = Hues.Journal
    val base = Modifier.fillMaxSize().clip(shape).then(if (future) Modifier else Modifier.clickable(onClick = onClick))
    if (photos.isNotEmpty() && !future) {
        Box(base) {
            Crossfade(photos[tick % photos.size], animationSpec = tween(900), label = "day photo") { f ->
                AsyncImage(model = f, contentDescription = "Photo from day $day", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            // A soft shade in the corner so the small date stays readable on any photo.
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(
                listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent), center = Offset.Zero, radius = 90f,
            )))
            Text(
                "$day", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                style = MaterialTheme.typography.labelSmall.copy(shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 4f)),
                modifier = Modifier.align(Alignment.TopStart).padding(start = 5.dp, top = 3.dp),
            )
            if (isToday) TodayMark(Color.White, Modifier.align(Alignment.BottomCenter))
        }
        return
    }
    val fill = if (future) accent.copy(alpha = 0.05f) else heatColor(heat, accent)
    val ink = when {
        future -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        heat >= 3 -> Color.White
        heat >= 1 -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(base.background(fill), contentAlignment = Alignment.Center) {
        Text("$day", style = MaterialTheme.typography.labelLarge, color = ink)
        if (isToday) TodayMark(if (heat >= 3) Color.White else accent, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun TodayMark(color: Color, modifier: Modifier) =
    Box(modifier.padding(bottom = 4.dp).size(width = 12.dp, height = 2.dp).clip(RoundedCornerShape(1.dp)).background(color))
