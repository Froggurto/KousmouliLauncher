package com.workspacehub.launcher

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** An icon being chosen: a new picture, the one it had before, or a letter on a color. */
class IconChoice(color: Int, private val oldFile: String?, private val oldIcon: HexIcon?) {
    var color by mutableIntStateOf(color)
    var picture by mutableStateOf<Bitmap?>(null)
    /** How the new picture is shown. */
    var style by mutableStateOf(IconStyle())
    val picked get() = picture?.let { Picked(it, style) }
    var keepsOld by mutableStateOf(oldFile != null)
    var busy by mutableStateOf(false)

    /** The file to keep using, when no new picture was chosen. */
    val file get() = oldFile.takeIf { keepsOld && picture == null }
    val old get() = oldIcon.takeIf { keepsOld }
}

/** A hexagon showing [icon], or a letter while there is none. */
@Composable
fun HexBadge(icon: HexIcon?, letter: String, color: Color, size: Int) = Box(Modifier.size(size.dp).clip(HexShape).background(color), Alignment.Center) {
    if (icon != null) Image(remember(icon) { icon.bitmap.asImageBitmap() }, null, Modifier.fillMaxSize())
    else Text(
        letter.trim().take(1).uppercase(), fontSize = (size * .4f).sp, fontWeight = FontWeight.Medium,
        color = if (color.luminance() > .6f) Color.Black else Color.White,
    )
}

/** Chooses an icon. [site] is the address to look for one at; [offersSite] shows that button. */
@Composable
fun IconPicker(choice: IconChoice, letter: String, offersSite: Boolean = false, site: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    fun load(failed: String, read: () -> Bitmap?) {
        choice.busy = true
        note = null
        scope.launch {
            val found = withContext(Dispatchers.IO) { read() }
            choice.busy = false
            if (found != null) { choice.picture = found; choice.style = IconStyle() } else note = failed
        }
    }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) load("That picture couldn't be read.") { readPicture(context, uri) }
    }
    val logo = remember(choice.picture) { choice.picture?.let(Logo::ofPicture) }
    val icon = remember(logo, choice.style) { logo?.at(choice.style, 256) } ?: choice.old

    Row(verticalAlignment = Alignment.CenterVertically) {
        HexBadge(icon, letter, Color(choice.color), 84)
        Column(Modifier.padding(start = 12.dp)) {
            if (offersSite) TextButton({ site?.let { load("No icon found on that site.") { fetchSiteIcon(it) } } }, enabled = site != null && !choice.busy) {
                Text(if (choice.busy) "Looking…" else "Use the site's icon")
            }
            TextButton({ picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, enabled = !choice.busy) { Text("Choose a picture") }
            if (icon != null) TextButton({ choice.picture = null; choice.keepsOld = false }) { Text("Use a letter instead") }
        }
    }
    note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (logo != null) IconLook(logo, choice.style) { choice.style = it }
    // The color is only for the letter.
    else if (icon == null) ColorRow(choice.color) { choice.color = it }
}

/** A titled page with a back arrow and a scrolling column of fields. */
@Composable
fun FormPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TitleRow(title, "Back", onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), content = content,
        )
    }
}
