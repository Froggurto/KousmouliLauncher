package com.workspacehub.launcher

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A raised hexagon that sinks when pressed and springs back. [caption] shows its name under the icon. */
@Composable
fun HexButton(@DrawableRes icon: Int, name: String, radius: Int, color: Color, caption: Boolean = false, onClick: () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val lift = animateFloatAsState(if (pressed) -1.3f else 0f, spring(.35f, 500f), label = "press")
    val painter = remember { HexPainter() }
    val ink = if (color.luminance() > .5f) Color.Black else Color.White
    Box(
        Modifier.size((radius * 1.8f).dp, (radius * 2.1f).dp).semantics(mergeDescendants = true) { contentDescription = name }
            .clickable(touches, indication = null, role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) { painter.block(this, HexPlate(radius.dp.toPx() / HexPlate.GAP), Offset.Zero, lift.value, color, null, glow = false) }
        Column(
            Modifier.graphicsLayer { translationY = -lift.value * radius * density * BLOCK_HEIGHT * .5f }, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(painterResource(icon), null, Modifier.size((radius * if (caption) .62f else .85f).dp), ink)
            if (caption) Text(name, color = ink, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1)
        }
    }
}

/** Back, home and all apps, in place of Android's own bar. */
@Composable
fun HexNavigation(home: Boolean, apps: Boolean, onBack: () -> Unit, onHome: () -> Unit, onApps: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp), Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally)) {
        fun shade(here: Boolean) = if (here) Color(0xFFE9ECEF) else Color(0xFF2B323B)
        HexButton(R.drawable.ic_back, "Go back", 26, shade(false), onClick = onBack)
        HexButton(R.drawable.ic_home, "Home screen", 26, shade(home), onClick = onHome)
        HexButton(R.drawable.ic_apps, "Every app", 26, shade(apps), onClick = onApps)
    }
