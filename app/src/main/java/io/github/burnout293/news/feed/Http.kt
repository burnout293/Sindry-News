package io.github.burnout293.news.feed

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Plain requests, always encrypted. */
object Http {
    class Refused(val code: Int, val body: String = "") : IOException("HTTP $code")

    /** Says what the app is and nothing about its user. Never the name of a browser: sites refuse those who pretend. */
    const val AGENT = "SindryNews/1.0 (Android)"
    private const val MAX_BYTES = 6 * 1024 * 1024

    class Answer(val bytes: ByteArray, val type: String, val address: String)

    fun get(address: String, headers: Map<String, String> = emptyMap(), accept: String = "*/*", limit: Int = MAX_BYTES): Answer {
        var url = secure(address)
        repeat(6) {
            val connection = open(url, headers + ("Accept" to accept))
            try {
                val code = connection.responseCode
                // Java does not follow a redirection from http to https by itself, nor the newer codes.
                if (code in 300..399) {
                    val next = connection.getHeaderField("Location") ?: throw Refused(code)
                    url = secure(URL(URL(url), next).toString())
                    return@repeat
                }
                if (code != 200) throw Refused(code, connection.errorStream?.use { read(it, 20_000) }?.decodeToString().orEmpty())
                return Answer(connection.inputStream.use { read(it, limit) }, connection.contentType.orEmpty(), url)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirections")
    }

    fun post(address: String, headers: Map<String, String>, body: String, timeout: Int): String {
        val connection = open(secure(address), headers + ("Content-Type" to "application/json"))
        try {
            connection.requestMethod = "POST"
            connection.readTimeout = timeout
            connection.doOutput = true
            connection.outputStream.use { it.write(body.encodeToByteArray()) }
            if (connection.responseCode !in 200..299) {
                throw Refused(connection.responseCode, connection.errorStream?.use { read(it, 20_000) }?.decodeToString().orEmpty())
            }
            return connection.inputStream.use { read(it, MAX_BYTES) }.decodeToString()
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8_000
        readTimeout = 12_000
        instanceFollowRedirects = false
        setRequestProperty("User-Agent", AGENT)
        headers.forEach(::setRequestProperty)
    }

    private fun secure(address: String): String {
        val url = if (address.startsWith("http://", ignoreCase = true)) "https://" + address.substring(7) else address
        if (!url.startsWith("https://", ignoreCase = true)) throw IOException("Not a web address")
        return url
    }

    private fun read(stream: InputStream, limit: Int): ByteArray {
        val all = ByteArrayOutputStream()
        val part = ByteArray(16 * 1024)
        while (true) {
            val count = stream.read(part)
            if (count < 0) return all.toByteArray()
            all.write(part, 0, count)
            if (all.size() > limit) throw IOException("Too large")
        }
    }
}
