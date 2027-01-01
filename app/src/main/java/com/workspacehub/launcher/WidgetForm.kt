package com.workspacehub.launcher

import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The kinds of widget, to pick one to add. [onPhone] gets one that another app offers. */
@Composable
fun WidgetList(onPick: (WidgetKind) -> Unit, onPhone: (PhoneWidget) -> Unit, onBack: () -> Unit) {
    var phone by remember { mutableStateOf(false) }
    val widgets = LocalPhoneWidgets.current
    if (phone && widgets != null) return PhoneWidgetList(widgets, onPhone) { phone = false }
    androidx.activity.compose.BackHandler(onBack = onBack)
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TitleRow("Add a widget", "Back", onBack)
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (widgets != null) item { Link(WidgetKind.Phone.title, WidgetKind.Phone.about, "layout-grid", 0xFF7A63E8, Modifier.clip(CardShape).background(colors.surfaceContainerHigh)) { phone = true } }
            item { Text("Made for WorkspaceHub", Modifier.padding(start = 8.dp, top = 12.dp), colors.primary, style = MaterialTheme.typography.titleSmall) }
            items(WidgetKind.entries - WidgetKind.Phone) { kind -> Link(kind.title, kind.about, kind.glyph, kind.hue, Modifier.clip(CardShape).background(colors.surfaceContainer)) { onPick(kind) } }
        }
    }
}

private val WidgetKind.glyph get() = when (this) {
    WidgetKind.Search -> "search"; WidgetKind.Clock, WidgetKind.Analog -> "clock"; WidgetKind.Date, WidgetKind.Month -> "calendar"; WidgetKind.Weather -> "cloud"; WidgetKind.Events -> "calendar-event"
    WidgetKind.Note -> "notes"; WidgetKind.Todo -> "clipboard-list"; WidgetKind.Countdown -> "target"; WidgetKind.Photo -> "photo"; WidgetKind.Music -> "music"; WidgetKind.Battery -> "bolt"
    WidgetKind.Torch -> "bulb"; WidgetKind.Contact -> "user"; WidgetKind.Storage -> "database"; WidgetKind.Phone -> "layout-grid"
}

/** Sets a widget's color and whatever its kind needs. [onSave] gets a new photo when one was picked. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WidgetForm(old: FieldItem.Widget, isNew: Boolean, installed: Set<String>, onSave: (FieldItem.Widget, Picked?) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var widget by remember { mutableStateOf(old) }
    var photo by remember { mutableStateOf<Picked?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val kind = widget.kind
    val person = remember { ContactChoice(ChatApp.named(old.data["via"]) ?: ChatApp.Call, old.data["name"].orEmpty(), old.data["to"] ?: old.data["number"].orEmpty()) }
    fun set(key: String, value: String?) {
        widget = widget.copy(data = if (value == null) widget.data - key else widget.data + (key to value))
    }

    val whole = LocalWhole.current
    val cropper = rememberCropper(if (kind == WidgetKind.Contact) Frame.Hexagon else Frame.of(widget.shape), if (kind == WidgetKind.Contact) 640 else 1100, note = { note = it }) { photo = it }
    /** Chooses a picture, and crops the one chosen or kept under [old]. */
    @Composable fun PictureButtons(old: String?) {
        SideButton(cropper.pick) { Text(if (photo != null) "Picture chosen. Change it" else if (old != null) "Change the picture" else "Choose a picture") }
        if (photo != null || old != null) TextButton({
            (photo?.let { (it.whole ?: it.bitmap) to (it.cut ?: Cut()) } ?: old?.let(whole))?.let { cropper.again(it.first, it.second) }
        }) { Text("Crop it") }
    }

    FormPage(if (isNew) "Add: ${widget.name}" else "Edit: ${widget.name}", onBack) {
        if (kind != WidgetKind.Phone) Text(kind.about, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (kind) {
            WidgetKind.Search -> Choices("Search with", SearchEngines.keys.toList(), widget.data["engine"] ?: SearchEngines.keys.first()) { set("engine", it) }
            WidgetKind.Clock -> ZoneField(widget.data["zone"]) { set("zone", it) }
            WidgetKind.Weather -> {
                TextLine("City", widget.data["city"]) { set("city", it) }
                val american = Locale.getDefault().country == "US"
                LaunchedEffect(Unit) { if (widget.data["units"] == null) set("units", if (american) "F" else "C") }
                Choices("Temperature", listOf("C", "F"), widget.data["units"] ?: "C") { set("units", it) }
                Text("Weather data by Open-Meteo.com", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            WidgetKind.Note -> OutlinedTextField(widget.data["text"].orEmpty(), { set("text", it.take(300)) }, Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 3)
            WidgetKind.Countdown -> {
                TextLine("What for", widget.data["title"]) { set("title", it) }
                DateField(widget.data["date"]) { set("date", it) }
            }
            WidgetKind.Photo -> PictureButtons(widget.data["picture"])
            WidgetKind.Contact -> {
                ContactFields(person, installed, onPhoto = { photo = Picked(it) })
                val faces = LocalFaces.current
                val face = remember(photo) { photo?.let { Logo.ofPicture(it.bitmap, it.cut != null).at(IconStyle(), 256) } } ?: widget.data["face"]?.let { faces["file:$it"] }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    HexBadge(face, person.name, Color(person.app.color), 84)
                    Column { PictureButtons(widget.data["face"]); if (face != null) TextButton({ photo = null; set("face", null) }) { Text("Use a letter instead") } }
                }
                ContactPhotoButton(person.name, person.to) { photo = Picked(it) }
            }
            WidgetKind.Phone -> PhoneFields(widget, ::set)
            else -> Unit
        }
        note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (kind == WidgetKind.Phone) Text("Color around it", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        if (kind != WidgetKind.Photo || widget.data["picture"] == null && photo == null) ColorRow(widget.color, listOf((if (kind == WidgetKind.Phone) "Matches the widget" else "Its own colors") to SLATE) + Paints) { widget = widget.copy(color = it) }
        val ready = when (kind) {
            WidgetKind.Weather -> !widget.data["city"].isNullOrBlank()
            WidgetKind.Countdown -> widget.data["date"] != null
            WidgetKind.Contact -> person.name.isNotBlank() && person.app.address(person.to, context::withCountryCode) != null
            WidgetKind.Photo -> photo != null || widget.data["picture"] != null
            else -> true
        }
        MainButton({
            // The ring starts closing on the day you set it up.
            if (kind == WidgetKind.Countdown && (isNew || widget.data["date"] != old.data["date"])) set("from", LocalDate.now().toString())
            if (kind == WidgetKind.Contact) widget = widget.copy(data = widget.data - "number" + mapOf("via" to person.app.name, "name" to person.name.trim(), "to" to person.to.trim()))
            onSave(widget, photo)
        }, enabled = ready) { Text(if (isNew) "Choose its area" else "Save") }
    }
}

@Composable
private fun TextLine(label: String, value: String?, onChange: (String) -> Unit) =
    OutlinedTextField(value.orEmpty(), { onChange(it.take(60)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(label: String, options: List<String>, selected: String, onPick: (String) -> Unit) = Column {
    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in options) Chip(option == selected, { onPick(option) }, { Text(option) })
    }
}

@Composable
private fun ZoneField(zone: String?, onPick: (String?) -> Unit) {
    var text by remember { mutableStateOf(zone?.let(::cityName).orEmpty()) }
    val zones = remember { ZoneId.getAvailableZoneIds().filter { '/' in it && !it.startsWith("Etc/") && !it.startsWith("System") }.sorted() }
    OutlinedTextField(
        text, { text = it; onPick(null) }, Modifier.fillMaxWidth(), label = { Text("City") }, singleLine = true,
        supportingText = { Text(if (zone != null) "Showing the time in ${cityName(zone)}" else if (text.isBlank()) "Leave empty for the time here" else "Pick a city below") },
    )
    if (zone == null && text.isNotBlank()) {
        val found = zones.filter { cityName(it).contains(text.trim(), ignoreCase = true) }.take(5)
        if (found.isEmpty()) Text("No match. Try the biggest city in that time zone.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (id in found) Text(
            "${cityName(id)}, ${id.substringBefore('/')}",
            Modifier.clickable(role = Role.Button) { text = cityName(id); onPick(id) }.fillMaxWidth().padding(vertical = 12.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(date: String?, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val chosen = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    SideButton({ open = true }) { Text(chosen?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) ?: "Pick a date") }
    if (open) {
        // The picker counts in UTC, so convert in UTC too or the day can slip.
        val state = rememberDatePickerState((chosen ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            { open = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

/** Typing into a search bar widget. */
@Composable
fun SearchPage(engine: String?, onGo: (String) -> Unit, onBack: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun go() { if (text.isNotBlank()) onGo(searchAddress(engine, text)) }
    FormPage("Search ${engine ?: SearchEngines.keys.first()}", onBack) {
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("Search or web address") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go() }),
        )
        MainButton(::go, enabled = text.isNotBlank()) { Text("Search") }
    }
}

/** Working on a to-do list widget. Changes are kept as you make them. */
@Composable
fun TaskPage(widget: FieldItem.Widget, onChange: (FieldItem.Widget) -> Unit, onBack: () -> Unit) = FormPage("To-do list", onBack) {
    TaskList(widget.data["tasks"]) { onChange(widget.copy(data = widget.data + ("tasks" to it))) }
}

@Composable
fun TaskList(saved: String?, onChange: (String) -> Unit) = Column {
    var text by remember { mutableStateOf("") }
    val tasks = readTasks(saved)
    fun save(to: List<Task>) = onChange(writeTasks(to))
    fun add() {
        if (text.isNotBlank()) save(tasks + Task(text.trim(), false))
        text = ""
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            text, { text = it.take(120) }, Modifier.weight(1f), label = { Text("New task") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
        )
        TextButton(::add, enabled = text.isNotBlank()) { Text("Add") }
    }
    tasks.forEachIndexed { i, task ->
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { save(tasks.mapIndexed { j, t -> if (i == j) t.copy(done = !t.done) else t }) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(task.done, null, Modifier.padding(vertical = 12.dp))
            Text(task.text, Modifier.weight(1f).padding(start = 12.dp))
        }
    }
    if (tasks.any { it.done }) TextButton({ save(tasks.filterNot { it.done }) }) { Text("Clear finished tasks") }
}

/** How another app's widget lies on its hexagons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneFields(widget: FieldItem.Widget, set: (String, String?) -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val widgets = LocalPhoneWidgets.current
    val activity = LocalContext.current as? android.app.Activity
    val theme = LocalSkin.current.theme
    @Composable fun Heading(text: String) = Text(text, color = quiet, style = MaterialTheme.typography.labelLarge)
    Text("${widget.data["app"] ?: "The app"} draws this widget, so what it says can only be changed there.", color = quiet)
    Heading("On its hexagons")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (fit in WidgetFit.entries) Chip(widget.fit == fit, { set("fit", fit.name) }, { Text(fit.title) }) }
    if (widget.fit == WidgetFit.Filled) Text("The corners that stick out of the hexagons are cut off.", color = quiet, style = MaterialTheme.typography.bodyMedium)
    val scale = widget.data["scale"]?.toFloatOrNull() ?: 1f
    Heading("Size of its content, ${(scale * 100).roundToInt()}%")
    Slide(scale, { set("scale", "${(it * 20).roundToInt() / 20f}") }, "Size of its content", .5f..1.5f)
    if (widget.fit == WidgetFit.Whole) {
        val round = widget.data["round"]?.toFloatOrNull() ?: 16f
        Heading("Round corners")
        Slide(round, { set("round", "${it.roundToInt()}") }, "Round corners", 0f..40f)
    }
    Heading("Colors")
    val tint = widget.data["tint"]
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(tint == null, { set("tint", null) }, { Text("Its own") })
        Chip(tint == "theme", { set("tint", "theme") }, { Text("Your theme") })
        Chip(tint?.toIntOrNull() != null, { set("tint", "${theme.first}") }, { Text("One color") })
    }
    tint?.toIntOrNull()?.let { color -> ColorChoice(color, Color(theme.first), Paints, "Widget: ") { set("tint", "${it ?: theme.first}") } }
    val id = widget.phoneId
    if (id != null && activity != null && widgets?.canConfigure(id) == true) SideButton({ widgets.configure(activity, id, again = true) }) { Text("The widget's own settings") }
}
