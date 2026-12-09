// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import android.util.Base64

/**
 * Signing in through the browser, for sites without the device flow (Forgejo/Gitea: Codeberg).
 * The OAuth application is public (not confidential) and proves itself with PKCE, so there's no
 * client secret. The site sends the browser back to http://127.0.0.1:PORT/, which the app listens
 * on for that moment: the address never leaves the phone (RFC 8252), so the browser must be the
 * phone's own.
 *
 * Forgejo's OAuth tokens have no scopes: they can do anything the account can. That's why a token
 * with only the needed permissions stays the main way, and this the alternative.
 */
class LoopbackSignIn(
    private val clientId: String,
    private val authorizeUrl: String,
    private val tokenUrl: String,
) : TokenRenewer {
    /** A sign-in under way: [url] is the page to open in the browser. */
    class Pending internal constructor(
        val url: String,
        internal val server: ServerSocket,
        internal val redirectUri: String,
        internal val verifier: String,
        internal val state: String,
    )

    fun start(): Pending {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val redirect = "http://127.0.0.1:${server.localPort}/"
        val verifier = random(48)
        val challenge = b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val state = random(16)
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val url = "$authorizeUrl?client_id=${enc(clientId)}&redirect_uri=${enc(redirect)}&response_type=code" +
            "&code_challenge_method=S256&code_challenge=$challenge&state=$state"
        return Pending(url, server, redirect, verifier, state)
    }

    /**
     * Waits for the browser to come back (blocking; [stillWanted] says when to give up) and returns
     * the code; [exchange] then trades it for a token. [donePage] is the text the browser shows.
     * They're separate because the browser comes back while the app is still in the background,
     * where Android may not let it reach the network yet.
     */
    fun await(p: Pending, donePage: String, backButton: String, stillWanted: () -> Boolean): String {
        p.server.use { server ->
            server.soTimeout = 1000
            while (true) {
                if (!stillWanted()) throw IOException("cancelled")
                val socket = try {
                    server.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val params = socket.use { s ->
                    val line = s.getInputStream().bufferedReader().readLine().orEmpty()
                    // GET /?code=…&state=… HTTP/1.1
                    val query = line.split(' ').getOrNull(1)?.substringAfter('?', "").orEmpty()
                    val params = query.split('&').filter { '=' in it }
                        .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
                    // The site only accepts http(s) redirects, so the way back to the app is a
                    // link on this page: tapped, Android hands it to the app (and closes a Custom
                    // Tab); tried at once too, which browsers may block without a tap
                    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;")
                    val html = "<!DOCTYPE html><meta charset=utf-8><meta name=viewport content=\"width=device-width\">" +
                        "<body style=\"font:1.2em sans-serif;margin:2em;text-align:center\"><p>${esc(donePage)}</p>" +
                        "<p><a href=\"$BACK\" style=\"display:inline-block;padding:.8em 1.6em;border-radius:2em;" +
                        "background:#2B6597;color:#fff;text-decoration:none\">${esc(backButton)}</a></p>" +
                        "<script>setTimeout(function(){location.href='$BACK'},400)</script></body>"
                    val body = html.toByteArray()
                    s.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body)
                        flush()
                    }
                    params
                }
                // Anything else the browser asks for (a favicon…) is answered and ignored
                if ("code" !in params && "error" !in params) continue
                if (params["state"] != p.state) throw IOException("state mismatch")
                params["error"]?.let { throw IOException(it + (params["error_description"]?.let { d -> ": $d" } ?: "")) }
                return params.getValue("code")
            }
        }
    }

    /**
     * Trades the code from [await] for a token. IOException: the site couldn't be reached (try
     * again); [ForgeException]: it refused the code.
     */
    fun exchange(p: Pending, code: String): DeviceSignIn.Grant {
        val j = OAuth.post(
            tokenUrl, "client_id" to clientId, "code" to code, "grant_type" to "authorization_code",
            "redirect_uri" to p.redirectUri, "code_verifier" to p.verifier,
        )
        if (j.optString("error").isNotEmpty() || !j.has("access_token")) throw ForgeException(ForgeException.Kind.BAD_TOKEN, OAuth.describe(j))
        return OAuth.grant(j)
    }

    override fun refresh(refreshToken: String): DeviceSignIn.Grant = OAuth.refresh(tokenUrl, clientId, refreshToken)

    private fun random(bytes: Int) = b64url(ByteArray(bytes).also { SecureRandom().nextBytes(it) })
    private fun b64url(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    companion object {
        /** Opens the app again (MainActivity's intent filter). */
        const val BACK = "yourstar://signed-in"

        fun forgejo(host: String, clientId: String) =
            LoopbackSignIn(clientId, "https://$host/login/oauth/authorize", "https://$host/login/oauth/access_token")
    }
}
