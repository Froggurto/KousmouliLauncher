package com.workspacehub.launcher

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** What you set for one repository: its logo and the Claude chat that works on it. */
data class Project(val chat: String? = null, val color: Int = SLATE, val logo: String? = null) {
    fun toJson(): JSONObject = JSONObject().putOpt("chat", chat).put("color", color).putOpt("logo", logo)

    companion object {
        fun fromJson(json: JSONObject) = Project(json.optString("chat").ifEmpty { null }, json.optInt("color", SLATE), json.optString("logo").ifEmpty { null })
    }
}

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
        problem = null
        vault.clear()
        prefs.edit().remove("repos").apply()
    }

    suspend fun builds(repo: String): Result<Builds> = runCatching {
        val with = token ?: error("Signed out")
        withContext(Dispatchers.IO) { connect(with).builds(repo) }
    }

    fun explainBuilds(error: Throwable) = explain(error)

    fun set(repo: String, project: Project) {
        projects = projects + (repo to project)
        prefs.edit().putString("projects", JSONObject(projects.mapValues { it.value.toJson() }).toString()).apply()
    }
}
