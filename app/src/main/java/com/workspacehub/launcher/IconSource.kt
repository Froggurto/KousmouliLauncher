package com.workspacehub.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** Saves a picture for an icon and returns its key, which starts with "file:". Null where nothing can be saved. */
val LocalKeep = staticCompositionLocalOf<(suspend (Picked) -> String)?> { null }

/** In place of an icon: whatever the button that leads to a workspace shows. */
const val OPENER = "opener"

/**
 * The one way to choose an icon for something: a drawing, an app's icon, a picture or one from an icon pack. Null for [now] means [usual], which shows [base].
 * [opener] is what the button of a workspace shows, which then is on offer too.
 */
@Composable
fun IconSource(now: String?, base: String, apps: List<AppEntry>, usual: String? = null, opener: String? = null, onPick: (String?) -> Unit) {
    var drawing by remember { mutableStateOf(false) }
    var borrowing by remember { mutableStateOf(false) }
    var packing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val keep = LocalKeep.current
    val scope = rememberCoroutineScope()
    fun take(picked: Picked) { if (keep != null) scope.launch { onPick(keep(picked)) } }
    val cropper = rememberCropper(Frame.Hexagon, note = { note = it }, onPicked = ::take)
    val kinds = buildList { if (usual != null) add(usual); if (opener != null) add("Same as its button"); add("A drawing"); add("An app's icon"); if (keep != null) { add("A picture"); add("From an icon pack") } }
    val kind = when { now == null -> usual; now == OPENER -> "Same as its button"; now.startsWith("app:") -> "An app's icon"; now.startsWith("file:") -> "A picture"; else -> "A drawing" }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        val shown = when { now == null -> base; now == OPENER -> opener ?: base; else -> now }
        Box(Modifier.size(60.dp).clipHex(), Alignment.Center) {
            val key = if (now == OPENER && opener != null && !opener.startsWith("@")) opener.removePrefix("app:") else iconKeyIn(shown)
            val picture = key?.let { LocalFaces.current[it] } ?: apps.find { it.key == key }?.icon
            if (picture != null) HexBadge(picture, "", picture.color, 60) else GlyphBadge(shown.takeIf { Glyphs.find(it) != null } ?: "hexagons")
        }
        Pick("Icon", kinds, kind, { it }, Modifier.weight(1f)) { when (it) {
            usual -> onPick(null)
            "Same as its button" -> onPick(OPENER)
            "A drawing" -> drawing = true
            "An app's icon" -> borrowing = true
            "A picture" -> cropper.pick()
            else -> packing = true
        } }
    }
    note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (drawing) GlyphPicker(now, { drawing = false }) { drawing = false; onPick(it.key) }
    if (borrowing) AppPick(apps, { borrowing = false }) { borrowing = false; onPick("app:${it.key}") }
    if (packing) PackPicker({ packing = false }) { packing = false; take(Picked(it)) }
}

/** An icon pack on this phone. */
class IconPack(val name: String, val id: String)

/** Reads the icon packs that other apps bring along. Their icons are only looked at, and the one you choose is copied. */
object IconPacks {
    fun all(context: Context): List<IconPack> = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME").flatMap { context.packageManager.queryIntentActivities(Intent(it), 0) }.distinctBy { it.activityInfo.packageName }
        .map { IconPack(it.activityInfo.applicationInfo.loadLabel(context.packageManager).toString(), it.activityInfo.packageName) }.sortedBy { it.name.lowercase() }

    /** The names of the icons in a pack, from the list each has of which app gets which. */
    @SuppressLint("DiscouragedApi") // They belong to another app, so there is no other way.
    fun names(context: Context, pack: IconPack): List<String> = runCatching {
        val theirs = context.packageManager.getResourcesForApplication(pack.id)
        val id = theirs.getIdentifier("appfilter", "xml", pack.id)
        val found = LinkedHashSet<String>()
        fun read(parser: XmlPullParser) {
            while (parser.next() != XmlPullParser.END_DOCUMENT && found.size < MOST) if (parser.eventType == XmlPullParser.START_TAG && parser.name == "item") parser.getAttributeValue(null, "drawable")?.let(found::add)
        }
        if (id != 0) read(theirs.getXml(id))
        else theirs.assets.open("appfilter.xml").use { input -> read(XmlPullParserFactory.newInstance().newPullParser().apply { setInput(input, null) }) }
        found.sorted()
    }.getOrDefault(emptyList())

    @SuppressLint("DiscouragedApi")
    fun icon(context: Context, pack: IconPack, name: String, size: Int): Bitmap? = runCatching {
        val theirs = context.packageManager.getResourcesForApplication(pack.id)
        theirs.getIdentifier(name, "drawable", pack.id).takeIf { it != 0 }?.let { theirs.getDrawable(it, null)?.toBitmap(size, size) }
    }.getOrNull()

    private const val MOST = 12_000
}

/** Chooses an icon from one of the packs on this phone. */
@Composable
fun PackPicker(onClose: () -> Unit, onPick: (Bitmap) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val packs by produceState<List<IconPack>?>(null) { value = withContext(Dispatchers.IO) { runCatching { IconPacks.all(context) }.getOrDefault(emptyList()) } }
    var chosen by remember { mutableStateOf<IconPack?>(null) }
    val pack = chosen ?: packs?.firstOrNull()
    val names by produceState<List<String>?>(null, pack) { value = null; value = pack?.let { withContext(Dispatchers.IO) { IconPacks.names(context, it) } } }
    var query by remember { mutableStateOf("") }
    HexDialog(onClose, { WordButton(onClose) { Text("Cancel") } }, title = { Text("Icon packs") }, text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val list = packs
        if (list == null) Quiet("Looking for icon packs…")
        else if (list.isEmpty()) Quiet("There is no icon pack on this phone. Once you install one from an app store, it shows up here.")
        else {
            Pick("Pack", list, pack, { it.name }) { chosen = it; query = "" }
            SearchField(query, { query = it }, "Search this pack", Modifier.fillMaxWidth())
            val found = names?.filter { it.contains(query.trim().replace(' ', '_'), true) }
            if (found == null) Quiet("Reading it…") else if (found.isEmpty()) Quiet("No icon found.")
            else LazyVerticalGrid(GridCells.Adaptive(58.dp), Modifier.fillMaxWidth().height(360.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(found, key = { it }) { name ->
                    val icon by produceState<Bitmap?>(null, name, pack) { value = withContext(Dispatchers.IO) { IconPacks.icon(context, pack!!, name, 144) } }
                    Box(Modifier.aspectRatio(.87f).clipHex().background(MaterialTheme.colorScheme.onSurface.copy(alpha = .07f)).clickable(role = Role.Button) { scope.launch { withContext(Dispatchers.IO) { IconPacks.icon(context, pack!!, name, 432) }?.let(onPick) } }.semantics { contentDescription = name.replace('_', ' ') }, Alignment.Center) {
                        icon?.let { Image(it.asImageBitmap(), null, Modifier.size(42.dp)) }
                    }
                }
            }
        }
    } })
}

/** Every app on the phone, for choosing one of their icons. */
val LocalApps = staticCompositionLocalOf<List<AppEntry>> { emptyList() }
