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
@Composable
fun ThemePage(look: Look, auto: Blend, presets: List<Pair<String, Int>>, apps: List<AppEntry>, onLook: (Look) -> Unit, onBack: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    var open by kept<Area?>("open area", null)
    var choosing by remember { mutableStateOf(false) }
    val theme = (look.theme ?: auto).vivid(look.vibrancy)
    @Composable fun Heading(text: String) = Text(text, Modifier.padding(top = 12.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    FormPage("Theme and colors", onBack, keep = true) {
        Heading("Your theme")
        Text("A follows the background, and the rainbow mixes any color.${if (presets === Paints) "" else " “Suggested” are your wallpaper's main colors."}", color = quiet, style = MaterialTheme.typography.bodyMedium)
        BlendChoice(look.theme, auto, presets, title = "Theme", autoName = "Follows the background") { onLook(look.copy(theme = it)) }
        Measure("Vibrancy", look.vibrancy, 0f..2f, Steps.vibrancy) { onLook(look.copy(vibrancy = (it * 20).roundToInt() / 20f)) }

        Heading("Glass")
        Text(if (look.backdrop == Backdrop.Picture) "How colors with transparency show the background picture." else "Colors with transparency turn into glass over a background picture. Choose one in Settings, Look.", color = quiet, style = MaterialTheme.typography.bodyMedium)
        if (look.backdrop == Backdrop.Picture) {
            Measure("Blur", look.glassBlur, 0f..1f, Steps.glass) { onLook(look.copy(glassBlur = (it * 20).roundToInt() / 20f)) }
            Measure("Bend", look.glassBend, 0f..1f, Steps.glass) { onLook(look.copy(glassBend = (it * 20).roundToInt() / 20f)) }
        }

        Heading("Ready-made")
        Pick("Mix", Mix.entries, Mix.entries.find { it.apply(look, auto) == look }, { it.title }) { onLook(it.apply(look, auto)) }

        Heading("What gets which color")
        for (area in Area.entries) {
            val fill = look.fill(area)
            fun set(to: Fill) = onLook((if (area == Area.Apps) look.copy(duo = false, dice = look.dice.copy(ground = null)) else look).copy(areas = if (to == Fill()) look.areas - area else look.areas + (area to to)))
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
                    val kinds = listOf("Standard", "Follow theme", "Black", "Its own")
                    Pick("Color of ${area.title.replaceFirstChar { it.lowercase() }}", kinds, kinds[when { fill.from == From.Standard -> 0; fill.from == From.Theme -> 1; fill.own == black -> 2; else -> 3 }], { it }) { when (kinds.indexOf(it)) {
                        0 -> set(Fill())
                        1 -> set(fill.copy(from = From.Theme))
                        2 -> set(Fill(From.Own, black))
                        else -> set(fill.copy(from = From.Own, own = theme))
                    } }
                    if (fill.from == From.Own && fill.own != black) BlendChoice(fill.own, theme, presets, "${area.title}: ", "Its color", "Your theme", start = true) { set(fill.copy(own = it)) }
                    if (area.soft && fill.from != From.Standard && !(fill.from == From.Own && fill.own == black)) {
                        Measure("Strength", fill.strength, .1f..1f, Steps.strength) { set(fill.copy(strength = (it * 20).roundToInt() / 20f)) }
                    }
                    fun twentieths(value: Float) = (value * 20).roundToInt() / 20f
                    if (area == Area.Pages) Measure("How solid", look.pageSolid, 0f..1f, Steps.solid, "How solid pages are") { onLook(look.copy(pageSolid = twentieths(it))) }
                    if (area == Area.Cards) {
                        Measure("How solid", look.cardSolid, 0f..1f, Steps.solid, "How solid settings tabs are") { onLook(look.copy(cardSolid = twentieths(it))) }
                        Measure("Roundness", look.cardRound, Look.CARD_ROUND, Steps.round, "Roundness of settings tabs", { "${it.roundToInt()} dp" }) { onLook(look.copy(cardRound = it.roundToInt().toFloat())) }
                        Measure("Edge", look.cardEdge, Look.CARD_EDGE, Steps.edge, "Edge of settings tabs", { "${(it * 2).roundToInt() / 2f} dp" }) { onLook(look.copy(cardEdge = (it * 2).roundToInt() / 2f)) }
                        if (look.blendOf(Area.Cards, theme) == null) Toggle("A hint of color on each", "On the front page of Settings.", look.cardTint, 0.dp) { onLook(look.copy(cardTint = it)) }
                    }
                    if (area == Area.Apps && fill.from != From.Standard) {
                        val only = look.appsOnly
                        Text(if (only == null) "All apps, except those you gave a look of their own." else "${only.size} of ${apps.size} apps.", color = quiet, style = MaterialTheme.typography.bodyMedium)
                        SideButton({ choosing = true }) { Text("Choose which apps") }
                    }
                }
            }
        }
        Toggle("One gradient across all hexagons", "Instead of starting again on each one. For app icons, Kousmouli's icons and shortcut buttons that follow a gradient above.", look.flow, 0.dp) { onLook(look.copy(flow = it)) }
    }
    if (choosing) AppsDialog(apps, look.appsOnly ?: apps.map { it.key }.toSet(), "Save", { choosing = false }) { chosen ->
        choosing = false
        onLook(look.copy(appsOnly = chosen.takeIf { it.size < apps.size }))
    }
}
