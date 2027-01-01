package com.workspacehub.launcher

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Path
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.border
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Pictures of people for contact widgets, by what they are stored under. */
val LocalFaces = staticCompositionLocalOf<Map<String, HexIcon>> { emptyMap() }

/** One line that never wraps. */
@Composable
private fun Line(text: String, size: Float, faint: Boolean = false, weight: FontWeight? = null, modifier: Modifier = Modifier, struck: Boolean = false) = Text(
    text, modifier, color = LocalContentColor.current.copy(alpha = if (faint) .82f else 1f), fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis,
    textDecoration = if (struck) TextDecoration.LineThrough else null, style = lettering(size),
)

/** Sized in dp, so that text keeps its place in the artwork whatever the phone's font size. */
@Composable
private fun lettering(size: Float): androidx.compose.ui.text.TextStyle {
    val fit = (size / LocalDensity.current.fontScale).sp
    return LocalTextStyle.current.copy(fontSize = fit, lineHeight = fit * 1.18f)
}

/** The room a widget has for words, in dp at normal zoom. */
private class Room(val width: Float, val height: Float) {
    val tall get() = height > 78
    /** As large as fits, for [letters] characters taking [share] of the height. */
    fun big(letters: Int, share: Float) = minOf(height * share, width / letters / .6f)
}

/** The picture for a widget's top face, drawn again when what it shows changes. */
@Composable
fun widgetArt(widget: FieldItem.Widget, minute: State<LocalDateTime>, unit: Float): HexIcon {
    val context = LocalContext.current
    val charge = if (widget.kind == WidgetKind.Battery) batteryCharge() else null
    val space = if (widget.kind == WidgetKind.Storage) freeSpace() else null
    val report = if (widget.kind == WidgetKind.Weather) WeatherReports.of(widget.data["city"].orEmpty()) as? WeatherReports.Report.Known else null
    if (widget.kind == WidgetKind.Torch) LaunchedEffect(Unit) { Torch.watch(context) }
    val scene = sceneFor(widget, minute.value, report?.weather?.code, charge, space, Torch.on)
    return remember(scene, unit) { paintScene(scene, unit) }
}

@Composable
private fun freeSpace() = refreshed<Pair<Long, Long>?>(null, wait = { 300_000 }) { withContext(Dispatchers.IO) { storageSpace() } }.value

/** The words over a widget's artwork, in a box of [width] by [height] dp. Touches are handled by the grid. */
@Composable
fun WidgetContent(widget: FieldItem.Widget, minute: State<LocalDateTime>, width: Float, height: Float, modifier: Modifier = Modifier) {
    val room = Room(width, height)
    val paper = widget.kind == WidgetKind.Note || widget.kind == WidgetKind.Torch && Torch.on
    // On a color you chose, the words are black or white, whichever can be read.
    val ground = widget.color ?: LocalSkin.current.widgets
    val ink = ground?.on(LocalGlass.current.tone)?.ink ?: if (paper) Color(0xFF33260F) else Color.White
    val shade = if (ground != null && (widget.plain || ink != Color.White) || paper) null else Shadow(Color.Black.copy(alpha = if (ground == null) .55f else .3f), Offset(0f, 2f), 7f)
    CompositionLocalProvider(LocalContentColor provides ink) {
        ProvideTextStyle(LocalTextStyle.current.copy(shadow = shade)) {
            Box(modifier, Alignment.Center) { Face(widget, minute.value, room) }
        }
    }
}

@Composable
private fun Face(widget: FieldItem.Widget, now: LocalDateTime, room: Room) = when (widget.kind) {
    WidgetKind.Search -> Row(Modifier.fillMaxWidth().padding(horizontal = if (room.width < 100) 0.dp else 12.dp), if (room.width < 100) Arrangement.Center else Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_search), null)
        if (room.width >= 100) Line(if (room.width > 180) "Search ${widget.data["engine"] ?: SearchEngines.keys.first()}" else "Search", 16f, faint = true)
    }
    WidgetKind.Clock -> ClockFace(widget, now, room)
    WidgetKind.Analog -> AnalogFace(now, room)
    WidgetKind.Date -> DateFace(now, room)
    WidgetKind.Month -> MonthFace(now, room)
    WidgetKind.Weather -> WeatherFace(widget, now, room)
    WidgetKind.Events -> EventsFace(now, room)
    WidgetKind.Note -> Text(
        widget.data["text"].orEmpty().ifBlank { "Tap to write" }, textAlign = TextAlign.Center, maxLines = (room.height / 21).toInt().coerceAtLeast(1),
        overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Cursive, style = lettering(if (room.tall) 19f else 16f),
    )
    WidgetKind.Todo -> TodoFace(widget, room)
    WidgetKind.Countdown -> {
        val words = countdown(widget.data["date"], now.toLocalDate()) ?: "Pick a date"
        val number = words.substringBefore(' ')
        if (room.tall && number.toIntOrNull() != null) Stack {
            Line(number, room.big(number.length.coerceAtLeast(2), .5f).coerceAtMost(96f), weight = FontWeight.Light)
            Line(words.substringAfter(' '), 14f)
            Line(widget.data["title"].orEmpty(), 14f, faint = true)
        } else Stack {
            Line(words, room.big(words.length, .42f).coerceAtMost(24f), weight = FontWeight.Medium)
            if (!widget.data["title"].isNullOrBlank()) Line(widget.data["title"]!!, 12f, faint = true)
        }
    }
    WidgetKind.Phone -> Unit
    WidgetKind.Photo -> if (widget.data["picture"] == null) Line("Pick a photo", 14f) else Unit
    WidgetKind.Music -> MusicFace(room)
    WidgetKind.Battery -> batteryCharge()?.let { charge ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (charge.charging) Icon(painterResource(R.drawable.ic_bolt), "Charging", Modifier.size(20.dp))
            Line("${charge.percent}%", room.big(4, .56f).coerceAtMost(64f), weight = FontWeight.SemiBold)
        }
    } ?: Unit
    WidgetKind.Torch -> Icon(painterResource(R.drawable.ic_torch), if (Torch.on) "On" else "Off", Modifier.size((room.height * .7f).coerceIn(24f, 80f).dp))
    WidgetKind.Contact -> {
        val name = widget.data["name"] ?: "Pick someone"
        Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val face = widget.data["face"]?.let { LocalFaces.current["file:$it"] }
            Box(Modifier.size((room.height * .9f).coerceIn(30f, 96f).dp).background(LocalContentColor.current.copy(alpha = .24f), HexShape), Alignment.Center) {
                if (face != null) androidx.compose.foundation.Image(remember(face) { face.bitmap.asImageBitmap() }, null, Modifier.fillMaxSize().clipHex(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                else if (widget.data["name"] == null) Icon(painterResource(R.drawable.ic_call), null, Modifier.size(18.dp)) else Line(name.take(1).uppercase(), 18f, weight = FontWeight.SemiBold)
            }
            if (room.width > 100) Column {
                Line(name, 16f, weight = FontWeight.Medium)
                ChatApp.named(widget.data["via"])?.takeIf { it != ChatApp.Other }?.let { Line(it.title, 11f, faint = true) }
            }
        }
    }
    WidgetKind.Storage -> {
        val context = LocalContext.current
        freeSpace()?.let { (free, _) ->
            Stack {
                Line(Formatter.formatShortFileSize(context, free), room.big(6, .5f).coerceAtMost(40f), weight = FontWeight.SemiBold)
                Line("free", 12f, faint = true)
            }
        } ?: Unit
    }
}

@Composable
private fun Stack(content: @Composable ColumnScope.() -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally, content = content)

@Composable
private fun DateFace(now: LocalDateTime, room: Room) {
    fun say(pattern: String) = now.format(DateTimeFormatter.ofPattern(pattern))
    if (!room.tall) Line(say(if (room.width > 220) "EEEE, d MMMM" else if (room.width > 130) "EEE, d MMM" else "d MMM"), 20f, weight = FontWeight.Medium)
    else Stack {
        Line(say("EEEE"), 17f, weight = FontWeight.Medium)
        Line("${now.dayOfMonth}", room.big(2, .52f).coerceAtMost(110f), weight = FontWeight.Light)
        Line(say("MMMM"), 15f)
    }
}

@Composable
private fun ClockFace(widget: FieldItem.Widget, now: LocalDateTime, room: Room) {
    val there = timeIn(widget.data["zone"], now)
    val time = there.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm"))
    val under = widget.data["zone"]?.let(::cityName) ?: there.format(DateTimeFormatter.ofPattern("EEE, d MMM"))
    Stack {
        Line(time, room.big(5, if (room.tall) .56f else .72f).coerceAtMost(110f), weight = FontWeight.Light)
        if (room.tall) Line(under, 15f)
    }
}

/** "Europe/Nicosia" becomes "Nicosia". */
fun cityName(zone: String) = zone.substringAfterLast('/').replace('_', ' ')

@Composable
private fun AnalogFace(now: LocalDateTime, room: Room, ink: Color = LocalContentColor.current) = Canvas(Modifier.size(minOf(room.width, room.height * 1.12f).dp)) {
    val reach = size.minDimension / 2
    fun hand(turn: Float, from: Float, to: Float, width: Float, color: Color = ink) {
        val a = (turn * 2 * PI).toFloat()
        val way = Offset(sin(a), -cos(a)) * reach
        drawLine(color, size.center + way * from, size.center + way * to, width * reach, StrokeCap.Round)
    }
    // A dim hexagonal dial, with its corners at the even hours.
    val dial = Path().apply { corners.forEachIndexed { i, p -> (size.center + p * reach).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }
    drawPath(dial, (if (ink == Color.White) Color.Black else Color.White).copy(alpha = .3f))
    drawPath(dial, ink.copy(alpha = .5f), style = Stroke(.025f * reach))
    for (i in 0 until 12) hand(i / 12f, if (i % 2 == 0) .78f else .74f, if (i % 2 == 0) .88f else .78f, if (i % 2 == 0) .05f else .025f, ink.copy(alpha = .8f))
    hand((now.hour % 12 + now.minute / 60f) / 12, 0f, .42f, .085f)
    hand(now.minute / 60f, 0f, .68f, .055f)
    drawCircle(if (ink == Color.White) Color(0xFFFFC25C) else ink, .075f * reach)
}

@Composable
private fun MonthFace(now: LocalDateTime, room: Room) {
    val rows = monthRows(YearMonth.from(now))
    val high = ((room.height - 20) / rows.size).coerceIn(12f, 34f)
    val wide = (room.width / 7).coerceIn(14f, 44f)
    val letters = minOf(high * .62f, wide * .5f)
    val ink = LocalContentColor.current
    Stack {
        Line(now.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault()), 15f, weight = FontWeight.SemiBold)
        for (week in rows) Row {
            for (day in week) Box(Modifier.size(wide.dp, high.dp), Alignment.Center) {
                val today = day == now.dayOfMonth
                if (today) Box(Modifier.size(minOf(high * 1.12f, wide).dp).background(ink, HexShape))
                if (day != null) Text("$day", color = if (!today) ink else if (ink == Color.White) Color.Black else Color.White, style = lettering(letters).copy(shadow = if (today) null else LocalTextStyle.current.shadow), softWrap = false)
            }
        }
    }
}

@Composable
private fun WeatherFace(widget: FieldItem.Widget, now: LocalDateTime, room: Room) {
    val city = widget.data["city"].orEmpty()
    LaunchedEffect(city, now) { if (city.isNotBlank()) WeatherReports.refresh(city) }
    val fahrenheit = widget.data["units"] == "F"
    when (val report = WeatherReports.of(city)) {
        is WeatherReports.Report.Known -> {
            val w = report.weather
            val range = "${degrees(w.high, fahrenheit)} / ${degrees(w.low, fahrenheit)}"
            if (room.tall) Stack {
                Line(w.place, 15f, weight = FontWeight.Medium)
                Line(degrees(w.now, fahrenheit), room.big(3, .5f).coerceAtMost(110f), weight = FontWeight.Light)
                Line(if (room.width > 150) "${w.words}, $range" else w.words, 14f)
                if (room.width <= 150) Line(range, 13f, faint = true)
            } else Row(Modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Line(degrees(w.now, fahrenheit), 28f)
                if (room.width > 130) Column { Line(w.words, 13f); Line(range, 12f, faint = true) }
            }
        }
        WeatherReports.Report.NoSuchPlace -> Text("Can't find $city", textAlign = TextAlign.Center, maxLines = 2, style = lettering(14f))
        WeatherReports.Report.Offline -> Text("Weather is offline", textAlign = TextAlign.Center, maxLines = 2, style = lettering(14f))
        null -> Line("Weather", 14f)
    }
}

@Composable
private fun EventsFace(now: LocalDateTime, room: Room) {
    val context = LocalContext.current
    val allowed = remember(now, CalendarAccess.version) { context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED }
    if (!allowed) return Text("Tap to show your calendar", textAlign = TextAlign.Center, maxLines = 2, style = lettering(15f))
    val limit = (room.height / 40).toInt().coerceIn(1, 12)
    val events by refreshed<List<Event>?>(null, limit, wait = { 120_000 }) { withContext(Dispatchers.IO) { nextEvents(context, limit) } }
    val list = events ?: return
    if (list.isEmpty()) return Line("Nothing this week", 15f)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
        for (event in list) Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(4.dp, 28.dp).background(Color(0xFFFFC25C), CircleShape))
            Column(Modifier.padding(start = 8.dp)) {
                Line(event.title, 14f, weight = FontWeight.Medium)
                Line(event.at(now, context), 12f, faint = true)
            }
        }
    }
}

/** When it starts, such as "Today 14:30". */
fun Event.at(now: LocalDateTime, context: android.content.Context): String {
    // All-day events are stored at midnight UTC, whatever the phone's time zone.
    val from = Instant.ofEpochMilli(start).atZone(if (allDay) ZoneId.of("UTC") else ZoneId.systemDefault())
    val day = if (from.toLocalDate() == now.toLocalDate()) "Today" else from.format(DateTimeFormatter.ofPattern("EEE"))
    return day + if (allDay) "" else from.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) " HH:mm" else " h:mm a"))
}

/** Counts up when calendar permission is answered, so that widgets look again. */
object CalendarAccess {
    var version by mutableIntStateOf(0)
}

@Composable
private fun TodoFace(widget: FieldItem.Widget, room: Room) {
    val tasks = readTasks(widget.data["tasks"]).sortedBy { it.done }
    if (tasks.isEmpty()) return Line("Tap to add a task", 15f)
    val fits = (room.height / 20).toInt().coerceAtLeast(1)
    val more = tasks.size > fits && fits > 1
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
        for (task in tasks.take(if (more) fits - 1 else fits)) Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(11.dp).then(if (task.done) Modifier.background(LocalContentColor.current.copy(alpha = .7f), HexShape) else Modifier.border(1.5.dp, LocalContentColor.current, HexShape)))
            Line(task.text, 14.5f, faint = task.done, modifier = Modifier.padding(start = 8.dp), struck = task.done)
        }
        if (more) Line("${tasks.size - fits + 1} more", 12f, faint = true, modifier = Modifier.padding(start = 19.dp))
    }
}

@Composable
private fun MusicFace(room: Room) {
    val context = LocalContext.current
    val ink = LocalContentColor.current
    val playing by refreshed(false, wait = { 1_500 }) { context.getSystemService(AudioManager::class.java).isMusicActive }
    Box(contentAlignment = Alignment.Center) {
        if (playing) {
            val beat by rememberInfiniteTransition(label = "beat").animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(2_400, easing = LinearEasing)), label = "beat")
            Canvas(Modifier.fillMaxSize()) {
                val bars = (size.width / 9.dp.toPx()).toInt()
                for (i in 0 until bars) {
                    // Whole-number speeds, so that the loop has no jump in it.
                    val tall = size.height * (.12f + .3f * (1 + sin(beat * (1 + i % 3) + i * 1.7f)) / 2)
                    val x = (i + .5f) * size.width / bars
                    drawLine(ink.copy(alpha = .35f), Offset(x, size.height), Offset(x, size.height - tall), 4.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            for ((icon, label) in listOf(
                R.drawable.ic_previous to "Previous", (if (playing) R.drawable.ic_pause else R.drawable.ic_play) to if (playing) "Pause" else "Play", R.drawable.ic_next to "Next",
            )) Box(Modifier.weight(1f), Alignment.Center) { Icon(painterResource(icon), label, Modifier.size(minOf(room.height * .8f, room.width / 4).coerceIn(18f, 64f).dp)) }
        }
    }
}
