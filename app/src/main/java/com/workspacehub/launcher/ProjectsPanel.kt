package com.workspacehub.launcher

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun dayOf(time: String) = runCatching {
    Instant.parse(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}.getOrNull()

@Composable
fun ProjectsPanel(model: Projects, icons: Map<String, HexIcon>, onRepo: (Repo) -> Unit, onLink: (String) -> Unit) {
    LaunchedEffect(model.signedIn) { if (model.signedIn && model.repos.isEmpty()) model.refresh() }
    if (!model.signedIn) return SignIn(model, onLink)
    var query by remember { mutableStateOf("") }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            Row(Modifier.padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Projects", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                TextButton({ model.refresh() }, enabled = !model.busy) { Text(if (model.busy) "Refreshing…" else "Refresh") }
                TextButton(model::signOut) { Text("Sign out") }
            }
            if (model.repos.size > 8) OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), placeholder = { Text("Find a repository") }, singleLine = true,
            )
            model.problem?.let { Text(it, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), MaterialTheme.colorScheme.error) }
        }
        val shown = model.repos.filter { it.name.contains(query.trim(), ignoreCase = true) }
        items(shown, key = { it.name }) { repo ->
            Row(
                Modifier.clickable(role = Role.Button) { onRepo(repo) }.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RepoLogo(repo, model.projects[repo.name], icons, 52)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(repo.short, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        listOfNotNull(repo.language.ifEmpty { null }, if (repo.private) "Private" else "Public", dayOf(repo.pushed)).joinToString(", "),
                        color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        if (shown.isEmpty() && !model.busy) item { Text(if (query.isBlank()) "No repositories. Check which ones your token can see." else "No match.", Modifier.padding(24.dp), quiet) }
    }
}

@Composable
private fun RepoLogo(repo: Repo, project: Project?, icons: Map<String, HexIcon>, size: Int) =
    HexBadge(project?.logo?.let { icons["file:$it"] }, repo.short, Color(project?.color ?: SLATE), size)

@Composable
private fun SignIn(model: Projects, onLink: (String) -> Unit) = Column(
    Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(12.dp),
) {
    var token by remember { mutableStateOf("") }
    Text("Connect GitHub", style = MaterialTheme.typography.headlineSmall)
    Text("GitHub signs apps in with a token, a password you make just for this app. It only needs to read, and it's stored encrypted on this phone.")
    Text("1. Open GitHub and choose \"All repositories\". The rest is filled in.\n2. Tap Generate token and copy it.\n3. Paste it here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton({ onLink(GitHub.NEW_TOKEN) }) { Text("Make a token on GitHub") }
    OutlinedTextField(
        token, { token = it }, Modifier.fillMaxWidth(), label = { Text("Token") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
    )
    model.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button({ model.signIn(token) }, enabled = token.isNotBlank() && !model.busy) { Text(if (model.busy) "Connecting…" else "Connect") }
}

/** One repository: its chat, code and builds, and settings for its logo and chat link. */
@Composable
fun ProjectPage(repo: Repo, model: Projects, icons: Map<String, HexIcon>, onLink: (String) -> Unit, onSave: (Project, Bitmap?) -> Unit, onBack: () -> Unit) {
    val project = model.projects[repo.name] ?: Project()
    var editing by remember { mutableStateOf(false) }
    if (editing) return ProjectForm(repo, project, project.logo?.let { icons["file:$it"] }, { to, picture -> editing = false; onSave(to, picture) }) { editing = false }

    var builds by remember { mutableStateOf<Result<Builds>?>(null) }
    LaunchedEffect(repo.name) { builds = model.builds(repo.name) }
    FormPage(repo.short, onBack) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RepoLogo(repo, project, icons, 84)
            Column(Modifier.padding(start = 16.dp)) {
                Text(repo.name, style = MaterialTheme.typography.titleMedium)
                if (repo.about.isNotEmpty()) Text(repo.about, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton({ editing = true }, contentPadding = PaddingValues(0.dp)) { Text("Set logo and chat") }
            }
        }
        if (project.chat != null) Button({ onLink(project.chat) }, Modifier.fillMaxWidth()) { Text("Open its Claude chat") }
        OutlinedButton({ onLink("claude://code/new?repo=${repo.name}") }, Modifier.fillMaxWidth()) { Text("Start a new Claude Code chat") }
        OutlinedButton({ onLink(repo.page) }, Modifier.fillMaxWidth()) { Text("Open on GitHub") }
        HorizontalDivider()
        Text("Builds", style = MaterialTheme.typography.titleMedium)
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        builds?.onSuccess { found ->
            if (found.latest != null) {
                Text(found.latest)
                TextButton({ onLink(found.latestPage ?: "${repo.page}/actions") }, contentPadding = PaddingValues(0.dp)) { Text("See the build") }
            } else Text("No builds on GitHub yet.", color = quiet)
            if (found.download != null) Button({ onLink(found.download) }) { Text("Download the app, ${found.release}") }
            else if (found.release != null) Text("Release ${found.release} has no Android app file.", color = quiet)
        }?.onFailure { Text(model.explainBuilds(it), color = MaterialTheme.colorScheme.error) } ?: Text("Checking…", color = quiet)
    }
}

@Composable
private fun ProjectForm(repo: Repo, old: Project, oldIcon: HexIcon?, onSave: (Project, Bitmap?) -> Unit, onBack: () -> Unit) {
    var chat by remember { mutableStateOf(old.chat.orEmpty()) }
    val icon = remember { IconChoice(old.color, old.logo, oldIcon) }
    val link = chatLink(chat)
    val wrong = chat.isNotBlank() && link == null
    FormPage("Set up ${repo.short}", onBack) {
        Text("Logo", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        IconPicker(icon, repo.short)
        OutlinedTextField(
            chat, { chat = it }, Modifier.fillMaxWidth(), label = { Text("Claude chat link") }, singleLine = true, isError = wrong,
            supportingText = { Text(if (wrong) "This needs to be a claude.ai link." else "Optional. Paste the chat's claude.ai link.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        Button({ onSave(Project(link, icon.color, icon.file), icon.picture) }, enabled = !wrong && !icon.busy) { Text("Save") }
    }
}
