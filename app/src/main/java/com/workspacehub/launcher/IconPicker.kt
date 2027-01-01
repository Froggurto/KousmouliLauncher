package com.workspacehub.launcher

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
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
class IconChoice(color: Blend, private val oldFile: String?, private val oldIcon: HexIcon?) {
    var color by mutableStateOf(color)
    var picture by mutableStateOf<Bitmap?>(null)
    /** How the new picture is shown. */
    var style by mutableStateOf(IconStyle())
    /** One from the library instead, by its key. */
    var glyph by mutableStateOf(oldFile?.takeIf { it.startsWith("@") })
    /** The picture it was cropped from, and how. */
    var whole: Bitmap? = null
    var cut by mutableStateOf<Cut?>(null)
    val picked get() = picture?.let { Picked(it, style, whole, cut) }
    val oldName get() = oldFile?.takeIf { keepsOld && !it.startsWith("@") }

    fun take(from: Picked) { picture = from.bitmap; whole = from.whole; cut = from.cut; glyph = null; style = IconStyle() }
    var keepsOld by mutableStateOf(oldFile != null && !oldFile.startsWith("@"))
    var busy by mutableStateOf(false)

    /** The file or library icon to use, when no new picture was chosen. */
    val file get() = if (picture != null) null else glyph ?: oldFile.takeIf { keepsOld }
    val old get() = oldIcon.takeIf { keepsOld }
}

/** A hexagon showing [icon], or a letter while there is none. */
@Composable
fun HexBadge(icon: HexIcon?, letter: String, color: Color, size: Int) = HexBadge(icon, letter, Blend(color), size)

@Composable
fun HexBadge(icon: HexIcon?, letter: String, color: Blend, size: Int) = Box(Modifier.size(size.dp).clip(HexShape).then(if (icon == null) Modifier.background(color.brush) else Modifier), Alignment.Center) {
    if (icon != null) Image(remember(icon) { icon.bitmap.asImageBitmap() }, null, Modifier.fillMaxSize())
    else Text(
        letter.trim().take(1).uppercase(), fontSize = (size * .4f).sp, fontWeight = FontWeight.Medium,
        color = if (color.middle.luminance() > .6f) Color.Black else Color.White,
    )
}

/** Chooses an icon. [site] is the address to look for one at; [offersSite] shows that button. */
@Composable
fun IconPicker(choice: IconChoice, letter: String, offersSite: Boolean = false, site: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    fun load(failed: String, read: () -> Bitmap?) {
        choice.busy = true
        note = null
        scope.launch {
            val found = withContext(Dispatchers.IO) { read() }
            choice.busy = false
            if (found != null) choice.take(Picked(found)) else note = failed
        }
    }
    val cropper = rememberCropper(Frame.Hexagon, note = { note = it }) { choice.take(it) }
    val whole = LocalWhole.current
    val logo = remember(choice.picture) { choice.picture?.let { Logo.ofPicture(it, choice.cut != null) } }
    val icon = remember(logo, choice.style) { logo?.at(choice.style, 256) } ?: choice.old

    Row(verticalAlignment = Alignment.CenterVertically) {
        val glyph = choice.glyph
        if (glyph != null) Box(Modifier.size(84.dp).clipHex()) { GlyphBadge(glyph) } else HexBadge(icon, letter, choice.color, 84)
        Column(Modifier.padding(start = 12.dp)) {
            if (offersSite) WordButton({ site?.let { load("No icon found on that site.") { fetchSiteIcon(it) } } }, enabled = site != null && !choice.busy) {
                Text(if (choice.busy) "Looking…" else "Use the site's icon")
            }
            WordButton(cropper.pick, enabled = !choice.busy) { Text("Choose a picture") }
            if (choice.picture != null || choice.oldName != null) WordButton({
                val from = choice.picture?.let { (choice.whole ?: it) to (choice.cut ?: Cut()) } ?: choice.oldName?.let(whole)
                if (from != null) cropper.again(from.first, from.second) else note = "That picture couldn't be read."
            }) { Text("Crop it") }
            WordButton({ picking = true }, enabled = !choice.busy) { Text("Choose an icon") }
            if (icon != null || choice.glyph != null) WordButton({ choice.picture = null; choice.glyph = null; choice.keepsOld = false }) { Text("Use a letter instead") }
        }
    }
    note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (logo != null) IconLook(logo, choice.style) { choice.style = it }
    // The color is only for the letter.
    else if (icon == null && choice.glyph == null) BlendChoice(choice.color, null, null, title = "Color behind the letter") { to -> to?.let { choice.color = it } }
    if (picking) GlyphPicker(choice.glyph, { picking = false }) { choice.glyph = it.key; choice.picture = null; picking = false }
}

/** A titled page with a back arrow and a scrolling column of fields. With [keep] it is still scrolled as far when you come back to it. */
@Composable
fun FormPage(title: String, onBack: () -> Unit, keep: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TitleRow(title, "Back", onBack)
        Column(
            Modifier.verticalScroll(keptScroll(title.takeIf { keep })).padding(horizontal = 24.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), content = content,
        )
    }
}
