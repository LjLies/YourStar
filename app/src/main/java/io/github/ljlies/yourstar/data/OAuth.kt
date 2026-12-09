// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import org.json.JSONObject
import java.net.URLEncoder

/** Renews an expiring sign-in token with its refresh token (throws [ForgeException] when refused). */
interface TokenRenewer {
    fun refresh(refreshToken: String): DeviceSignIn.Grant
}

/** What both kinds of sign-in share: the token endpoint's form requests and JSON answers. */
object OAuth {
    /** Token endpoints take a form and, asked for JSON, answer JSON even for errors. */
    fun post(url: String, vararg params: Pair<String, String>): JSONObject {
        val body = params.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        val r = Http.post(url, body, mapOf("Accept" to "application/json", "Content-Type" to "application/x-www-form-urlencoded"))
        return runCatching { JSONObject(r.body) }.getOrElse { throw Http.StatusException(r.code, "$url: HTTP ${r.code}") }
    }

    fun grant(j: JSONObject, now: Long = System.currentTimeMillis()) = DeviceSignIn.Grant(
        accessToken = j.getString("access_token"),
        refreshToken = j.optString("refresh_token").takeIf { it.isNotEmpty() },
        expiresAt = if (j.has("expires_in")) now + j.getLong("expires_in") * 1000 else null,
        refreshExpiresAt = if (j.has("refresh_token_expires_in")) now + j.getLong("refresh_token_expires_in") * 1000 else null,
    )

    fun describe(j: JSONObject) = j.optString("error") + j.optString("error_description").let { if (it.isNotEmpty()) ": $it" else "" }

    /** A new token from a refresh token, with only the client ID (no secret). */
    fun refresh(tokenUrl: String, clientId: String, refreshToken: String): DeviceSignIn.Grant {
        val j = post(tokenUrl, "client_id" to clientId, "grant_type" to "refresh_token", "refresh_token" to refreshToken)
        if (j.optString("error").isNotEmpty() || !j.has("access_token")) throw ForgeException(ForgeException.Kind.BAD_TOKEN, describe(j))
        return grant(j)
    }
}
