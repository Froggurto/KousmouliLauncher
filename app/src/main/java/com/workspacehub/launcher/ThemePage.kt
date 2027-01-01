package com.workspacehub.launcher

import androidx.compose.animation.AnimatedVisibility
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
import kotlin.math.roundToInt

/** One color or gradient for the whole launcher, and which parts of it follow. [auto] is the one that suits the background. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemePage(look: Look, auto: Blend, presets: List<Pair<String, Int>>, apps: List<AppEntry>, onLook: (Look) -> Unit, onBack: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    var open by remember { mutableStateOf<Area?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val theme = (look.theme ?: auto).vivid(look.vibrancy)
    @Composable fun Heading(text: String) = Text(text, Modifier.padding(top = 12.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    FormPage("Theme and colors", onBack) {
        Heading("Your theme")
        Text("A follows the background. ${if (presets === Paints) "Or pick one" else "The next ones are your wallpaper's main colors"}, and the rainbow mixes any color.", color = quiet, style = MaterialTheme.typography.bodyMedium)
        BlendChoice(look.theme, auto, presets) { onLook(look.copy(theme = it)) }
        Text("Vibrancy, ${(look.vibrancy * 100).roundToInt()}%", color = quiet, style = MaterialTheme.typography.labelLarge)
        Slide(look.vibrancy, { onLook(look.copy(vibrancy = (it * 20).roundToInt() / 20f)) }, "Vibrancy", 0f..2f)

        Heading("Ready-made")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (mix in Mix.entries) mix.apply(look, auto).let { to -> Chip(to == look, { onLook(to) }, { Text(mix.title) }) }
        }

        Heading("What gets which color")
        for (area in Area.entries) {
            val fill = look.fill(area)
            fun set(to: Fill) = onLook(look.copy(areas = if (to == Fill()) look.areas - area else look.areas + (area to to)))
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = if (open == area) null else area }.padding(vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                val shown = look.blendOf(area, theme)
                Box(Modifier.size(30.dp).clip(HexShape).background((shown ?: Blend(MaterialTheme.colorScheme.surfaceContainerHighest)).brush).border(1.dp, MaterialTheme.colorScheme.outline, HexShape))
                Column(Modifier.weight(1f)) {
                    Text(area.title)
                    Text(when (fill.from) { From.Standard -> if (shown == null) "Standard" else "Your theme, since you chose one"; From.Theme -> "Follows your theme"; From.Own -> "Its own color" }, color = quiet, style = MaterialTheme.typography.bodySmall)
                }
            }
            AnimatedVisibility(open == area) {
                Column(Modifier.padding(start = 12.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
                    Text(area.about, color = quiet, style = MaterialTheme.typography.bodyMedium)
                    val black = Blend(Color.Black)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(fill.from == From.Standard, { set(Fill()) }, { Text("Standard") })
                        Chip(fill.from == From.Theme, { set(fill.copy(from = From.Theme)) }, { Text("Follow theme") })
                        Chip(fill.from == From.Own && fill.own == black, { set(Fill(From.Own, black)) }, { Text("Black") })
                        Chip(fill.from == From.Own && fill.own != black, { set(fill.copy(from = From.Own, own = theme)) }, { Text("Its own") })
                    }
                    if (fill.from == From.Own && fill.own != black) BlendChoice(fill.own, theme, presets, "${area.title}: ") { set(fill.copy(own = it)) }
                    if (area.soft && fill.from != From.Standard && !(fill.from == From.Own && fill.own == black)) {
                        Text("Strength, ${(fill.strength * 100).roundToInt()}%", color = quiet, style = MaterialTheme.typography.labelLarge)
                        Slide(fill.strength, { set(fill.copy(strength = (it * 20).roundToInt() / 20f)) }, "Strength", .1f..1f)
                    }
                    if (area == Area.Apps && fill.from != From.Standard) {
                        val only = look.appsOnly
                        Text(if (only == null) "All apps, except those you gave a look of their own." else "${only.size} of ${apps.size} apps.", color = quiet, style = MaterialTheme.typography.bodyMedium)
                        SideButton({ choosing = true }) { Text("Choose which apps") }
                    }
                }
            }
        }
        Toggle("One gradient across all hexagons", "Instead of starting again on each one. For app icons, WorkspaceHub's icons and shortcut buttons that follow a gradient above.", look.flow, 0.dp) { onLook(look.copy(flow = it)) }
    }
    if (choosing) AppsDialog(apps, look.appsOnly ?: apps.map { it.key }.toSet(), "Save", { choosing = false }) { chosen ->
        choosing = false
        onLook(look.copy(appsOnly = chosen.takeIf { it.size < apps.size }))
    }
}
