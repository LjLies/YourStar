// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** GitHub's device-flow answers, shaped as GitHub really sent them (tokens made up). */
@RunWith(RobolectricTestRunner::class)
class GitHubSignInTest {
    private val signIn = GitHubSignIn("Ov23liHme4z2xZlXptrD")

    @Test fun code() {
        val c = signIn.parseCode(
            JSONObject("""{"device_code":"5055126ae11aa9c799ca3b45b09de0aa6aa2875c","user_code":"241D-F483","verification_uri":"https://github.com/login/device","expires_in":899,"interval":5}"""),
        )
        assertEquals("241D-F483", c.userCode)
        assertEquals("https://github.com/login/device", c.verificationUri)
        assertEquals(899, c.expiresIn)
        assertEquals(5, c.interval)
    }

    @Test fun pending() {
        assertEquals(
            GitHubSignIn.Poll.Pending,
            signIn.parsePoll(JSONObject("""{"error":"authorization_pending","error_description":"The authorization request is still pending.","error_uri":"https://docs.github.com/developers/apps/authorizing-oauth-apps#error-codes-for-the-device-flow"}""")),
        )
        assertEquals(GitHubSignIn.Poll.SlowDown, signIn.parsePoll(JSONObject("""{"error":"slow_down","interval":10}""")))
    }

    @Test fun refused() {
        val p = signIn.parsePoll(JSONObject("""{"error":"access_denied","error_description":"The authorization request was denied."}"""))
        assertTrue(p is GitHubSignIn.Poll.Failed && p.error.startsWith("access_denied"))
    }

    @Test fun expiringToken() {
        val p = signIn.parsePoll(
            JSONObject("""{"access_token":"gho_x","expires_in":28800,"refresh_token":"ghr_y","refresh_token_expires_in":15724800,"token_type":"bearer","scope":"public_repo"}"""),
            now = 1000,
        ) as GitHubSignIn.Poll.Done
        assertEquals(GitHubSignIn.Grant("gho_x", "ghr_y", 1000 + 28800_000L, 1000 + 15724800_000L), p.grant)
    }

    @Test fun lastingToken() {
        val p = signIn.parsePoll(JSONObject("""{"access_token":"gho_x","token_type":"bearer","scope":"public_repo"}""")) as GitHubSignIn.Poll.Done
        assertNull(p.grant.refreshToken)
        assertNull(p.grant.expiresAt)
    }
}
