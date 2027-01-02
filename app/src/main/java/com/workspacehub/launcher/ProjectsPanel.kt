package com.workspacehub.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun dayOf(time: String) = runCatching {
    Instant.parse(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}.getOrNull()

/** A letter on a color, as a picture. */
private fun letterIcon(letter: String, color: Blend, face: Typeface): HexIcon {
    val side = 200
    val picture = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = (if (color.middle.luminance() > .6f) Color.Black else Color.White).toArgb()
        textSize = side * .4f
        textAlign = Paint.Align.CENTER
        typeface = face
    }
    Canvas(picture).run {
        if (color.second == null) drawColor(color.first) else drawPaint(Paint().apply { shader = slope(side, color.angle, color.first, color.second) })
        drawText(letter.take(1).uppercase(), side / 2f, side / 2f - (paint.ascent() + paint.descent()) / 2, paint)
    }
    return HexIcon(picture, color.middle)
}

/** Your repositories as hexagons of their logos, laid out and moving like All apps, with favorites nearest to the middle. [onFind] looks for icons they don't have yet. */
@Composable
fun ProjectsPanel(
    model: Projects, icons: Map<String, HexIcon>, look: Look, onFind: () -> Unit, onRepo: (Repo) -> Unit, onMenu: (Repo, Rect) -> Unit, onLink: (String) -> Unit,
    /** The icon of the app that the middle hexagon shows, if it shows one. */
    hubFace: HexIcon? = null, hubName: String = "", onHub: () -> Unit = {}, onHubHold: () -> Unit = {},
) {
    LaunchedEffect(model.signedIn) { if (model.signedIn && model.repos.isEmpty()) model.refresh() }
    LaunchedEffect(model.signedIn, model.repos) { onFind() }
    if (!model.signedIn) return SignIn(model, onLink)
    var query by remember { mutableStateOf("") }
    val font = LocalSkin.current.font ?: FontFamily.Default
    val resolver = LocalFontFamilyResolver.current
    val face = remember(font, resolver) { resolver.resolve(font, FontWeight.Bold).value as Typeface }
    val letters = remember(face) { HashMap<Pair<String, Blend>, HexIcon>() }
    val entries = model.repos.filter { it.name.contains(query.trim(), ignoreCase = true) }.map { repo ->
        val project = model.projects[repo.name] ?: Project()
        val icon = repo.tile(project).iconKey?.let(icons::get) ?: letters.getOrPut(repo.short.take(1) to project.color) { letterIcon(repo.short, project.color, face) }
        project.favorite to AppEntry(repo.name, repo.short, icon)
    }
    val (favorites, others) = entries.partition { it.first }.let { (a, b) -> a.map { it.second } to b.map { it.second } }
    Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
        Row(Modifier.padding(start = 24.dp, end = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Text("Projects", Modifier.weight(1f).shrinkToFit(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall)
            WordButton({ model.refresh() }, enabled = !model.busy) { Text(if (model.busy) "Refreshing…" else "Refresh") }
            WordButton(model::signOut) { Text("Sign out") }
        }
        if (model.repos.size > 8) OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), placeholder = { Text("Find a repository") }, singleLine = true,
        )
        model.problem?.let { Text(it, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), MaterialTheme.colorScheme.error) }
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        if (entries.isEmpty()) {
            if (!model.busy) Text(if (query.isBlank()) "No repositories. Check which ones your token can see." else "No match.", Modifier.padding(24.dp), quiet)
        } else {
            val groups = if (favorites.isEmpty()) listOf(null to others) else listOf<Pair<String?, List<AppEntry>>>("Favorites" to favorites, "Other projects" to others).filter { it.second.isNotEmpty() }
            val disk = look.disk
            val hub = look.projectHub
            val room = Modifier.weight(1f).fillMaxWidth()
            val keys = (favorites + others).map { it.key }
            if (disk.view == AppsView.Honeycomb) Honeycomb(groups, false, { onRepo(model.repo(it.key)) }, { app, at -> onMenu(model.repo(app.key), at) }, room, null, look.slideApps, look.swipe, look.snap, look.projectCorner)
            else DiskView(
                remember(keys, favorites.size, disk.view, disk.rings) {
                    if (disk.view == AppsView.Pie && favorites.isNotEmpty() && others.isNotEmpty()) listOf(pie("", groups.map { (title, some) -> Group(title.orEmpty(), some.map { it.key }) }))
                    else keys.chunked(roomIn(disk.rings)).map { spiral("", it) }
                },
                { name -> model.repo(name).tile(model.projects[name]) }, { model.repo(it).short }, icons, if (!hub.show) null else hubFace ?: hubIcon(hub.icon, look.duo, hub.color), hub.label.ifEmpty { hubName },
                look.showApps, disk, look.slideApps, look.swipe, false, { onRepo(model.repo(it)) }, { name, at -> onMenu(model.repo(name), at) }, onHub, onHubHold, room,
                size = look.projectSize, morph = query.isNotBlank(), snap = look.snap, corner = look.projectCorner, hubSize = hub.size, hubLabel = hub.label,
            )
            if (favorites.isEmpty()) Text("Hold a project to make it a favorite.", Modifier.fillMaxWidth().padding(12.dp), quiet, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun RepoLogo(repo: Repo, project: Project?, icons: Map<String, HexIcon>, size: Int) =
    HexBadge(repo.tile(project).iconKey?.let(icons::get), repo.short, project?.color ?: Blend(SLATE), size)

@Composable
private fun SignIn(model: Projects, onLink: (String) -> Unit) = Column(
    Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(12.dp),
) {
    var token by remember { mutableStateOf("") }
    Text("Connect GitHub", style = MaterialTheme.typography.headlineSmall)
    Text("GitHub signs apps in with a token, a password you make just for this app. It only needs to read, and it's stored encrypted on this phone.")
    Text("1. Open GitHub and choose \"All repositories\". The rest is filled in.\n2. Tap Generate token and copy it.\n3. Paste it here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    SideButton({ onLink(GitHub.NEW_TOKEN) }) { Text("Make a token on GitHub") }
    OutlinedTextField(
        token, { token = it }, Modifier.fillMaxWidth(), label = { Text("Token") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
    )
    model.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    MainButton({ model.signIn(token) }, enabled = token.isNotBlank() && !model.busy) { Text(if (model.busy) "Connecting…" else "Connect") }
}

private enum class Part(val title: String) { Work("Work"), Activity("Activity"), Issues("Issues"), Releases("Releases") }

/** One repository: its chats, to-dos and notes, and what is happening on GitHub. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectPage(repo: Repo, model: Projects, icons: Map<String, HexIcon>, onLink: (String) -> Unit, onSave: (Project, Picked?) -> Unit, onBack: () -> Unit, edit: Boolean = false, onFind: () -> Unit = {}) {
    val project = model.projects[repo.name] ?: Project()
    var editing by remember { mutableStateOf(edit) }
    if (editing) return ProjectForm(repo, project, repo.tile(project).iconKey?.let(icons::get), { model.iconsOf(repo.name, 8) }, { editing = false; onFind() }, { to, picture -> editing = false; onSave(to, picture) }) { if (edit) onBack() else editing = false }

    var part by rememberSaveable { mutableStateOf(Part.Work) }
    var problem by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    LaunchedEffect(repo.name, tries, model.signedIn) {
        busy = true
        problem = model.look(repo.name)
        busy = false
    }
    val found = model.details[repo.name]
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    FormPage(repo.short, onBack, keep = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RepoLogo(repo, project, icons, 84)
            Column(Modifier.padding(start = 16.dp)) {
                Text(repo.name, Modifier.shrinkToFit(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                if (repo.about.isNotEmpty()) Text(repo.about, color = quiet)
                val facts = listOfNotNull(repo.language.ifEmpty { null }, if (repo.pushed.isEmpty()) null else if (repo.private) "Private" else "Public", dayOf(repo.pushed))
                if (facts.isNotEmpty()) Text(facts.joinToString(", "), color = quiet, style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WordButton({ editing = true }) { Text("Set logo and chats") }
                    WordButton({ onSave(project.copy(favorite = !project.favorite), null) }) { Text(if (project.favorite) "Remove favorite" else "Make favorite") }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in Part.entries) Chip(option == part, { part = option }, { Text(option.title) })
        }
        if (part == Part.Work) {
            for (chat in project.chats) MainButton({ onLink(chat.link) }, Modifier.fillMaxWidth()) { Text(chat.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            SideButton({ onLink("claude://code/new?repo=${repo.name}") }, Modifier.fillMaxWidth()) { Text("Start a new Claude Code chat") }
            SideButton({ onLink(repo.page) }, Modifier.fillMaxWidth()) { Text("Open on GitHub") }
            Heading("To-dos")
            TaskList(project.tasks) { onSave(project.copy(tasks = it.ifEmpty { null }), null) }
            Heading("Notes")
            // Typed text stays here while it is saved, so fast typing can't be undone by a slow save.
            var notes by remember { mutableStateOf(project.notes.orEmpty()) }
            OutlinedTextField(notes, { notes = it.take(5_000); model.set(repo.name, project.copy(notes = notes.ifBlank { null })) }, Modifier.fillMaxWidth(), placeholder = { Text("Ideas, links, anything") }, minLines = 4)
        } else {
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (found == null) {
                if (busy) Text("Checking…", color = quiet)
            } else when (part) {
                Part.Activity -> {
                    Entries("Builds", found.builds, "No builds on GitHub yet.", onLink)
                    Entries("Commits", found.commits, "No commits yet.", onLink)
                }
                Part.Issues -> {
                    Entries("Pull requests", found.pulls, "No open pull requests.", onLink)
                    Entries("Issues", found.issues, "No open issues.", onLink)
                }
                else -> Entries("Releases", found.releases, "No releases yet.", onLink)
            }
            if (!busy) WordButton({ tries++ }) { Text("Check again") }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)

@Composable
private fun ColumnScope.Entries(title: String, entries: List<Entry>?, none: String, onLink: (String) -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Heading(title)
    if (entries == null) {
        Text("Your GitHub token can't see these. Allow it on GitHub: choose the token, then Edit, and add read access to ${title.lowercase()}.", color = quiet)
        WordButton({ onLink(GitHub.MY_TOKENS) }) { Text("Open my tokens") }
    } else if (entries.isEmpty()) Text(none, color = quiet)
    for (entry in entries.orEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(role = Role.Button) { onLink(entry.page) }.padding(vertical = 6.dp)) {
            Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(entry.about.ifEmpty { null }, dayOf(entry.time)).joinToString(", "), color = quiet, style = MaterialTheme.typography.bodyMedium)
        }
        if (entry.download != null) WordButton({ onLink(entry.download) }) { Text("Download app") }
    }
}

private val SLATE_BLEND = Blend(SLATE)

@Composable
private fun ProjectForm(repo: Repo, old: Project, oldIcon: HexIcon?, look: () -> List<FoundIcon>, onFind: () -> Unit, onSave: (Project, Picked?) -> Unit, onBack: () -> Unit) {
    val chats = remember { old.chats.ifEmpty { listOf(Chat("", "")) }.toMutableStateList() }
    val icon = remember { IconChoice(old.color, old.logo, oldIcon) }
    val first = remember { old.logo }
    var found by remember { mutableStateOf<List<FoundIcon>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(repo.name) { withContext(Dispatchers.IO) { runCatching(look) }.onSuccess { found = it }.onFailure { failed = true } }
    fun wrong(chat: Chat) = chat.link.isNotBlank() && chatLink(chat.link) == null
    FormPage("Set up ${repo.short}", onBack) {
        Text("Logo", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        IconPicker(icon, repo.short)
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        Text("In this repository", color = quiet, style = MaterialTheme.typography.labelLarge)
        val some = found
        if (some.isNullOrEmpty()) Text(if (failed) "GitHub couldn't be reached." else if (some == null) "Looking…" else "No icons found in it.", color = quiet)
        else Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            some.forEachIndexed { i, one ->
                val badge = remember(one) { Logo.ofPicture(one.bitmap, false).at(IconStyle(), 192) }
                Box(Modifier.clickable(role = Role.Button) { icon.take(Picked(one.bitmap)) }.semantics { contentDescription = "Icon ${i + 1}, ${one.from.substringAfterLast('/')}" }) { HexBadge(badge, "", SLATE_BLEND, 64) }
            }
        }
        if (old.own) SideButton(onFind) { Text("Find again") }
        Text(if (old.own) "You chose this one, so it stays. Find again goes back to the icon that is found by itself." else "Found by itself and kept up to date. One that you choose or crop stays.", color = quiet, style = MaterialTheme.typography.bodyMedium)
        Heading("Claude chats")
        chats.forEachIndexed { i, chat ->
            OutlinedTextField(chat.name, { chats[i] = chat.copy(name = it.take(40)) }, Modifier.fillMaxWidth(), label = { Text("Chat ${i + 1} name") }, singleLine = true)
            OutlinedTextField(
                chat.link, { chats[i] = chat.copy(link = it) }, Modifier.fillMaxWidth(), label = { Text("Chat ${i + 1} link") }, singleLine = true, isError = wrong(chat),
                supportingText = { Text(if (wrong(chat)) "This needs to be a claude.ai link." else "Paste the chat's claude.ai link.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            if (chats.size > 1) WordButton({ chats.removeAt(i) }) { Text("Remove chat ${i + 1}") }
        }
        WordButton({ chats.add(Chat("", "")) }) { Text("Add another chat") }
        MainButton({
            val kept = chats.filter { it.link.isNotBlank() }.mapIndexed { i, chat -> Chat(chat.name.trim().ifEmpty { "Claude chat" + if (i > 0) " ${i + 1}" else "" }, chatLink(chat.link)!!) }
            onSave(old.copy(chats = kept, color = icon.color, logo = if (icon.picked == null && icon.file == first) old.logo else icon.file), icon.picked)
        }, enabled = chats.none(::wrong) && !icon.busy) { Text("Save") }
    }
}
