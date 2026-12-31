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

/** How a repository's builds stand. Each part is null when there is none, or it couldn't be read. */
data class Builds(val latest: String?, val latestPage: String?, val release: String?, val download: String?)

fun readBuilds(runs: String?, release: String?): Builds {
    val run = runs?.let { JSONObject(it).optJSONArray("workflow_runs")?.optJSONObject(0) }
    val state = run?.let {
        when (if (it.isNull("conclusion")) it.optString("status") else it.optString("conclusion")) {
            "success" -> "passed"
            "failure", "timed_out", "startup_failure" -> "failed"
            "cancelled", "skipped" -> "was stopped"
            "in_progress" -> "is running"
            "queued", "waiting", "pending", "requested" -> "is waiting to start"
            else -> "needs a look"
        }
    }
    val made = release?.let(::JSONObject)
    val files = made?.optJSONArray("assets")
    val apk = files?.let { list -> (0 until list.length()).map(list::getJSONObject).find { it.getString("name").endsWith(".apk", ignoreCase = true) } }
    return Builds(state?.let { "${run.optString("name", "Build")} $it" }, run?.optString("html_url"), made?.optString("tag_name"), apk?.optString("browser_download_url"))
}

/** Reads GitHub with a personal access token. The token is only ever sent to api.github.com. */
class GitHub(private val get: (path: String) -> String) {
    constructor(token: String) : this({ path: String ->
        httpGet(
            "https://api.github.com/$path",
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

    fun builds(repo: String): Builds {
        fun orNull(path: String) = try { get(path) } catch (e: HttpError) { if (e.code == 401) throw e else null }
        return readBuilds(orNull("repos/$repo/actions/runs?per_page=1"), orNull("repos/$repo/releases/latest"))
    }

    companion object {
        /** GitHub's form for a new token, already filled in to only read. */
        const val NEW_TOKEN = "https://github.com/settings/personal-access-tokens/new?name=WorkspaceHub&description=Lets+the+WorkspaceHub+launcher+show+your+repositories&contents=read&actions=read"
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
