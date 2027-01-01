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
import kotlin.math.roundToInt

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

        /** On offer until you choose others in Settings. */
        val usual = setOf("Icons", "Basic", "Glass", RECENT, SAVED)

        /** Those that come with WorkspaceHub. The first has the colors of its own icons. */
        val all: List<Palette> by lazy {
            fun clear(color: Long, alpha: Float) = Blend(color.toInt()).clear(alpha)
            listOf(
                of("Icons", listOf(Color(0xFFF4F5F6), Color(0xFF111316)).map { Blend(it) } + Symbol.entries.map { Blend(it.color.toInt()) }), Basic,
                of("Glass", listOf(
                    clear(0xFFFFFF, .06f), clear(0xFFFFFF, .22f), clear(0xFFFFFF, .45f), clear(0x0B0D10, .3f), clear(0x0B0D10, .6f), clear(0x4DA3FF, .3f), clear(0x2FE0C0, .28f), clear(0x8A6BFF, .32f), clear(0xFF6FA8, .3f), clear(0xFFB45A, .3f),
                    Blend(0x7FD8FF, 0xB48CFF).clear(.34f), Blend(0xFFC46B, 0xFF6FA8).clear(.34f),
                )),
                of("Gradients", listOf(
                    0xFF7C3AEDL to 0xFFEC4899L, 0xFF2563EBL to 0xFF06B6D4L, 0xFFFF512FL to 0xFFF09819L, 0xFF11998EL to 0xFF38EF7DL, 0xFF8E2DE2L to 0xFF4A00E0L, 0xFFFC466BL to 0xFF3F5EFBL,
                    0xFF0F2027L to 0xFF2C5364L, 0xFFF7971EL to 0xFFFFD200L, 0xFFEE9CA7L to 0xFFFFDDE1L, 0xFF232526L to 0xFF414345L, 0xFFFF9A9EL to 0xFFA18CD1L, 0xFF00C6FFL to 0xFF0072FFL,
                ).map { (a, b) -> Blend(a.toInt(), b.toInt()) }),
                of("Vibrant", 0xFF3B30, 0xFF7A00, 0xFFC700, 0x34C759, 0x00C2A8, 0x00A3FF, 0x2F5BFF, 0x7B3FF2, 0xD62FE0, 0xFF2D78),
                of("Neon", 0xFF1744, 0xFF6D00, 0xFFEA00, 0x76FF03, 0x00FF9D, 0x00F0FF, 0x2979FF, 0x9D00FF, 0xF000FF, 0xFF0080),
                of("Pastel", 0xFFB3BA, 0xFFCBA4, 0xFFE9A8, 0xD3F0B0, 0xB5EAD7, 0xB3E5FC, 0xB9CCFF, 0xCDB9FF, 0xF1C0E8, 0xF7E6DA),
                of("Jewels", 0x9B111E, 0xC2410C, 0xC58B14, 0x0F7B4B, 0x006D77, 0x0F52BA, 0x3B2E8C, 0x6A2C91, 0x9E1B64, 0x1B1B2F),
                of("Ocean", 0x03254C, 0x0B4F8A, 0x1E7FC2, 0x3BA7DB, 0x7CCDE8, 0xB8E6EE, 0x2A9D8F, 0x14746F, 0x0F4C4A, 0xF0DDB6),
                of("Sunset", 0x2B1B4E, 0x5A2A82, 0x9B2C85, 0xD1386F, 0xF2545B, 0xFF7F50, 0xFFA552, 0xFFC971, 0xFFE3A3, 0x3D4C7C),
                of("Forest", 0x132A13, 0x1F4D2B, 0x31572C, 0x4F772D, 0x90A955, 0xC6D68F, 0x7A5C3E, 0x4A3728, 0xB23A30, 0xE8E4C9),
                of("Rustic", 0x8C3B2A, 0xB5651D, 0xC98B3C, 0xA68A4F, 0x6F7247, 0x4C5B45, 0x5A6B6E, 0x3F4A56, 0x6B4A3A, 0x3E2C23, 0xD9C6A5),
                of("Nordic", 0x2E3440, 0x434C5E, 0x5E81AC, 0x81A1C1, 0x88C0D0, 0x8FBCBB, 0xA3BE8C, 0xEBCB8B, 0xD08770, 0xBF616A, 0xB48EAD, 0xECEFF4),
                of("Coffee", 0x2B1A12, 0x4B2E20, 0x6F4532, 0x946246, 0xB98562, 0xD6AC87, 0xEAD0B3, 0xF6EBDD, 0x7B6A5B, 0x3A3A3A),
                of("Grays", 0x000000, 0x16181C, 0x2A2D31, 0x40454B, 0x5B6169, 0x7C838C, 0xA0A7AF, 0xC4C9CF, 0xE2E5E9, 0xFFFFFF),
            )
        }

        /**
         * Finds a palette in whatever someone pasted or sent: one shared from here, a list of color codes, a link with them in it or a GIMP palette.
         * Null if there is no color in it.
         */
        fun fromText(text: String): Palette? {
            val whole = text.take(20_000)
            val code = Regex("(?:Kousmouli|WorkspaceHub) palette: *([^|\n]*)\\|(.*)", RegexOption.DOT_MATCHES_ALL).find(whole)
            fun color(hex: String) = hex.toInt(16) or (255 shl 24)
            val colors = if (code != null) Regex("#([0-9a-fA-F]{6})(?:>#([0-9a-fA-F]{6})@(\\d{1,3}))?(?:/(\\d{1,3}))?").findAll(code.groupValues[2]).map { found ->
                val (a, b, angle, percent) = found.destructured
                Blend(color(a), if (b.isEmpty()) null else color(b), (angle.toIntOrNull() ?: 135) % 360).let { if (percent.isEmpty()) it else it.clear(percent.toInt().coerceIn(0, 100) / 100f) }
            }.toList()
            else if (whole.startsWith("GIMP Palette")) Regex("(?m)^ *(\\d{1,3})\\s+(\\d{1,3})\\s+(\\d{1,3})").findAll(whole).map { Blend(Color(it.groupValues[1].toInt().coerceAtMost(255), it.groupValues[2].toInt().coerceAtMost(255), it.groupValues[3].toInt().coerceAtMost(255))) }.toList()
            else Regex("(?<![0-9a-zA-Z])(?:#|0x)?([0-9a-fA-F]{6})(?![0-9a-zA-Z])").findAll(whole).toList().let { all ->
                // Words such as "decade" could be codes too, so they only count next to real ones.
                if (all.none { '#' in it.value || it.groupValues[1].any(Char::isDigit) }) emptyList() else all.map { Blend(color(it.groupValues[1])) }
            }
            val name = code?.groupValues?.get(1)?.trim() ?: Regex("(?m)^Name: *(.+)$").find(whole)?.groupValues?.get(1)?.trim()
            return colors.distinct().take(24).ifEmpty { null }?.let { of(name.orEmpty().take(20).ifBlank { "New palette" }, it) }
        }
    }

    /** As text that can be sent in any chat and pasted back here. */
    fun toText() = "Kousmouli palette: $name | " + colors.joinToString(" ") { (_, blend) ->
        fun hex(color: Int) = "#%06X".format(color and 0xFFFFFF)
        hex(blend.first) + (blend.second?.let { ">${hex(it)}@${blend.angle}" } ?: "") + if (blend.isClear) "/${(blend.alpha * 100).roundToInt()}" else ""
    }
}

const val SUGGESTED = "Suggested"
const val RECENT = "Recent"
const val SAVED = "Saved"

/** The palettes to choose from here. [suggested] are colors that suit what is being colored, such as an icon's own. Without [gradients], only single colors. */
@Composable
fun palettesFor(suggested: List<Pair<String, Int>>?, gradients: Boolean, clear: Boolean): List<Palette> {
    val store = LocalSwatches.current
    val own = store?.palettes.orEmpty()
    val shown = store?.shown ?: Palette.usual
    return buildList {
        // The basic colors are in the list anyway.
        if (suggested != null && suggested !== Paints) add(Palette(SUGGESTED, suggested.map { it.first to Blend(it.second) }))
        if (store != null && store.recent.isNotEmpty() && RECENT in shown) add(Palette(RECENT, store.recent.mapIndexed { i, blend -> "Recent ${i + 1}" to blend }))
        if (store != null && store.saved.isNotEmpty() && SAVED in shown) add(Palette(SAVED, store.saved.map { "Saved ${it.first}" to it.second }))
        addAll(own)
        addAll((store?.built ?: Palette.all).filter { it.name in shown })
        // There is always something to choose from.
        if (isEmpty()) add(Palette.Basic)
    }.map { it.copy(colors = it.colors.filter { (_, color) -> (gradients || color.second == null) && (clear || !color.isClear) }) }.filter { it.colors.isNotEmpty() }.ifEmpty { listOf(Palette.Basic) }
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
    /** Whether it came with Kousmouli, and so keeps its name. */
    val fixed = !own && Palette.all.any { it.name == open.name }
    Column {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Pick("Palette", all, open, { it.name }, Modifier.weight(1f), lead = { Strip(it) }, more = "Make a new palette" to { editing = Palette("", open.colors.takeIf { open.name == RECENT }.orEmpty()) to null }) { store.show(it.name) }
        HexIconButton({ editing = if (own || fixed) open to open.name else Palette("My ${open.name.lowercase()}", open.colors) to null }) { Glyphs.find("pencil")?.let { GlyphIcon(it, 20.dp, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.semantics { contentDescription = if (own || fixed) "Change this palette" else "Make your own from this palette" }) } }
    }
    editing?.let { (palette, old) -> if (old != null && store.palettes.none { it.name == old }) PaletteForm(store.built.find { it.name == old } ?: palette, old, emptySet(), { editing = null }, store) { if (it != null) store.rework(old, it.colors.map { one -> one.second }); editing = null } else PaletteForm(palette, old, (store.palettes + Palette.all).map { it.name }.toSet() + setOf(SUGGESTED, RECENT, SAVED) - setOfNotNull(old), { editing = null }) { store.put(it, old); editing = null } }
    }
}

/** The first colors of a palette, side by side. */
@Composable
fun Strip(palette: Palette) = Row(Modifier.clip(LongHex(most = 11.dp))) {
    for ((_, blend) in palette.colors.take(5)) Box(Modifier.size(11.dp, 22.dp).background(blend.brush))
}

/** Names a palette and chooses its colors, right below the list. Saving gives null when it is to be deleted. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaletteForm(start: Palette, old: String?, taken: Set<String>, onClose: () -> Unit, /** Set for a palette that comes with Kousmouli, which can go back to how it came. */ base: Swatches? = null, onSave: (Palette?) -> Unit) = Column(
    Modifier.padding(top = 8.dp).fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .05f)).padding(14.dp), Arrangement.spacedBy(10.dp),
) {
    var name by remember { mutableStateOf(start.name) }
    val colors = remember { start.colors.map { it.second }.toMutableStateList() }
    var at by remember { mutableIntStateOf(-1) }
    val line = MaterialTheme.colorScheme.outline
    val twice = name.trim() in taken
    if (base != null) Text("Colors of ${start.name}", style = MaterialTheme.typography.titleSmall)
    else HexTextField(name, { name = it.take(20) }, Modifier.fillMaxWidth(), label = { Text("Name of the palette") }, singleLine = true, isError = twice, supportingText = if (twice) ({ Text("There is already one with this name.") }) else null)
    FlowRow {
        colors.forEachIndexed { i, blend ->
            Box(Modifier.size(46.dp).clickable(role = Role.Button) { at = if (at == i) -1 else i }.semantics { contentDescription = "Palette color ${i + 1}" }, Alignment.Center) {
                Box(Modifier.size(38.dp).clip(HexShape).then(if (at == i) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, HexShape).padding(5.dp) else Modifier.padding(3.dp)).clip(HexShape).background(blend.brush))
            }
        }
        if (colors.size < if (base != null) 60 else 24) Box(Modifier.size(46.dp).clickable(role = Role.Button) { colors += colors.lastOrNull()?.let { Blend(partner(Color(it.first))) } ?: Blend(Paints[7].second); at = colors.lastIndex }.semantics { contentDescription = "Add a color" }, Alignment.Center) {
            Box(Modifier.size(36.dp).clip(HexShape).border(1.5.dp, line, HexShape), Alignment.Center) { Text("+") }
        }
    }
    colors.getOrNull(at)?.let { blend ->
        key(at) { ColorMixer(blend.solid.first, "") { colors[at] = blend.copy(first = it).clear(blend.alpha) } }
        Measure("Transparency", 1 - blend.alpha, 0f..1f, Steps.clear) { colors[at] = blend.clear(1 - (it * 20).roundToInt() / 20f) }
        WordButton({ colors.removeAt(at); at = -1 }) { Text("Take this color out") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        MainButton({ onSave(Palette.of(name.trim(), colors.toList())) }, enabled = name.isNotBlank() && !twice && (colors.isNotEmpty() || base != null)) { Text("Save palette") }
        WordButton(onClose) { Text("Cancel") }
        if (old != null && base == null) WordButton({ onSave(null) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
    }
    if (base != null) {
        PaletteRepair(start.name, base, onClose)
        WordButton({ base.put(Palette.of(generateSequence(1) { it + 1 }.map { "My ${start.name.lowercase()}" + if (it == 1) "" else " $it" }.first { name -> (base.palettes + Palette.all).none { it.name == name } }, colors.toList().ifEmpty { listOf(Blend(Color.White)) })); onClose() }) { Text("Make a copy of my own") }
    }
}

/** Brings back what a palette came with, or takes out what you added. Shows nothing for one you never changed. */
@Composable
fun PaletteRepair(name: String, store: Swatches, onDone: () -> Unit = {}) {
    val edit = store.edits[name] ?: return
    var asking by remember { mutableStateOf<Boolean?>(null) }
    Together { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        WordButton({ asking = true }, Modifier.weight(1f), enabled = edit.removed.isNotEmpty()) { Text("Restore base colors") }
        WordButton({ asking = false }, Modifier.weight(1f), enabled = edit.added.isNotEmpty()) { Text("Remove all added") }
    } }
    asking?.let { base ->
        if (base) Ask("Restore the base colors of $name?", "The ${edit.removed.size} you took out come back. Those you added stay.", "Restore", { asking = null }, "Cancel", danger = false) { store.restoreBase(name); onDone() }
        else Ask("Remove all colors you added to $name?", "${edit.added.size} go. Whatever uses one of them keeps it.", "Remove", { asking = null }) { store.dropAdded(name); onDone() }
    }
}
