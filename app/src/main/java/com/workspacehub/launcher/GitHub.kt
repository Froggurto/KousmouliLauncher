package com.workspacehub.launcher

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Repo(val name: String, val about: String, val private: Boolean, val language: String, val pushed: String) {
    val short get() = name.substringAfter('/')
    val page get() = "https://github.com/$name"
}

fun readRepos(json: String): List<Repo> = JSONArray(json).let { list ->
    List(list.length()) { i ->
        val repo = list.getJSONObject(i)
        // GitHub sends null for a missing description, which would otherwise read as the word "null".
        fun text(key: String) = if (repo.isNull(key)) "" else repo.optString(key)
        Repo(repo.getString("full_name"), text("description"), repo.optBoolean("private"), text("language"), text("pushed_at"))
    }
}

fun writeRepos(repos: List<Repo>): String = JSONArray(repos.map {
    JSONObject().put("full_name", it.name).put("description", it.about).put("private", it.private).put("language", it.language).put("pushed_at", it.pushed)
}).toString()

/** One line about a repository. [download] is an Android app file. */
data class Entry(val title: String, val about: String, val time: String, val page: String, val download: String? = null)

/** The newest things in a repository. A part is null when the token isn't allowed to see it. */
data class Details(val builds: List<Entry>?, val releases: List<Entry>?, val commits: List<Entry>?, val pulls: List<Entry>?, val issues: List<Entry>?)

private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key)
private fun JSONArray.objects() = List(length(), ::getJSONObject)

fun readRuns(json: String): List<Entry> = JSONObject(json).getJSONArray("workflow_runs").objects().map { run ->
    val state = when (run.text("conclusion").ifEmpty { run.text("status") }) {
        "success" -> "passed"
        "failure", "timed_out", "startup_failure" -> "failed"
        "cancelled", "skipped" -> "was stopped"
        "in_progress" -> "is running"
        "queued", "waiting", "pending", "requested" -> "is waiting to start"
        else -> "needs a look"
    }
    Entry("${run.text("name").ifEmpty { "Build" }} $state", run.text("head_branch"), run.text("created_at"), run.text("html_url"))
}

fun readReleases(json: String): List<Entry> = JSONArray(json).objects().map { made ->
    val apk = made.optJSONArray("assets")?.objects()?.filter { it.text("name").endsWith(".apk", ignoreCase = true) }
        // Special editions have something added to the name of the usual one.
        ?.minByOrNull { it.text("name").length }
    val kind = if (made.optBoolean("draft")) "Draft" else if (made.optBoolean("prerelease")) "Test version" else ""
    Entry(made.text("name").ifEmpty { made.text("tag_name") }, kind, made.text("published_at").ifEmpty { made.text("created_at") }, made.text("html_url"), apk?.text("browser_download_url"))
}

fun readCommits(json: String): List<Entry> = JSONArray(json).objects().map { made ->
    val commit = made.getJSONObject("commit")
    val author = commit.optJSONObject("author")
    Entry(commit.text("message").lineSequence().first(), author?.text("name").orEmpty(), author?.text("date").orEmpty(), made.text("html_url"))
}

/** Issues or pull requests. GitHub lists pull requests among the issues too, so those are left out there. */
fun readIssues(json: String, pulls: Boolean): List<Entry> = JSONArray(json).objects().filter { pulls || !it.has("pull_request") }.map { issue ->
    Entry("#${issue.optInt("number")} ${issue.text("title")}", issue.optJSONObject("user")?.text("login").orEmpty() + if (issue.optBoolean("draft")) ", draft" else "", issue.text("created_at"), issue.text("html_url"))
}

/** A file in a repository. [id] is another one whenever its content is. */
data class RepoFile(val path: String, val id: String, val size: Int)

fun readFiles(json: String): List<RepoFile> = JSONObject(json).getJSONArray("tree").objects().filter { it.text("type") == "blob" }.map { RepoFile(it.getString("path"), it.getString("sha"), it.optInt("size")) }

/** Reads GitHub with a personal access token. The token is only ever sent to api.github.com. */
class GitHub(private val get: (path: String) -> String) {
    constructor(token: String) : this({ path: String ->
        httpGet(
            "https://api.github.com/$path", 12_000_000,
            headers = mapOf("Authorization" to "Bearer $token", "Accept" to "application/vnd.github+json", "X-GitHub-Api-Version" to "2022-11-28"),
        ).text
    })

    /** Most recently changed first, up to 300. */
    fun repos(): List<Repo> = buildList {
        for (page in 1..3) {
            val found = readRepos(get("user/repos?sort=pushed&per_page=100&page=$page"))
            addAll(found)
            if (found.size < 100) break
        }
    }

    /** Null when the token may not see this part. An empty repository, or one with issues turned off, has nothing in it. */
    private fun part(path: String, read: (String) -> List<Entry>): List<Entry>? = try {
        read(get(path))
    } catch (e: HttpError) {
        when (e.code) { 403, 404 -> null; 409, 410 -> emptyList(); else -> throw e }
    }

    fun runs(repo: String) = part("repos/$repo/actions/runs?per_page=5", ::readRuns)
    fun releases(repo: String) = part("repos/$repo/releases?per_page=20", ::readReleases)
    fun commits(repo: String) = part("repos/$repo/commits?per_page=15", ::readCommits)
    fun pulls(repo: String) = part("repos/$repo/pulls?state=open&per_page=30") { readIssues(it, true) }
    fun issues(repo: String) = part("repos/$repo/issues?state=open&per_page=50") { readIssues(it, false) }

    /** Every file in a repository, or none for an empty one or one the token may not read. */
    fun files(repo: String): List<RepoFile> = try { readFiles(get("repos/$repo/git/trees/HEAD?recursive=1")) } catch (e: HttpError) { if (e.code == 404 || e.code == 409) emptyList() else throw e }

    fun file(repo: String, file: RepoFile): ByteArray = Base64.decode(JSONObject(get("repos/$repo/git/blobs/${file.id}")).getString("content"), Base64.DEFAULT)

    companion object {
        /** GitHub's form for a new token, already filled in to only read. */
        const val NEW_TOKEN = "https://github.com/settings/personal-access-tokens/new?name=Kousmouli&description=Lets+the+Kousmouli+launcher+show+your+repositories&contents=read&actions=read&issues=read&pull_requests=read"
        /** Where a token you already have can be allowed to see more. */
        const val MY_TOKENS = "https://github.com/settings/personal-access-tokens"
    }
}

/** Keeps the token scrambled with a key that never leaves the phone's secure hardware. */
class TokenVault(private val prefs: SharedPreferences) {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(NAME, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
        }.generateKey()
    }

    /** Returns false if this phone can't store it safely; it is then not stored at all. */
    fun save(token: String): Boolean = runCatching {
        val cipher = Cipher.getInstance(WAY).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(token.toByteArray())
        prefs.edit().putString(NAME, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }.isSuccess

    fun load(): String? = runCatching {
        val sealed = Base64.decode(prefs.getString(NAME, null)!!, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(WAY).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12)) }
        String(cipher.doFinal(sealed, 12, sealed.size - 12))
    }.getOrNull()

    fun clear() = prefs.edit().remove(NAME).apply()

    private companion object {
        const val NAME = "github"
        const val WAY = "AES/GCM/NoPadding"
    }
}
