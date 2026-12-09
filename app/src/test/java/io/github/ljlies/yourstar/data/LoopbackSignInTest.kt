// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.net.Socket
import kotlin.concurrent.thread

/** The browser sign-in's own part, without the network: the address it opens, and what it makes of the browser's return. */
@RunWith(RobolectricTestRunner::class)
class LoopbackSignInTest {
    private val signIn = LoopbackSignIn.forgejo("codeberg.org", "6854d51f-294f-4ace-8fc0-0f34b5de317e")

    /** The browser coming back to the app with [query]; returns what the app answered. */
    private fun browserReturns(port: Int, query: String): String = Socket("127.0.0.1", port).use { s ->
        s.getOutputStream().write("GET /?$query HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
        s.getInputStream().bufferedReader().readText()
    }

    @Test fun address() {
        val p = signIn.start()
        p.server.close()
        assertTrue(p.url.startsWith("https://codeberg.org/login/oauth/authorize?client_id=6854d51f-294f-4ace-8fc0-0f34b5de317e&redirect_uri=http%3A%2F%2F127.0.0.1%3A"))
        assertTrue(p.url.contains("&response_type=code&code_challenge_method=S256&code_challenge="))
        assertTrue(p.url.contains("&state=" + p.state))
    }

    @Test fun refusedInTheBrowser() {
        val p = signIn.start()
        var page = ""
        val browser = thread {
            browserReturns(p.server.localPort, "favicon=1") // something else first: ignored
            page = browserReturns(p.server.localPort, "error=access_denied&state=${p.state}")
        }
        try {
            signIn.await(p, "Done <here>", "Back") { true }
            fail()
        } catch (e: IOException) {
            assertEquals("access_denied", e.message)
        }
        browser.join()
        assertTrue(page.startsWith("HTTP/1.1 200 OK"))
        assertTrue(page.contains("Done &lt;here>"))
        assertTrue(page.contains("href=\"yourstar://signed-in\""))
    }

    @Test fun someoneElsesState() {
        val p = signIn.start()
        val browser = thread { browserReturns(p.server.localPort, "code=x&state=forged") }
        try {
            signIn.await(p, "", "") { true }
            fail()
        } catch (e: IOException) {
            assertEquals("state mismatch", e.message)
        }
        browser.join()
    }

    @Test fun cancelled() {
        val p = signIn.start()
        var asked = 0
        try {
            signIn.await(p, "", "") { ++asked < 2 }
            fail()
        } catch (e: IOException) {
            assertEquals("cancelled", e.message)
        }
    }
}
