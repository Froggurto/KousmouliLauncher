package com.workspacehub.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 12.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)

@Composable
private fun Quiet(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

/** All themes: those that come with the launcher and your own. */
@Composable
fun ThemesPage(model: LauncherViewModel, onBack: () -> Unit) {
    val now = model.own.themeName
    val mine = model.themes
    @Composable fun One(preset: Preset, own: Boolean) {
        // One of yours goes before one with the same name that came with the launcher.
        val on = preset.name == now && (own || mine.none { it.name == now })
        Row(
            Modifier.fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainer)
                .then(if (on) Modifier.border(2.dp, LocalSkin.current.theme.brush, CardShape) else Modifier)
                .clickable(role = Role.Button) { model.tryPreset(preset) }.padding(start = 16.dp, end = 8.dp).heightIn(min = 64.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Taste(preset)
            Column(Modifier.weight(1f)) {
                Text(preset.name, Modifier.shrinkToFit(), maxLines = 1, style = MaterialTheme.typography.bodyLarge)
                if (on) Text("In use", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (own) {
                SignButton({ if (on) model.show(Panel.MakeTheme(preset.name)) else model.tryPreset(preset, Panel.MakeTheme(preset.name)) }, Modifier.semantics { contentDescription = "Change ${preset.name}" }) { Glyphs.find("pencil")?.let { GlyphIcon(it, 18.dp) } }
                SignButton({ model.dropPreset(preset) }, Modifier.semantics { contentDescription = "Delete ${preset.name}" }) { Glyphs.find("trash")?.let { GlyphIcon(it, 18.dp) } }
            }
        }
    }
    FormPage("Themes", onBack, keep = true) {
        Quiet("Tap one to try it. You then choose whether to keep it or go back.")
        if (model.canGoBack) SideButton(model::undoPreset) { Text("Go back to before the last one") }
        MainButton({ model.show(Panel.MakeTheme(null)) }, Modifier.fillMaxWidth()) { Text("Make your own theme") }
        if (mine.isNotEmpty()) Heading("Yours")
        for (preset in mine) One(preset, true)
        Heading("Ready-made")
        for (preset in Presets.builtIn) One(preset, false)
    }
}

/** Chooses whether a part of app icons gets random colors, and from which palette. [usual] is what it is otherwise. */
@Composable
private fun PoolPick(title: String, pool: Pool?, usual: String, onPick: (Pool?) -> Unit) {
    val palettes = palettesFor(null, true, false)
    val random = "Random from a palette"
    Pick(title, listOf(usual, random), if (pool == null) usual else random, { it }) { onPick(if (it == usual) null else pool ?: Pool.of(palettes[0])) }
    if (pool == null) return
    Pick("$title: palette", palettes, palettes.find { Pool.of(it) == pool }, { it.name }, none = pool.name, lead = { Strip(it) }) { onPick(Pool.of(it)) }
}

/** Makes a theme, or changes the one of yours called [old]. Everything shows at once, as it does everywhere in Settings. */
@Composable
fun ThemeForm(model: LauncherViewModel, old: String?, onBack: () -> Unit) {
    val look = model.own
    var name by remember { mutableStateOf(old.orEmpty()) }
    var choosing by remember { mutableStateOf(false) }
    val apps = model.apps.orEmpty()
    val taken = name.trim().let { it != old && (Presets.builtIn.any { one -> one.name == it } || model.presets.any { one -> one.name == it }) }
    fun dice(change: Dice.() -> Dice) = model.change(look.copy(dice = look.dice.change()))
    FormPage(if (old == null) "Make a theme" else "Change $old", onBack, keep = true) {
        val shown = remember(model.tiles, apps) { (model.tiles.slots.mapNotNull { (it as? Tile.App)?.key }.mapNotNull { key -> apps.find { it.key == key } } + apps).distinctBy { it.key }.take(12) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), Arrangement.spacedBy(10.dp)) { for (app in shown) HexBadge(app.icon, app.label, app.icon?.color ?: MaterialTheme.colorScheme.primary, 60) }
        OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Theme name") }, singleLine = true, isError = taken, supportingText = if (taken) ({ Text("There is already one with this name.") }) else null)
        Heading("Theme color")
        BlendChoice(look.theme, model.autoTheme, model.themeColors, title = "Theme", autoName = "Follows the background") { model.change(look.copy(theme = it)) }
        Heading("App icons")
        PoolPick("Background", look.dice.ground, if (look.duo) "Matte black" else "As in Icons") { dice { copy(ground = it) } }
        PoolPick("Logo", look.dice.logo, if (look.duo) "From each logo" else "As in Icons") { dice { copy(logo = it) } }
        if (look.dice.on) Quiet("Each app keeps the colors it got. A logo only gets one that shows on its background.")
        Toggle("Logos in two shades", "Each logo alone, in two colors that run into each other, as in the Kousmouli theme.", look.duo, 0.dp) { model.change(look.copy(duo = it)) }
        if (look.themed) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SideButton(model::shuffle) { Text("Shuffle") }
                SideButton({ choosing = true }, enabled = apps.isNotEmpty()) { Text("Choose for one app") }
            }
            Quiet("Shuffling leaves the colors you chose for an app. You can also hold an app to change its colors.")
        }
        Heading("Hexagons and buttons")
        Pick("Sides", Sides.entries, look.sides, { it.title }) { model.change(look.copy(sides = it)) }
        Quiet("Everything else in Look, Icons, and Shape and movement goes into the theme as it is now.")
        MainButton({ model.saveTheme(name.trim(), old); model.message = "Saved in Themes."; onBack() }, enabled = name.isNotBlank() && !taken) { Text("Save theme") }
    }
    if (choosing) AppPick(apps.filter { model.isThemed(it.key) }, { choosing = false }) { choosing = false; model.show(Panel.AppColors(it.key, it.label, Panel.MakeTheme(old))) }
}

/** The colors that the theme in use gives one app. What is chosen here is kept in the theme. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppColorsPage(model: LauncherViewModel, key: String, name: String, onBack: () -> Unit) {
    val look = model.own
    val dice = look.dice
    val own = dice.picks[key] ?: Roll()
    val now = model.rollOf(key)
    @Composable fun Part(title: String, pool: Pool, chosen: Blend?, shown: Blend?, set: (Blend?) -> Unit) {
        Heading(title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            pool.colors.forEachIndexed { i, blend ->
                val on = blend == shown
                Box(Modifier.size(50.dp).selectable(on, role = Role.RadioButton) { set(blend) }.semantics { contentDescription = "$title ${i + 1}, ${describe(blend)}" }, Alignment.Center) {
                    Box(Modifier.size(44.dp).then(if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, HexShape) else Modifier), Alignment.Center) { Swatch(blend, if (on) 34.dp else 40.dp) }
                }
            }
        }
        BlendChoice(chosen, shown, null, "$title: ", "$title, any color", if (pool.name.isEmpty()) "Picked by the theme" else "Random from ${pool.name}") { set(it) }
    }
    FormPage(name, onBack) {
        val icon = model.icons[key] ?: model.apps?.find { it.key == key }?.icon
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) { HexBadge(icon, name, icon?.color ?: MaterialTheme.colorScheme.primary, 120) }
        Quiet("What you choose stays with ${look.themeName?.let { "the theme “$it”" } ?: "this look"}, so it is the same next time.")
        if (!model.isThemed(key)) Quiet("This app has a look of its own. Unlock its icon to let the theme decide.")
        else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SideButton({ model.reroll(key) }) { Text("Another random pick") }
                SideButton({ model.setRoll(key, null) }, enabled = key in dice.picks) { Text("Undo mine") }
            }
            dice.ground?.let { pool -> Part("Background", pool, own.ground, now.ground) { model.setRoll(key, own.copy(ground = it)) } }
            (dice.logo ?: Pool("", Duo.tones).takeIf { look.duo })?.let { pool -> Part("Logo", pool, own.logo, now.logo) { model.setRoll(key, own.copy(logo = it)) } }
        }
    }
}
