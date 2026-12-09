// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** Plain HttpURLConnection: no HTTP library needed for a few JSON calls and index downloads. */
object Http {
    var userAgent = "YourStar (+https://github.com/LjLies/YourStar)"

    class Response(val code: Int, val body: String, private val headers: Map<String?, List<String>>) {
        fun header(name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

        val ok: Boolean get() = code in 200..299
    }

    /** A request whose whole answer is read as text. A body-less PUT/POST sends an empty body. */
    fun request(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 20_000,
    ): Response {
        val c = open(url, method, headers, timeoutMs)
        try {
            // A body-less PUT/POST still sends its (empty) body, with Content-Length: 0
            if (c.doOutput) c.outputStream.close()
            val code = c.responseCode
            val body = (if (code >= 400) c.errorStream else c.inputStream)?.let { decoded(c, it) }
                ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            return Response(code, body, c.headerFields)
        } finally {
            c.disconnect()
        }
    }

    /** A POST with a form or other text [body]; the answer is read whatever its status. */
    fun post(url: String, body: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 20_000): Response {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", userAgent)
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val bytes = body.toByteArray()
            c.doOutput = true
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            val text = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            return Response(code, text, c.headerFields)
        } finally {
            c.disconnect()
        }
    }

    /**
     * Opens a connection whose body the caller streams: check [HttpURLConnection.getResponseCode],
     * then read [body]. The caller disconnects.
     */
    fun open(url: String, method: String = "GET", headers: Map<String, String> = emptyMap(), timeoutMs: Int = 30_000): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", userAgent)
        // Asked for explicitly (and so decoded here) so it works the same on the JVM in tests
        c.setRequestProperty("Accept-Encoding", "gzip")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (method == "PUT" || method == "POST") {
            c.doOutput = true
            c.setFixedLengthStreamingMode(0)
        }
        return c
    }

    /** The body of a successful response, un-gzipped. */
    fun body(c: HttpURLConnection): InputStream = decoded(c, c.inputStream)

    private fun decoded(c: HttpURLConnection, s: InputStream): InputStream =
        if (c.contentEncoding.equals("gzip", ignoreCase = true)) GZIPInputStream(s) else s

    /** Thrown for an HTTP status that isn't a success. */
    class StatusException(val code: Int, message: String) : IOException(message)
}
