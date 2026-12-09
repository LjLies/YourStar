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

/** Device-flow answers: GitHub's shaped as it really sent them (tokens made up); GitLab's from the fields its docs list. */
@RunWith(RobolectricTestRunner::class)
class DeviceSignInTest {
    private val signIn = DeviceSignIn.gitHub("Ov23liHme4z2xZlXptrD")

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
            DeviceSignIn.Poll.Pending,
            signIn.parsePoll(JSONObject("""{"error":"authorization_pending","error_description":"The authorization request is still pending.","error_uri":"https://docs.github.com/developers/apps/authorizing-oauth-apps#error-codes-for-the-device-flow"}""")),
        )
        assertEquals(DeviceSignIn.Poll.SlowDown, signIn.parsePoll(JSONObject("""{"error":"slow_down","interval":10}""")))
    }

    @Test fun refused() {
        val p = signIn.parsePoll(JSONObject("""{"error":"access_denied","error_description":"The authorization request was denied."}"""))
        assertTrue(p is DeviceSignIn.Poll.Failed && p.error.startsWith("access_denied"))
    }

    @Test fun expiringToken() {
        val p = signIn.parsePoll(
            JSONObject("""{"access_token":"gho_x","expires_in":28800,"refresh_token":"ghr_y","refresh_token_expires_in":15724800,"token_type":"bearer","scope":"public_repo"}"""),
            now = 1000,
        ) as DeviceSignIn.Poll.Done
        assertEquals(DeviceSignIn.Grant("gho_x", "ghr_y", 1000 + 28800_000L, 1000 + 15724800_000L), p.grant)
    }

    @Test fun lastingToken() {
        val p = signIn.parsePoll(JSONObject("""{"access_token":"gho_x","token_type":"bearer","scope":"public_repo"}""")) as DeviceSignIn.Poll.Done
        assertNull(p.grant.refreshToken)
        assertNull(p.grant.expiresAt)
    }

    @Test fun gitLabCodeOpensWithTheCodeFilledIn() {
        val c = DeviceSignIn.gitLab("gitlab.com", "x").parseCode(
            JSONObject("""{"device_code":"d","user_code":"ABCD1234","verification_uri":"https://gitlab.com/oauth/device","verification_uri_complete":"https://gitlab.com/oauth/device?user_code=ABCD1234","expires_in":300,"interval":5}"""),
        )
        assertEquals("https://gitlab.com/oauth/device?user_code=ABCD1234", c.openUri)
        // GitHub sends no complete URI: the plain page opens
        assertEquals("https://github.com/login/device", signIn.parseCode(JSONObject("""{"device_code":"d","user_code":"X","verification_uri":"https://github.com/login/device"}""")).openUri)
    }

    @Test fun gitLabToken() {
        val p = DeviceSignIn.gitLab("gitlab.com", "x").parsePoll(
            JSONObject("""{"access_token":"a","token_type":"Bearer","expires_in":7200,"refresh_token":"r","scope":"api","created_at":1}"""), now = 0,
        ) as DeviceSignIn.Poll.Done
        assertEquals(DeviceSignIn.Grant("a", "r", 7200_000L, null), p.grant)
    }
}
