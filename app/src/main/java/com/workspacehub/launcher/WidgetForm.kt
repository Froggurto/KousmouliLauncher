package com.workspacehub.launcher

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The kinds of widget, to pick one to add. */
@Composable
fun WidgetList(onPick: (WidgetKind) -> Unit, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TitleRow("Add a widget", "Back", onBack)
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            items(WidgetKind.entries) { kind ->
                Column(Modifier.clickable(role = Role.Button) { onPick(kind) }.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                    Text(kind.title, style = MaterialTheme.typography.bodyLarge)
                    Text(kind.about, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** Sets a widget's size, color and whatever its kind needs. [onSave] gets a new photo when one was picked. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WidgetForm(old: FieldItem.Widget, isNew: Boolean, onSave: (FieldItem.Widget, Bitmap?) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var widget by remember { mutableStateOf(old) }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val kind = widget.kind
    fun set(key: String, value: String?) {
        widget = widget.copy(data = if (value == null) widget.data - key else widget.data + (key to value))
    }

    FormPage(if (isNew) "Add: ${kind.title}" else "Edit: ${kind.title}", onBack) {
        Text(kind.about, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            WidgetKind.Photo -> {
                val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
                    if (uri != null) readPicture(context, uri).let { if (it != null) photo = it else note = "That picture couldn't be read." }
                }
                OutlinedButton({ picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) {
                    Text(if (photo != null) "Picture chosen. Change it" else if (widget.data["picture"] != null) "Change the picture" else "Choose a picture")
                }
            }
            WidgetKind.Contact -> {
                val picker = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
                    val uri = result.data?.data
                    if (result.resultCode == Activity.RESULT_OK && uri != null) runCatching {
                        context.contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)!!.use {
                            check(it.moveToFirst())
                            widget = widget.copy(data = widget.data + ("name" to it.getString(0)) + ("number" to it.getString(1)))
                        }
                    }.onFailure { note = "That contact couldn't be read." }
                }
                OutlinedButton({ runCatching { picker.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI)) }.onFailure { note = "No contacts app was found." } }) {
                    Text(widget.data["name"] ?: "Pick someone")
                }
            }
            else -> Unit
        }
        note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        WidthPicker(widget.width, kind.narrowest..WIDEST_WIDGET, Color(widget.color)) { widget = widget.copy(width = it) }
        if (kind.rows == Rows.Either) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Three rows tall", Modifier.weight(1f))
            Switch(widget.tall, { widget = widget.copy(tall = it) })
        }
        if (kind != WidgetKind.Photo || widget.data["picture"] == null && photo == null) ColorRow(widget.color, listOf("Dark" to SLATE) + Paints) { widget = widget.copy(color = it) }
        val ready = when (kind) {
            WidgetKind.Weather -> !widget.data["city"].isNullOrBlank()
            WidgetKind.Countdown -> widget.data["date"] != null
            WidgetKind.Contact -> widget.data["number"] != null
            WidgetKind.Photo -> photo != null || widget.data["picture"] != null
            else -> true
        }
        Button({ onSave(widget, photo) }, enabled = ready) { Text(if (isNew) "Add" else "Save") }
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
        for (option in options) FilterChip(option == selected, { onPick(option) }, { Text(option) })
    }
}

/** A row of hexagons: tap one to make the widget reach that far. */
@Composable
private fun WidthPicker(width: Int, allowed: IntRange, color: Color, onPick: (Int) -> Unit) = Column {
    Text("$width hexagon${if (width == 1) "" else "s"} wide", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
    Row(Modifier.fillMaxWidth()) {
        for (n in 1..WIDEST_WIDGET) Box(
            Modifier.weight(1f).height(48.dp).clickable(enabled = n in allowed, role = Role.Button) { onPick(n) }
                .semantics { contentDescription = "$n wide" }.alpha(if (n in allowed || n <= width) 1f else .4f),
            Alignment.Center,
        ) {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 1.dp).aspectRatio(.88f)
                    .background(if (n <= width) (if (color == Color(SLATE)) Color(0xFFE9ECEF) else color) else MaterialTheme.colorScheme.surfaceContainerHighest, HexShape)
            )
        }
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
    OutlinedButton({ open = true }) { Text(chosen?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) ?: "Pick a date") }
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
        Button(::go, enabled = text.isNotBlank()) { Text("Search") }
    }
}

/** Working on a to-do list widget. Changes are kept as you make them. */
@Composable
fun TaskPage(widget: FieldItem.Widget, onChange: (FieldItem.Widget) -> Unit, onBack: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val tasks = readTasks(widget.data["tasks"])
    fun save(to: List<Task>) = onChange(widget.copy(data = widget.data + ("tasks" to writeTasks(to))))
    fun add() {
        if (text.isNotBlank()) save(tasks + Task(text.trim(), false))
        text = ""
    }
    FormPage("To-do list", onBack) {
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
}
