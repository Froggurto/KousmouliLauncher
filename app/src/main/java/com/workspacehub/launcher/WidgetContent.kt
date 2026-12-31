package com.workspacehub.launcher

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** One line that never wraps. */
@Composable
private fun Line(text: String, size: TextUnit, faint: Boolean = false, weight: FontWeight? = null, modifier: Modifier = Modifier, align: TextAlign? = null, struck: Boolean = false) = Text(
    text, modifier, color = LocalContentColor.current.copy(alpha = if (faint) .72f else 1f), fontSize = size, lineHeight = size * 1.2f, fontWeight = weight,
    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align, textDecoration = if (struck) TextDecoration.LineThrough else null,
)

/** Two pieces of text: stacked in a tall widget, side by side in a bar. */
@Composable
private fun Two(tall: Boolean, first: @Composable () -> Unit, second: @Composable () -> Unit) =
    if (tall) Column(horizontalAlignment = Alignment.CenterHorizontally) { first(); second() }
    else Row(Modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { first(); second() }

/** What a widget shows. Touches are handled by the grid, so nothing in here is tappable by itself. */
@Composable
fun WidgetContent(widget: FieldItem.Widget, minute: State<LocalDateTime>, modifier: Modifier = Modifier) {
    val ink = if (Color(widget.color).luminance() > .5f) Color(0xFF101418) else Color(0xFFF2F4F6)
    CompositionLocalProvider(LocalContentColor provides ink) {
        Box(modifier, Alignment.Center) {
            when (widget.kind) {
                WidgetKind.Search -> SearchFace(widget)
                WidgetKind.Clock -> ClockFace(widget, minute.value)
                WidgetKind.Analog -> AnalogFace(minute.value)
                WidgetKind.Date -> if (!widget.tall) DateBar(widget, minute.value) else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Line(minute.value.format(DateTimeFormatter.ofPattern("EEEE")), 17.sp, weight = FontWeight.Medium)
                    Line("${minute.value.dayOfMonth}", 58.sp, weight = FontWeight.Light)
                    Line(minute.value.format(DateTimeFormatter.ofPattern("MMMM")), 15.sp, faint = true)
                }
                WidgetKind.Month -> MonthFace(minute.value)
                WidgetKind.Weather -> WeatherFace(widget, minute.value)
                WidgetKind.Events -> EventsFace(widget, minute.value)
                WidgetKind.Note -> Text(
                    widget.data["text"].orEmpty().ifBlank { "Tap to write" }, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
                    maxLines = if (widget.tall) 7 else 2, overflow = TextOverflow.Ellipsis,
                )
                WidgetKind.Todo -> TodoFace(widget)
                WidgetKind.Countdown -> Two(
                    widget.tall,
                    { Line(countdown(widget.data["date"], minute.value.toLocalDate()) ?: "Pick a date", if (widget.tall) 26.sp else 20.sp, weight = FontWeight.Medium) },
                    { Line(widget.data["title"].orEmpty(), 14.sp, faint = true) },
                )
                WidgetKind.Photo -> if (widget.data["picture"] == null) Line("Pick a photo", 14.sp)
                WidgetKind.Music -> MusicFace()
                WidgetKind.Battery -> batteryCharge()?.let { charge ->
                    Row(Modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                        if (charge.charging) Icon(painterResource(R.drawable.ic_bolt), "Charging", Modifier.size(18.dp))
                        Line("${charge.percent}%", 20.sp, weight = FontWeight.Medium)
                        if (widget.width > 2) Line("battery", 14.sp, faint = true)
                    }
                }
                WidgetKind.Torch -> {
                    val context = LocalContext.current
                    LaunchedEffect(Unit) { Torch.watch(context) }
                    Box(Modifier.size(42.dp).background(if (Torch.on) Color(0xFFF2C84B) else Color.Transparent, CircleShape), Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_torch), if (Torch.on) "On" else "Off", tint = if (Torch.on) Color.Black else ink)
                    }
                }
                WidgetKind.Contact -> Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_call), null, Modifier.size(20.dp))
                    if (widget.width > 1) Line(widget.data["name"] ?: "Pick someone", 15.sp)
                }
                WidgetKind.Storage -> {
                    val context = LocalContext.current
                    val space by refreshed<Pair<Long, Long>?>(null, wait = { 300_000 }) { withContext(Dispatchers.IO) { storageSpace() } }
                    space?.let { (free, all) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Line("${Formatter.formatShortFileSize(context, free)} free", 15.sp, weight = FontWeight.Medium)
                            if (all > 0) Meter(1 - free.toFloat() / all)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Meter(full: Float) {
    val ink = LocalContentColor.current
    Canvas(Modifier.padding(top = 5.dp).width(76.dp).height(5.dp)) {
        fun line(to: Float, alpha: Float) = drawLine(ink.copy(alpha = alpha), Offset(size.height / 2, size.height / 2), Offset(to, size.height / 2), size.height, StrokeCap.Round)
        line(size.width - size.height / 2, .25f)
        line((size.width * full).coerceIn(size.height / 2, size.width - size.height / 2), 1f)
    }
}

@Composable
private fun SearchFace(widget: FieldItem.Widget) = Row(
    Modifier.fillMaxWidth(), if (widget.width == 1) Arrangement.Center else Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Icon(painterResource(R.drawable.ic_search), null)
    if (widget.width > 1) Line(if (widget.width > 3) "Search ${widget.data["engine"] ?: SearchEngines.keys.first()}" else "Search", 16.sp, faint = true)
}

@Composable
private fun DateBar(widget: FieldItem.Widget, now: LocalDateTime) =
    Line(now.format(DateTimeFormatter.ofPattern(if (widget.width > 3) "EEEE, d MMMM" else if (widget.width == 3) "EEE, d MMM" else "d MMM")), 19.sp, weight = FontWeight.Medium)

@Composable
private fun ClockFace(widget: FieldItem.Widget, now: LocalDateTime) {
    val zone = widget.data["zone"]?.let { runCatching { ZoneId.of(it) }.getOrNull() }
    val there = if (zone == null) now else ZonedDateTime.of(now, ZoneId.systemDefault()).withZoneSameInstant(zone).toLocalDateTime()
    val pattern = if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm"
    val city = zone?.let { cityName(it.id) }
    Two(
        widget.tall, { Line(there.format(DateTimeFormatter.ofPattern(pattern)), if (widget.tall) 46.sp else 30.sp, weight = FontWeight.Light) },
        { if (city != null && (widget.tall || widget.width > 2)) Line(city, 14.sp, faint = true) else if (widget.tall) Line(there.format(DateTimeFormatter.ofPattern("EEE, d MMM")), 14.sp, faint = true) },
    )
}

/** "Europe/Nicosia" becomes "Nicosia". */
fun cityName(zone: String) = zone.substringAfterLast('/').replace('_', ' ')

@Composable
private fun AnalogFace(now: LocalDateTime) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(140.dp)) {
        fun hand(turn: Float, from: Float, to: Float, width: Float, alpha: Float = 1f) {
            val a = (turn * 2 * PI).toFloat()
            val way = Offset(sin(a), -cos(a)) * (size.minDimension / 2)
            drawLine(ink.copy(alpha = alpha), size.center + way * from, size.center + way * to, width.dp.toPx(), StrokeCap.Round)
        }
        for (i in 0 until 12) hand(i / 12f, if (i % 3 == 0) .86f else .92f, .98f, if (i % 3 == 0) 3f else 1.5f, .7f)
        hand((now.hour % 12 + now.minute / 60f) / 12, 0f, .5f, 5f)
        hand(now.minute / 60f, 0f, .78f, 3f)
        drawCircle(ink, 4.dp.toPx())
    }
}

@Composable
private fun MonthFace(now: LocalDateTime) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    val ink = LocalContentColor.current
    val paper = if (ink.luminance() > .5f) Color.Black else Color.White
    Line(now.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault()), 14.sp, weight = FontWeight.Medium)
    Spacer(Modifier.height(2.dp))
    for (week in monthRows(YearMonth.from(now))) Row {
        for (day in week) Box(Modifier.size(24.dp, 20.dp), Alignment.Center) {
            val today = day == now.dayOfMonth
            if (today) Box(Modifier.size(20.dp).background(ink, CircleShape))
            if (day != null) Text("$day", color = if (today) paper else ink, fontSize = 11.sp, lineHeight = 12.sp)
        }
    }
}

@Composable
private fun WeatherFace(widget: FieldItem.Widget, now: LocalDateTime) {
    val city = widget.data["city"].orEmpty()
    LaunchedEffect(city, now) { if (city.isNotBlank()) WeatherReports.refresh(city) }
    val fahrenheit = widget.data["units"] == "F"
    when (val report = WeatherReports.of(city)) {
        is WeatherReports.Report.Known -> {
            val w = report.weather
            Two(
                widget.tall, { Line(degrees(w.now, fahrenheit), if (widget.tall) 44.sp else 28.sp, weight = FontWeight.Light) },
                {
                    Column(horizontalAlignment = if (widget.tall) Alignment.CenterHorizontally else Alignment.Start) {
                        if (widget.tall) Line(w.place, 15.sp, weight = FontWeight.Medium)
                        if (widget.tall || widget.width > 2) Line(w.words, 13.sp)
                        Line("${degrees(w.high, fahrenheit)} / ${degrees(w.low, fahrenheit)}", 13.sp, faint = true)
                    }
                },
            )
        }
        WeatherReports.Report.NoSuchPlace -> Text("Can't find $city", fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2)
        WeatherReports.Report.Offline -> Text("Weather is offline", fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2)
        null -> Line("Weather", 14.sp, faint = true)
    }
}

@Composable
private fun EventsFace(widget: FieldItem.Widget, now: LocalDateTime) {
    val context = LocalContext.current
    val allowed = remember(now, CalendarAccess.version) { context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED }
    if (!allowed) return Text("Tap to show your calendar", fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 2)
    val limit = if (widget.tall) 3 else 1
    val events by refreshed<List<Event>?>(null, limit, wait = { 120_000 }) { withContext(Dispatchers.IO) { nextEvents(context, limit) } }
    val list = events ?: return
    if (list.isEmpty()) return Line("Nothing this week", 14.sp, faint = true)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
        for (event in list) Column {
            // All-day events are stored at midnight UTC, whatever the phone's time zone.
            val start = Instant.ofEpochMilli(event.start).atZone(if (event.allDay) ZoneId.of("UTC") else ZoneId.systemDefault())
            val day = if (start.toLocalDate() == now.toLocalDate()) "Today" else start.format(DateTimeFormatter.ofPattern("EEE"))
            val time = if (event.allDay) "" else start.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) " HH:mm" else " h:mm a"))
            Line(event.title, 14.sp, weight = FontWeight.Medium)
            Line(day + time, 12.sp, faint = true)
        }
    }
}

/** Counts up when calendar permission is answered, so that widgets look again. */
object CalendarAccess {
    var version by mutableIntStateOf(0)
}

@Composable
private fun TodoFace(widget: FieldItem.Widget) {
    val tasks = readTasks(widget.data["tasks"]).sortedBy { it.done }
    val room = if (widget.tall) 6 else 1
    if (tasks.isEmpty()) return Line("Tap to add a task", 14.sp, faint = true)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) {
        for (task in tasks.take(if (tasks.size > room && widget.tall) room - 1 else room)) Row(verticalAlignment = Alignment.CenterVertically) {
            val ink = LocalContentColor.current
            Canvas(Modifier.size(9.dp)) { if (task.done) drawCircle(ink.copy(alpha = .5f)) else drawCircle(ink, style = androidx.compose.ui.graphics.drawscope.Stroke(1.3.dp.toPx())) }
            Line(task.text, 14.sp, faint = task.done, modifier = Modifier.padding(start = 8.dp), struck = task.done)
        }
        if (tasks.size > room && widget.tall) Line("${tasks.size - room + 1} more", 12.sp, faint = true, modifier = Modifier.padding(start = 17.dp))
    }
}

@Composable
private fun MusicFace() {
    val context = LocalContext.current
    val playing by refreshed(false, wait = { 1_500 }) { context.getSystemService(AudioManager::class.java).isMusicActive }
    Row(Modifier.fillMaxWidth()) {
        for ((icon, label) in listOf(
            R.drawable.ic_previous to "Previous", (if (playing) R.drawable.ic_pause else R.drawable.ic_play) to if (playing) "Pause" else "Play", R.drawable.ic_next to "Next",
        )) Box(Modifier.weight(1f), Alignment.Center) { Icon(painterResource(icon), label, Modifier.size(30.dp)) }
    }
}
