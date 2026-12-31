package com.workspacehub.launcher

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpError(val code: Int) : IOException("HTTP $code")
class Downloaded(val bytes: ByteArray, val address: String) {
    val text get() = String(bytes)
}

/**
 * Fetches a page or file, up to [limit] bytes. Always encrypted, since Android blocks the other
 * kind. With [headers], redirects are refused, so that a token never follows one to another site.
 */
fun httpGet(address: String, limit: Int = 3_000_000, headers: Map<String, String> = emptyMap()): Downloaded {
    val connection = URL(address.replaceFirst(Regex("^http:", RegexOption.IGNORE_CASE), "https:")).openConnection() as HttpURLConnection
    connection.connectTimeout = 8_000
    connection.readTimeout = 8_000
    connection.instanceFollowRedirects = headers.isEmpty()
    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Mobile")
    headers.forEach(connection::setRequestProperty)
    try {
        if (connection.responseCode != 200) throw HttpError(connection.responseCode)
        val out = ByteArrayOutputStream()
        connection.inputStream.use { input ->
            val buffer = ByteArray(16_384)
            while (out.size() < limit) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
        }
        return Downloaded(out.toByteArray(), connection.url.toString())
    } finally {
        connection.disconnect()
    }
}
