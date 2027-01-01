package com.workspacehub.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

/** Colors, or gradients, that go well together. Each has a name for screen readers. */
data class Palette(val name: String, val colors: List<Pair<String, Blend>>) {
    val plain get() = colors.all { it.second.second == null }
    fun toJson(): JSONObject = JSONObject().put("name", name).put("colors", JSONArray(colors.map { it.second.toString() }))

    companion object {
        fun of(name: String, colors: List<Blend>) = Palette(name, colors.mapIndexed { i, blend -> "${shadeOf(blend.first).name}, $name ${i + 1}" to blend })
        private fun of(name: String, vararg colors: Long) = of(name, colors.map { Blend((it or 0xFF000000).toInt()) })
        fun fromJson(json: JSONObject) = json.getJSONArray("colors").let { list -> of(json.getString("name"), (0 until list.length()).mapNotNull { Blend.read(list.getString(it)) }) }

        /** What the launcher always offered for painting. */
        val Basic = Palette("Basic", Paints.map { it.first to Blend(it.second) })

        /** Those that come with WorkspaceHub. The first has the colors of its own icons. */
        val all: List<Palette> by lazy {
            listOf(
                of("Icons", listOf(Color(0xFFF4F5F6), Color(0xFF111316)).map { Blend(it) } + Symbol.entries.map { Blend(it.color.toInt()) }), Basic,
                of("Vibrant", 0xFF3B30, 0xFF7A00, 0xFFC700, 0x34C759, 0x00C2A8, 0x00A3FF, 0x2F5BFF, 0x7B3FF2, 0xD62FE0, 0xFF2D78),
                of("Neon", 0xFF1744, 0xFF6D00, 0xFFEA00, 0x76FF03, 0x00FF9D, 0x00F0FF, 0x2979FF, 0x9D00FF, 0xF000FF, 0xFF0080),
                of("Rustic", 0x8C3B2A, 0xB5651D, 0xC98B3C, 0xA68A4F, 0x6F7247, 0x4C5B45, 0x5A6B6E, 0x3F4A56, 0x6B4A3A, 0x3E2C23, 0xD9C6A5),
                of("Pastel", 0xFFB3BA, 0xFFCBA4, 0xFFE9A8, 0xD3F0B0, 0xB5EAD7, 0xB3E5FC, 0xB9CCFF, 0xCDB9FF, 0xF1C0E8, 0xF7E6DA),
                of("Earth", 0x5B4636, 0x7D5A44, 0xA47551, 0xC9A27E, 0xE3CDB0, 0x8A8F5C, 0x5E6B3F, 0x3C4A33, 0x70655C, 0x2C2A26),
                of("Ocean", 0x03254C, 0x0B4F8A, 0x1E7FC2, 0x3BA7DB, 0x7CCDE8, 0xB8E6EE, 0x2A9D8F, 0x14746F, 0x0F4C4A, 0xF0DDB6),
                of("Forest", 0x132A13, 0x1F4D2B, 0x31572C, 0x4F772D, 0x90A955, 0xC6D68F, 0x7A5C3E, 0x4A3728, 0xB23A30, 0xE8E4C9),
                of("Sunset", 0x2B1B4E, 0x5A2A82, 0x9B2C85, 0xD1386F, 0xF2545B, 0xFF7F50, 0xFFA552, 0xFFC971, 0xFFE3A3, 0x3D4C7C),
                of("Jewels", 0x9B111E, 0xC2410C, 0xC58B14, 0x0F7B4B, 0x006D77, 0x0F52BA, 0x3B2E8C, 0x6A2C91, 0x9E1B64, 0x1B1B2F),
                of("Candy", 0xFF5FA2, 0xFF8FC7, 0xFFB86B, 0xFFE066, 0x9BEC6F, 0x5FE3C0, 0x62C8FF, 0x8C9BFF, 0xC58CFF, 0xFFF3F8),
                of("Retro", 0xE4572E, 0xF3A712, 0xF0E0B2, 0xA8C686, 0x669BBC, 0x29335C, 0x8D3B72, 0x3C7A78, 0xD98E73, 0x2E2E2E),
                of("Nordic", 0x2E3440, 0x434C5E, 0x5E81AC, 0x81A1C1, 0x88C0D0, 0x8FBCBB, 0xA3BE8C, 0xEBCB8B, 0xD08770, 0xBF616A, 0xB48EAD, 0xECEFF4),
                of("Coffee", 0x2B1A12, 0x4B2E20, 0x6F4532, 0x946246, 0xB98562, 0xD6AC87, 0xEAD0B3, 0xF6EBDD, 0x7B6A5B, 0x3A3A3A),
                of("Grays", 0x000000, 0x16181C, 0x2A2D31, 0x40454B, 0x5B6169, 0x7C838C, 0xA0A7AF, 0xC4C9CF, 0xE2E5E9, 0xFFFFFF),
                of("Gradients", listOf(
                    0xFF7C3AEDL to 0xFFEC4899L, 0xFF2563EBL to 0xFF06B6D4L, 0xFFFF512FL to 0xFFF09819L, 0xFF11998EL to 0xFF38EF7DL, 0xFF8E2DE2L to 0xFF4A00E0L, 0xFFFC466BL to 0xFF3F5EFBL,
                    0xFF0F2027L to 0xFF2C5364L, 0xFFF7971EL to 0xFFFFD200L, 0xFFEE9CA7L to 0xFFFFDDE1L, 0xFF232526L to 0xFF414345L, 0xFFFF9A9EL to 0xFFA18CD1L, 0xFF00C6FFL to 0xFF0072FFL,
                ).map { (a, b) -> Blend(a.toInt(), b.toInt()) }),
            )
        }
    }
}

private const val SUGGESTED = "Suggested"
private const val RECENT = "Recent"
private const val SAVED = "Saved"

/** The palettes to choose from here. [suggested] are colors that suit what is being colored, such as an icon's own. Without [gradients], only single colors. */
@Composable
fun palettesFor(suggested: List<Pair<String, Int>>?, gradients: Boolean): List<Palette> {
    val store = LocalSwatches.current
    val own = store?.palettes.orEmpty()
    return buildList {
        // The basic colors are in the list anyway.
        if (suggested != null && suggested !== Paints) add(Palette(SUGGESTED, suggested.map { it.first to Blend(it.second) }))
        if (store != null && store.recent.isNotEmpty()) add(Palette(RECENT, store.recent.mapIndexed { i, blend -> "Recent ${i + 1}" to blend }))
        if (store != null && store.saved.isNotEmpty()) add(Palette(SAVED, store.saved.map { "Saved ${it.first}" to it.second }))
        addAll(own)
        addAll(Palette.all)
    }.map { if (gradients) it else it.copy(colors = it.colors.filter { color -> color.second.second == null }) }.filter { it.colors.isNotEmpty() || it in own }
}

/** The one of [all] that was open last, or the first choice here. */
@Composable
fun openPalette(all: List<Palette>, usual: Palette = all.firstOrNull { it.name == SUGGESTED } ?: Palette.Basic): Palette = LocalSwatches.current?.open?.let { name -> all.find { it.name == name } } ?: all.find { it.name == usual.name } ?: all[0]

/** Chooses the palette whose colors are on offer, and makes new ones. */
@Composable
fun PalettePick(all: List<Palette>, open: Palette) {
    val store = LocalSwatches.current ?: return
    /** The palette being changed, and the name it had if it is one of your own. */
    var editing by remember { mutableStateOf<Pair<Palette, String?>?>(null) }
    val own = store.palettes.any { it.name == open.name }
    Column {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Pick("Palette", all, open, { it.name }, Modifier.weight(1f), lead = { Strip(it) }, more = "Make a new palette" to { editing = Palette("", open.colors.takeIf { open.name == RECENT }.orEmpty()) to null }) { store.show(it.name) }
        IconButton({ editing = if (own) open to open.name else Palette("My ${open.name.lowercase()}", open.colors) to null }) { Glyphs.find("pencil")?.let { GlyphIcon(it, 20.dp, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.semantics { contentDescription = if (own) "Change this palette" else "Make your own from this palette" }) } }
    }
    editing?.let { (palette, old) -> PaletteForm(palette, old, (store.palettes + Palette.all).map { it.name }.toSet() + setOf(SUGGESTED, RECENT, SAVED) - setOfNotNull(old), { editing = null }) { store.put(it, old); editing = null } }
    }
}

/** The first colors of a palette, side by side. */
@Composable
private fun Strip(palette: Palette) = Row(Modifier.clip(MaterialTheme.shapes.extraSmall)) {
    for ((_, blend) in palette.colors.take(5)) Box(Modifier.size(11.dp, 22.dp).background(blend.brush))
}

/** Names a palette and chooses its colors, right below the list. Saving gives null when it is to be deleted. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaletteForm(start: Palette, old: String?, taken: Set<String>, onClose: () -> Unit, onSave: (Palette?) -> Unit) = Column(
    Modifier.padding(top = 8.dp).fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .05f)).padding(14.dp), Arrangement.spacedBy(10.dp),
) {
    var name by remember { mutableStateOf(start.name) }
    val colors = remember { start.colors.map { it.second }.toMutableStateList() }
    var at by remember { mutableIntStateOf(-1) }
    val line = MaterialTheme.colorScheme.outline
    val twice = name.trim() in taken
    OutlinedTextField(name, { name = it.take(20) }, Modifier.fillMaxWidth(), label = { Text("Name of the palette") }, singleLine = true, isError = twice, supportingText = if (twice) ({ Text("There is already one with this name.") }) else null)
    FlowRow {
        colors.forEachIndexed { i, blend ->
            Box(Modifier.size(46.dp).clickable(role = Role.Button) { at = if (at == i) -1 else i }.semantics { contentDescription = "Palette color ${i + 1}" }, Alignment.Center) {
                Box(Modifier.size(38.dp).clip(HexShape).then(if (at == i) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, HexShape).padding(5.dp) else Modifier.padding(3.dp)).clip(HexShape).background(blend.brush))
            }
        }
        if (colors.size < 24) Box(Modifier.size(46.dp).clickable(role = Role.Button) { colors += colors.lastOrNull()?.let { Blend(partner(Color(it.first))) } ?: Blend(Paints[7].second); at = colors.lastIndex }.semantics { contentDescription = "Add a color" }, Alignment.Center) {
            Box(Modifier.size(36.dp).clip(HexShape).border(1.5.dp, line, HexShape), Alignment.Center) { Text("+") }
        }
    }
    colors.getOrNull(at)?.let { blend ->
        key(at) { ColorMixer(blend.first, "") { colors[at] = blend.copy(first = it) } }
        TextButton({ colors.removeAt(at); at = -1 }, contentPadding = PaddingValues(0.dp)) { Text("Take this color out") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        MainButton({ onSave(Palette.of(name.trim(), colors.toList())) }, enabled = name.isNotBlank() && !twice && colors.isNotEmpty()) { Text("Save palette") }
        TextButton(onClose) { Text("Cancel") }
        if (old != null) TextButton({ onSave(null) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
    }
}
