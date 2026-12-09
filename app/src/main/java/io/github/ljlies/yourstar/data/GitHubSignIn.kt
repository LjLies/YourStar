// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * Signing in to GitHub with the OAuth device flow: the app shows a code, the user approves it at
 * github.com/login/device, and GitHub hands the app a token for that user's account. Only the
 * OAuth app's client ID is needed, which is public; there's no client secret.
 *
 * The scope is public_repo: GitHub's starring endpoints need it from OAuth tokens. Fine-grained
 * permissions (fine-grained tokens, GitHub Apps) would be narrower, but GitHub only lets them star
 * repositories the token or app was given access to, which never includes other people's.
 *
 * Tokens expire after 8 hours and are renewed with the refresh token (valid 6 months without use);
 * tokens from the device flow renew without the client secret.
 */
class GitHubSignIn(private val clientId: String) {
    data class DeviceCode(val deviceCode: String, val userCode: String, val verificationUri: String, val expiresIn: Int, val interval: Int)

    /** A token, with what's needed to renew it (absent if the app's tokens don't expire). */
    data class Grant(val accessToken: String, val refreshToken: String?, val expiresAt: Long?, val refreshExpiresAt: Long?)

    /** GitHub's answer while waiting for the user. */
    sealed class Poll {
        data object Pending : Poll()
        data object SlowDown : Poll()
        data class Done(val grant: Grant) : Poll()

        /** expired_token, access_denied, …: the sign-in is over, without a token. */
        data class Failed(val error: String) : Poll()
    }

    fun requestCode(scope: String = SCOPE): DeviceCode {
        return parseCode(post("https://github.com/login/device/code", "client_id" to clientId, "scope" to scope))
    }

    internal fun parseCode(j: JSONObject): DeviceCode {
        j.optString("error").takeIf { it.isNotEmpty() }?.let { throw IOException(describe(j)) }
        return DeviceCode(j.getString("device_code"), j.getString("user_code"), j.getString("verification_uri"), j.optInt("expires_in", 900), j.optInt("interval", 5))
    }

    fun poll(code: DeviceCode): Poll {
        val j = post(
            TOKEN_URL, "client_id" to clientId, "device_code" to code.deviceCode,
            "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
        )
        return parsePoll(j)
    }

    /** GitHub's answer to a poll; separate for tests. */
    internal fun parsePoll(j: JSONObject, now: Long = System.currentTimeMillis()): Poll = when (j.optString("error")) {
        "" -> Poll.Done(grant(j, now))
        "authorization_pending" -> Poll.Pending
        "slow_down" -> Poll.SlowDown
        else -> Poll.Failed(describe(j))
    }

    /** A new token from a refresh token; throws when GitHub refuses (the user has to sign in again). */
    fun refresh(refreshToken: String): Grant {
        val j = post(TOKEN_URL, "client_id" to clientId, "grant_type" to "refresh_token", "refresh_token" to refreshToken)
        if (j.optString("error").isNotEmpty() || !j.has("access_token")) throw ForgeException(ForgeException.Kind.BAD_TOKEN, describe(j))
        return grant(j)
    }

    private fun grant(j: JSONObject, now: Long = System.currentTimeMillis()): Grant {
        return Grant(
            accessToken = j.getString("access_token"),
            refreshToken = j.optString("refresh_token").takeIf { it.isNotEmpty() },
            expiresAt = if (j.has("expires_in")) now + j.getLong("expires_in") * 1000 else null,
            refreshExpiresAt = if (j.has("refresh_token_expires_in")) now + j.getLong("refresh_token_expires_in") * 1000 else null,
        )
    }

    private fun describe(j: JSONObject) = j.optString("error") + j.optString("error_description").let { if (it.isNotEmpty()) ": $it" else "" }

    /** GitHub's OAuth endpoints take a form and, asked for JSON, answer JSON even for errors. */
    private fun post(url: String, vararg params: Pair<String, String>): JSONObject {
        val body = params.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        val r = Http.post(url, body, mapOf("Accept" to "application/json", "Content-Type" to "application/x-www-form-urlencoded"))
        return runCatching { JSONObject(r.body) }.getOrElse { throw Http.StatusException(r.code, "$url: HTTP ${r.code}") }
    }

    companion object {
        const val SCOPE = "public_repo"
        private const val TOKEN_URL = "https://github.com/login/oauth/access_token"
    }
}
