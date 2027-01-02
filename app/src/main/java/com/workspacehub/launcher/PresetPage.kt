package com.workspacehub.launcher

import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 12.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)

/** What a preset will look like, as far as three hexagons can tell. */
@Composable
internal fun Taste(preset: Preset) {
    val look = remember(preset) { runCatching { JSONObject(preset.text).optJSONObject("look")?.let { Presets.look(Presets.settings(it.toString()), Look()) } }.getOrNull() }
    if (look == null) return Box(Modifier.size(64.dp, 44.dp), Alignment.Center) { Box(Modifier.size(40.dp).clipHex()) { GlyphBadge(if (preset.kind == PresetKind.Layout) "layout-grid" else "archive") } }
    val theme = look.theme ?: Blend(BlackScheme.primary)
    val (behind, logo) = look.dice.run { ground?.colors to this.logo?.colors }
    val apps = behind?.let { it[it.size / 3] } ?: if (look.duo) Blend(Duo.PLATE) else look.blendOf(Area.Apps, theme, false) ?: Blend(Color(0xFFE5774B))
    val symbols = (logo ?: behind)?.let { it[it.size * 2 / 3] } ?: look.blendOf(Area.Symbols, theme, false) ?: when (look.symbolLook) { SymbolLook.Dark -> Blend(Color(0xFF111316)); SymbolLook.Light -> Blend(Color(0xFFF4F5F6)); SymbolLook.Colorful -> Blend(Color(0xFF2FA866)); else -> theme }
    Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) { for (blend in listOf(theme, apps, symbols)) Box(Modifier.size(30.dp).clipHex().background(Color.White.copy(alpha = .35f).compositeOver(blend.middle)).padding(1.5.dp).clipHex().background(blend.brush)) }
}

/** Saved layouts and backups, and files of those and of themes. */
@Composable
fun PresetPage(model: LauncherViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    var name by remember { mutableStateOf("My preset") }
    var kind by remember { mutableStateOf(PresetKind.Look) }
    var personal by remember { mutableStateOf(false) }
    /** What is about to go into a file, kept until Android says where. */
    var writing by remember { mutableStateOf<String?>(null) }
    /** One to decide about before it is used. */
    var asking by remember { mutableStateOf<Preset?>(null) }
    val save = rememberLauncherForActivityResult(CreateDocument("application/json")) { to ->
        val text = writing
        writing = null
        if (to != null && text != null) scope.launch {
            val done = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.toByteArray()) } }.isSuccess }
            model.message = if (done) "Saved." else "The file couldn't be saved."
        }
    }
    val load = rememberLauncherForActivityResult(OpenDocument()) { from ->
        if (from != null) scope.launch {
            val preset = withContext(Dispatchers.IO) { readPreset(context.contentResolver, from) }
            if (preset == null) model.message = "That file isn't a Kousmouli preset." else asking = preset
        }
    }
    @Composable fun One(preset: Preset) = Row(
        Modifier.fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainer).clickable(role = Role.Button) { asking = preset }.padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Taste(preset)
        Column(Modifier.weight(1f)) {
            Text(preset.name, style = MaterialTheme.typography.bodyLarge)
            Text(preset.kind.title, color = quiet, style = MaterialTheme.typography.bodySmall)
        }
        SignButton({ model.dropPreset(preset) }, Modifier.semantics { contentDescription = "Delete ${preset.name}" }) { Glyphs.find("trash")?.let { GlyphIcon(it, 18.dp) } }
    }
    FormPage("Presets and backup", onBack, keep = true) {
        Text("Tap one to try it. You then choose whether to keep it or go back.", color = quiet)
        if (model.canGoBack) SideButton(model::undoPreset) { Text("Go back to before the last preset") }
        Column(Modifier.clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainer)) { Link("Themes", "Ready-made looks and your own.", "brush", 0xFFD9534A) { model.show(Panel.Themes) } }
        val kept = model.presets.filter { it.kind != PresetKind.Look }
        if (kept.isNotEmpty()) Heading("Yours")
        for (preset in kept) One(preset)

        Heading("Save how it is now")
        OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Preset name") }, singleLine = true)
        Pick("What goes in it", PresetKind.entries, kind, { it.title }) { kind = it }
        Text(kind.about, color = quiet, style = MaterialTheme.typography.bodyMedium)
        if (kind != PresetKind.Look) Toggle("Put contacts and notes in files", "With their phone numbers. Only for a file you keep to yourself.", personal, 0.dp) { personal = it }
        Text("Files never hold your background picture, photos, or GitHub sign-in. Other apps' widgets have to be added again. A theme with colors you chose for single apps names those apps.", color = quiet, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MainButton({ model.savePreset(name.trim(), kind); model.message = if (kind == PresetKind.Look) "Saved in Themes." else "Saved under Yours." }, enabled = name.isNotBlank() && Presets.builtIn.none { it.name == name.trim() }) { Text("Save here") }
            SideButton({
                writing = model.describe(name.trim().ifEmpty { "Preset" }, kind, personal)
                runCatching { save.launch("${name.trim().ifEmpty { "Preset" }.replace(Regex("[^\\p{L}\\p{N} _-]"), "")}.workspacehub.json") }.onFailure { writing = null; model.message = "This phone has no app for saving files." }
            }) { Text("Save as a file") }
        }
        Heading("Use a file")
        SideButton({ runCatching { load.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }.onFailure { model.message = "This phone has no app for opening files." } }) { Text("Open a preset file") }
    }
    asking?.let { preset ->
        AlertDialog(
            { asking = null }, modifier = Modifier.growIn(), title = { Text("Try “${preset.name}”?") },
            text = { Text(if (preset.kind == PresetKind.Look) "It changes colors, icons and shapes. You can go back with one tap." else "It replaces what is on your home tab and your workspaces. Apps you don't have show in gray, with a way to install them. You can go back with one tap.") },
            confirmButton = { MainButton({ asking = null; model.tryPreset(preset) }) { Text("Try it") } },
            dismissButton = { WordButton({ asking = null; model.addPreset(preset); model.message = if (preset.kind == PresetKind.Look) "Saved in Themes." else "Saved under Yours." }) { Text("Only save it") } },
        )
    }
}

/** A preset from a file, or null if it is something else or far too large. */
fun readPreset(files: android.content.ContentResolver, from: Uri): Preset? = runCatching {
    files.openInputStream(from)!!.use { input ->
        val all = java.io.ByteArrayOutputStream()
        val some = ByteArray(65_536)
        while (true) { val count = input.read(some); if (count < 0) break; all.write(some, 0, count); check(all.size() <= Presets.LARGEST) }
        Presets.read(all.toString("UTF-8"))
    }
}.getOrNull()

/** The first steps: a look, a feel and some apps. All of it can be skipped. */
@Composable
fun WelcomePage(model: LauncherViewModel, isDefaultHome: Boolean, onSetHome: (Boolean) -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val context = LocalContext.current
    /** The apps most people want first, as far as this phone says which they are. */
    val usual = remember(model.apps) {
        val packages = listOf(
            Intent(Intent.ACTION_DIAL), Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")), Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), Intent(MediaStore.ACTION_IMAGE_CAPTURE), Intent(Settings.ACTION_SETTINGS),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
        ).mapNotNull { context.packageManager.resolveActivity(it, 0)?.activityInfo?.packageName }.distinct()
        packages.mapNotNull { name -> model.apps?.find { it.key.startsWith("$name/") } }
    }
    FormPage("Welcome to Kousmouli Launcher", model::welcomed) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_kousmouli), null, Modifier.size(120.dp).align(Alignment.CenterHorizontally))
        Text("Hold a hexagon to add something to it, and hold and drag to move it. Slide from the middle onto an app to open it. Here are some choices to begin with, and you can change all of them later.", color = quiet)
        Heading("How should it look?")
        Pick("Look", Presets.builtIn, Presets.builtIn.find { Presets.look(JSONObject(it.text).getJSONObject("look").let { look -> Presets.settings(look.toString()) }, model.own).copy(feel = model.own.feel, themeName = model.own.themeName) == model.own }, { it.name }, lead = { Taste(it) }) { model.change(Presets.look(Presets.settings(JSONObject(it.text).getJSONObject("look").toString()), model.own)) }
        Heading("How should it move?")
        FeelPick(model.own, model::change)
        if (usual.isNotEmpty()) Heading("Your apps")
        if (usual.isNotEmpty()) SideButton({ model.fillHome(usual.map { it.key }) }, enabled = usual.any { app -> model.tiles.slots.none { it == Tile.App(app.key) } }) { Text("Add ${usual.joinToString { it.label }}") }
        if (!isDefaultHome) { Heading("Home button"); SideButton({ onSetHome(true) }) { Text("Use as my home screen") } }
        MainButton(model::welcomed) { Text("Start") }
    }
}
