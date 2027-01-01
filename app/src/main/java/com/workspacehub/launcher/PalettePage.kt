package com.workspacehub.launcher

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** All its colors, side by side. */
@Composable
private fun Band(palette: Palette) = Row(Modifier.fillMaxWidth().height(26.dp).clip(LongHex(most = 13.dp))) {
    for ((_, blend) in palette.colors) Box(Modifier.weight(1f).fillMaxHeight().then(if (blend.isClear) Modifier.background(Brush.verticalGradient(.5f to Color(0xFFE2E5E9), .5f to Color(0xFF40454B))) else Modifier).background(blend.brush))
}

/** Which palettes are on offer wherever you choose a color, and getting more of them from other people. */
@Composable
fun PalettePage(store: Swatches, say: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    var dropping by remember { mutableStateOf<Palette?>(null) }
    var typed by remember { mutableStateOf("") }
    var writing by remember { mutableStateOf<Palette?>(null) }
    val found = remember(typed) { Palette.fromText(typed) }
    fun add(palette: Palette) {
        val taken = (store.palettes + Palette.all).map { it.name }.toSet()
        val name = generateSequence(1) { it + 1 }.map { if (it == 1) palette.name else "${palette.name.take(16)} $it" }.first { it !in taken }
        store.put(Palette.of(name, palette.colors.map { it.second }))
        say("$name is in your palettes.")
    }
    val save = rememberLauncherForActivityResult(CreateDocument("text/plain")) { to ->
        val palette = writing
        writing = null
        if (to != null && palette != null) scope.launch {
            val done = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(to, "wt")!!.use { it.write(palette.toText().toByteArray()) } }.isSuccess }
            say(if (done) "Saved." else "The file couldn't be saved.")
        }
    }
    val load = rememberLauncherForActivityResult(OpenDocument()) { from ->
        if (from != null) scope.launch { withContext(Dispatchers.IO) { readPalette(context.contentResolver, from) }.let { if (it == null) say("No colors were found in that file.") else add(it) } }
    }
    @Composable fun Share(palette: Palette) {
        var open by remember { mutableStateOf(false) }
        Box {
            HexIconButton({ open = true }, Modifier.semantics { contentDescription = "Share ${palette.name}" }) { Glyphs.find("share")?.let { GlyphIcon(it, 20.dp, quiet) } }
            HexMenu(open, { open = false }) {
                HexMenuItem("Send as text", {
                    open = false
                    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, palette.toText()), null)) }.onFailure { say("This phone has no app for that.") }
                })
                HexMenuItem("Save as a file", { open = false; writing = palette; runCatching { save.launch("${palette.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "")} palette.txt") }.onFailure { writing = null; say("This phone has no app for saving files.") } })
            }
        }
    }
    @Composable fun Heading(text: String) = Text(text, Modifier.padding(top = 12.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    @Composable fun OnOffer(name: String, about: String?, palette: Palette?) {
        val on = name in store.shown
        Column(Modifier.fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainer).toggleable(on, role = Role.Switch) { store.offer(name, it) }.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 12.dp), Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(name); if (about != null) Text(about, color = quiet, style = MaterialTheme.typography.bodySmall) }
                if (palette != null) Share(palette)
                Flip(on)
            }
            if (palette != null && palette.colors.isNotEmpty()) Band(palette)
            if (palette != null) PaletteRepair(palette.name, store)
        }
    }
    dropping?.let { palette -> Ask("Delete ${palette.name}?", "Whatever uses one of its colors keeps it.", "Delete", { dropping = null }) { store.put(null, palette.name) } }
    FormPage("Palettes", onBack) {
        Text("Those that are on can be picked wherever you choose a color. The pencil there changes any of them, these too.", color = quiet)
        for (palette in store.built) OnOffer(palette.name, null, palette)
        OnOffer(RECENT, "The last colors you used.", null)
        OnOffer(SAVED, "Colors you gave a name.", null)
        if (store.palettes.isNotEmpty()) Heading("Yours, always on")
        for (palette in store.palettes) Column(Modifier.fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainer).padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 12.dp), Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(palette.name, Modifier.weight(1f))
                Share(palette)
                HexIconButton({ dropping = palette }, Modifier.semantics { contentDescription = "Delete ${palette.name}" }) { Glyphs.find("trash")?.let { GlyphIcon(it, 20.dp, quiet) } }
            }
            Band(palette)
        }
        Heading("Add one from someone else")
        Text("Paste a palette sent from Kousmouli, a list of color codes, or a link from a palette site that has the codes in it, such as coolors.co.", color = quiet, style = MaterialTheme.typography.bodyMedium)
        HexTextField(typed, { typed = it.take(20_000) }, Modifier.fillMaxWidth(), label = { Text("Palette or colors") }, maxLines = 4, isError = typed.isNotBlank() && found == null, supportingText = if (typed.isNotBlank() && found == null) ({ Text("There is no color in this yet.") }) else null)
        found?.let { Band(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MainButton({ found?.let(::add); typed = "" }, enabled = found != null) { Text("Add palette") }
            SideButton({ runCatching { load.launch(arrayOf("text/*", "application/octet-stream")) }.onFailure { say("This phone has no app for opening files.") } }) { Text("Open a file") }
        }
    }
}

/** A palette from a file, or null if there is none in it. Only the beginning is read, which is more than any palette needs. */
fun readPalette(files: android.content.ContentResolver, from: Uri): Palette? = runCatching {
    files.openInputStream(from)!!.use { input -> ByteArray(65_536).let { some -> Palette.fromText(String(some, 0, input.read(some).coerceAtLeast(0))) } }
}.getOrNull()
