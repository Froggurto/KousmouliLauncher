package com.workspacehub.launcher

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A Claude chat that works on a project. */
data class Chat(val name: String, val link: String)

/** What you keep for one repository: its logo, Claude chats, to-dos and notes. */
data class Project(
    val chats: List<Chat> = emptyList(), val color: Blend = Blend(SLATE), val logo: String? = null,
    val favorite: Boolean = false, val tasks: String? = null, val notes: String? = null,
    /** Whether you chose the logo, or that there is none. Otherwise [found] says which one on GitHub it is, and [seen] how new the repository was then. */
    val own: Boolean = false, val found: String? = null, val seen: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("chats", JSONArray(chats.map { JSONObject().put("name", it.name).put("link", it.link) }))
        .put("color", color.toJson()).putOpt("logo", logo).put("favorite", favorite).putOpt("tasks", tasks).putOpt("notes", notes)
        .put("own", own).putOpt("found", found).putOpt("seen", seen)

    companion object {
        fun fromJson(json: JSONObject): Project {
            fun text(key: String) = json.optString(key).ifEmpty { null }
            val list = json.optJSONArray("chats") ?: JSONArray()
            // Before 0.6 a project had one chat without a name.
            val chats = List(list.length()) { i -> list.getJSONObject(i).let { Chat(it.getString("name"), it.getString("link")) } } + listOfNotNull(text("chat")?.let { Chat("Claude chat", it) })
            return Project(chats, Blend.of(json.opt("color")) ?: Blend(SLATE), text("logo"), json.optBoolean("favorite"), text("tasks"), text("notes"),
                // Before 1.0 every logo was one you chose.
                json.optBoolean("own", text("logo") != null), text("found"), text("seen"))
        }
    }
}

/** A project as something to put on a hexagon. */
fun Repo.tile(project: Project?) = Tile.Link(short, PROJECT_LINK + name, project?.color ?: Blend(SLATE), project?.logo)

/** A Claude chat's link: on claude.ai, or one that opens the Claude app directly. */
fun chatLink(text: String): String? = claudeLink(text) ?: text.trim().takeIf { Regex("claude://\\S+").matches(it) }

/** The Projects tab: a GitHub sign-in, its repositories, and what you set for each. */
class Projects(application: Application, private val scope: CoroutineScope) {
    private val prefs = application.getSharedPreferences("projects", Context.MODE_PRIVATE)
    private val vault = TokenVault(prefs)
    private var token: String? = null
    /** Replaced in tests, so they never go online. */
    internal var connect: (token: String) -> GitHub = { GitHub(it) }

    var signedIn by mutableStateOf(false)
        private set
    /** The last list GitHub gave, kept so it shows at once and offline. */
    var repos by mutableStateOf(runCatching { readRepos(prefs.getString("repos", null)!!) }.getOrDefault(emptyList()))
        private set
    var projects by mutableStateOf(runCatching {
        val saved = JSONObject(prefs.getString("projects", null)!!)
        saved.keys().asSequence().associateWith { Project.fromJson(saved.getJSONObject(it)) }
    }.getOrDefault(emptyMap()))
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    init {
        scope.launch {
            token = withContext(Dispatchers.IO) { vault.load() }
            signedIn = token != null
        }
    }

    private fun explain(error: Throwable) = when {
        error is HttpError && error.code == 401 -> "GitHub didn't accept that token. It may have expired, so make a new one."
        error is HttpError && error.code == 403 -> "GitHub refused that for now. Try again in a few minutes."
        error is HttpError -> "GitHub answered with an error (${error.code})."
        else -> "GitHub couldn't be reached. Check the connection and try again."
    }

    private fun load(with: String, then: suspend () -> Unit = {}) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                repos = withContext(Dispatchers.IO) { connect(with).repos() }
                prefs.edit().putString("repos", writeRepos(repos)).apply()
                then()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = explain(e)
            } finally {
                busy = false
            }
        }
    }

    fun refresh() = token?.let { load(it) }

    fun signIn(with: String) = load(with.trim()) {
        token = with.trim()
        signedIn = true
        if (!withContext(Dispatchers.IO) { vault.save(with.trim()) }) problem = "This phone couldn't store the token safely, so you'll need it again next time."
    }

    fun signOut() {
        token = null
        signedIn = false
        repos = emptyList()
        details = emptyMap()
        problem = null
        vault.clear()
        prefs.edit().remove("repos").apply()
    }

    /** What GitHub last said about each repository, so that going back to one shows it at once. */
    var details by mutableStateOf(emptyMap<String, Details>())
        private set

    /** Reads everything about a repository, all parts at the same time. Returns what went wrong, or null. */
    suspend fun look(repo: String): String? {
        val with = token ?: return "Sign in to GitHub on the Projects tab to see this."
        return try {
            val hub = connect(with)
            val found = coroutineScope {
                val parts = listOf(hub::runs, hub::releases, hub::commits, hub::pulls, hub::issues).map { part -> async(Dispatchers.IO) { part(repo) } }.awaitAll()
                Details(parts[0], parts[1], parts[2], parts[3], parts[4])
            }
            details = details + (repo to found)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            explain(e)
        }
    }

    fun of(repo: String) = projects[repo] ?: Project()

    /** Whether icons are being looked for. */
    var finding by mutableStateOf(false)
        internal set

    /** Repositories whose icon should be looked for. */
    fun unseen(): List<Repo> = if (token == null) emptyList() else repos.filter { repo -> of(repo.name).let { !it.own && it.seen != repo.pushed } }

    /** Up to [most] icons in a repository, the likeliest first. For a background thread. */
    fun iconsOf(repo: String, most: Int): List<FoundIcon> = token?.let { IconFinder(connect(it), repo).find(most) } ?: throw java.io.IOException("Not signed in")

    fun repo(name: String) = repos.find { it.name == name } ?: Repo(name, "", false, "", "")

    fun set(repo: String, project: Project) {
        projects = projects + (repo to project)
        prefs.edit().putString("projects", JSONObject(projects.mapValues { it.value.toJson() }).toString()).apply()
    }
}
