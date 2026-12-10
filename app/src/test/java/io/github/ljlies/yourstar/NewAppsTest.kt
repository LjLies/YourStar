// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar

import android.app.NotificationManager
import io.github.ljlies.yourstar.data.AppRecord
import io.github.ljlies.yourstar.data.DonationLink
import io.github.ljlies.yourstar.data.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class NewAppsTest {
    private val day = StarModel.DAY
    private val since = 1_000 * day
    private val now = since + 100 * day
    private val app = AppRecord("a.b", "AB", repoUrl = "https://github.com/a/b", installedAt = now - 8 * day)

    private fun due(a: AppRecord, days: Int = 7) = NewApps.isDue(a, days, since, now, "self")

    @Test fun whoIsAskedAbout() {
        assertTrue(due(app))
        assertFalse("too recent", due(app, days = 14))
        assertFalse("never", due(app, days = 0))
        assertFalse("there before YourStar looked", due(app.copy(installedAt = since - day)))
        assertFalse("no repository known yet", due(app.copy(repoUrl = null)))
        assertTrue("known later: asked then", due(app.copy(installedAt = now - 60 * day)))
        assertFalse("starred already", due(app.copy(starredByMe = true)))
        assertFalse("skipped", due(app.copy(status = Status.SKIPPED)))
        assertFalse("asked already", due(app.copy(promptedAt = now - day)))
        assertFalse("swiped away", due(app.copy(noPrompt = true)))
        assertFalse("later, not yet", due(app.copy(promptedAt = now - day, promptAgainAt = now + day)))
        assertTrue("later, now", due(app.copy(promptedAt = now - 4 * day, promptAgainAt = now - 1)))
        assertFalse("YourStar itself", due(app.copy(pkg = "self")))
        assertFalse("uninstalled", due(app.copy(installed = false)))
    }

    @Test fun longDescriptionsShortened() {
        val inure = "An elegant and beautiful premium Android app manager with Root and Shizuku support, a built-in terminal, analytics, virustotal, debloat, stats and various other features"
        val short = NewApps.shorten(inure)
        assertTrue(short, short.length <= 131 && short.endsWith("…") && inure.startsWith(short.dropLast(1)))
        assertEquals("Short one.", NewApps.shorten("Short one."))
    }

    @Test fun theNotification() {
        val ctx = RuntimeEnvironment.getApplication()
        val a = app.copy(description = "A thing.", stars = 1891, origin = io.github.ljlies.yourstar.data.Origin(io.github.ljlies.yourstar.data.Origin.Kind.FDROID, "F-Droid"), fdroidDonations = listOf(DonationLink("Liberapay", "https://liberapay.com/x")))
        NewApps.notify(ctx, a, UiState(apps = listOf(a), tokenHosts = setOf("github.com")))
        val n = shadowOf(ctx.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertEquals(listOf("Star", "Donate", "Later"), n.actions.map { it.title.toString() })
        assertTrue(n.deleteIntent != null)
        val big = n.extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT).toString()
        assertTrue(big, big.startsWith("A thing.\n★ 1.9k · F-Droid\nInstalled on "))
        // A tap opens YourStar on this app's card
        val tap = shadowOf(n.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, tap.component?.className)
        assertEquals("a.b", tap.getStringExtra(NewApps.EXTRA_PKG))
        assertFalse(tap.getBooleanExtra(NewApps.EXTRA_DONATE, true))
        assertEquals("A thing.", n.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString())
        // Without donations, no Donate button
        NewApps.notify(ctx, app.copy(pkg = "c.d"), UiState(apps = listOf(app), tokenHosts = setOf("github.com")))
        val m = shadowOf(ctx.getSystemService(NotificationManager::class.java)).allNotifications.first { it.actions.size == 2 }
        assertEquals(listOf("Star", "Later"), m.actions.map { it.title.toString() })
    }
}
