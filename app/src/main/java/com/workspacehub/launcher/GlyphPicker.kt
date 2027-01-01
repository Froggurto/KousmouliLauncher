package com.workspacehub.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** The whole icon library in groups, with a search. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlyphPicker(selected: String?, onClose: () -> Unit, onPick: (Glyph) -> Unit) = ModalBottomSheet(
    onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = LongHex(most = 30.dp), containerColor = hexStyle(Kind.Card, Where.PopUps).fill?.on(LocalGlass.current.tone)?.middle ?: MaterialTheme.colorScheme.surfaceContainerLow,
    dragHandle = { Box(Modifier.padding(vertical = 14.dp).size(54.dp, 8.dp).clip(PillShape).background(MaterialTheme.colorScheme.outline)) },
) {
    var query by remember { mutableStateOf("") }
    val groups = remember(query) { Glyphs.all.filter { it.matches(query) }.groupBy { it.group } }
    val colors = MaterialTheme.colorScheme
    val chosen = LocalSkin.current.switches ?: Blend(colors.primary)
    SearchField(query, { query = it }, "Search icons", Modifier.fillMaxWidth().padding(horizontal = 16.dp))
    LazyVerticalGrid(GridCells.Adaptive(54.dp), Modifier.fillMaxWidth().fillMaxHeight(.85f).semantics { contentDescription = "Icon library" }, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((group, glyphs) in groups) {
            item(key = "group $group", span = { GridItemSpan(maxLineSpan) }) { Text(group.uppercase(), Modifier.padding(top = 12.dp, bottom = 4.dp), colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge) }
            items(glyphs, key = { it.name }) { glyph ->
                val on = Glyphs.find(selected) == glyph
                val shape = HexShape
                Box(
                    Modifier.aspectRatio(1f).clip(shape).selectable(on, role = Role.RadioButton) { onPick(glyph) }.semantics { contentDescription = "${glyph.title} icon" }
                        .then(if (on) Modifier.background(chosen.brush) else Modifier.background(colors.surfaceContainer)).border(1.dp, colors.outlineVariant, shape), Alignment.Center,
                ) { GlyphIcon(glyph, 30.dp, if (on) chosen.ink else colors.onSurface) }
            }
        }
        if (groups.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("No icon matches “${query.trim()}”.", Modifier.padding(8.dp), colors.onSurfaceVariant) }
    }
}
