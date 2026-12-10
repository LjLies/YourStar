// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import io.github.ljlies.yourstar.data.AppRecord
import io.github.ljlies.yourstar.data.Origin
import io.github.ljlies.yourstar.data.Status
import io.github.ljlies.yourstar.ui.AboutScreen
import io.github.ljlies.yourstar.ui.AccountsScreen
import io.github.ljlies.yourstar.ui.AppActions
import io.github.ljlies.yourstar.ui.AppFilter
import io.github.ljlies.yourstar.ui.MainScreen
import io.github.ljlies.yourstar.ui.ReposScreen
import io.github.ljlies.yourstar.ui.SettingsScreen
import io.github.ljlies.yourstar.ui.StarrySky
import io.github.ljlies.yourstar.ui.YourStarTheme
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import java.io.File

/** Renders the screens to PNGs for a look; only when -Pscreenshots=DIR is given. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fdroid = Origin(Origin.Kind.FDROID, "F-Droid")
    private val apps = listOf(
        AppRecord(
            "org.schabi.newpipe", "NewPipe", repoUrl = "https://github.com/TeamNewPipe/NewPipe", origin = fdroid,
            description = "A libre lightweight streaming front-end for Android.", stars = 36412,
            fdroidDonations = listOf(io.github.ljlies.yourstar.data.DonationLink("Liberapay", "https://liberapay.com/TeamNewPipe")), donatedAt = 1,
        ),
        AppRecord(
            "com.fsck.k9", "K-9 Mail", repoUrl = "https://github.com/thunderbird/thunderbird-android", origin = fdroid,
            description = "Thunderbird for Android – Open Source Email App for Android (fka K-9 Mail)", stars = 12873, starredByMe = true,
            status = Status.STARRED,
        ),
        AppRecord(
            "org.fdroid.fdroid", "F-Droid", repoUrl = "https://gitlab.com/fdroid/fdroidclient", origin = fdroid,
            description = "Android client application.", stars = 1891,
        ),
        AppRecord(
            "org.breezyweather", "Breezy Weather", repoUrl = "https://github.com/breezy-weather/breezy-weather",
            origin = Origin(Origin.Kind.FDROID, "IzzyOnDroid"), description = "A feature-rich, free and open source Material 3 Expressive weather app", stars = 7905,
        ),
        AppRecord("io.github.ljlies.earthping", "EarthPing", repoUrl = "https://github.com/LjLies/EarthPing", origin = Origin(Origin.Kind.GUESS), stars = 12),
        AppRecord(
            "org.woheller69.gpscockpit", "GPS Cockpit", repoUrl = "https://codeberg.org/woheller69/gpscockpit",
            origin = Origin(Origin.Kind.OBTAINIUM), description = "Simple GPS cockpit app", stars = 41,
        ),
        AppRecord("de.example.sourcehut", "Tiny Tool", repoUrl = "https://git.sr.ht/~someone/tinytool", origin = fdroid),
        AppRecord("org.example.starred", "Aves", repoUrl = "https://github.com/deckerst/aves", origin = fdroid, status = Status.STARRED, starredByMe = true, stars = 4519),
        AppRecord("org.example.skipped", "Old Thing", repoUrl = "https://github.com/x/old", origin = fdroid, status = Status.SKIPPED, archived = true),
        AppRecord("com.example.closed", "Some App", installer = "org.fdroid.fdroid"),
    )
    private val state = UiState(apps = apps, lastScan = 1, tokenHosts = setOf("github.com", "gitlab.com", "codeberg.org"))

    private fun shoot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        val dir = System.getProperty("screenshots")
        assumeTrue(dir != null)
        compose.mainClock.autoAdvance = false
        compose.setContent { YourStarTheme(dark = dark) { StarrySky { content() } } }
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir!!).mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun main(state: UiState, name: String, dark: Boolean = false, filter: AppFilter = AppFilter.QUEUE) =
        shoot(name, dark) { MainScreen(state, AppActions(), filter, androidx.compose.foundation.lazy.LazyListState(), {}, {}, {}, {}, {}, {}) }

    private fun queue(state: UiState, name: String, dark: Boolean = false) = main(state, name, dark)

    @Test fun queue() = queue(state, "1_queue")

    @Test fun queueDark() = queue(state, "2_queue_dark", dark = true)

    // Enough GitHub apps in the queue for the token card
    @Test fun noToken() = queue(
        state.copy(
            tokenHosts = emptySet(), busy = setOf("org.fdroid.fdroid"),
            apps = apps + listOf("a", "b", "c").map { AppRecord("x.$it", "Zz $it", repoUrl = "https://github.com/x/$it") },
        ),
        "3_queue_no_token",
    )

    /** Starred while in the queue: it stays, faded, until the filter changes. */
    @Test fun justStarred() {
        val dir = System.getProperty("screenshots")
        assumeTrue(dir != null)
        val current = androidx.compose.runtime.mutableStateOf(state)
        compose.mainClock.autoAdvance = false
        compose.setContent { YourStarTheme { StarrySky { MainScreen(current.value, AppActions(), AppFilter.QUEUE, androidx.compose.foundation.lazy.LazyListState(), {}, {}, {}, {}, {}, {}) } } }
        compose.mainClock.advanceTimeBy(500)
        current.value = state.copy(apps = apps.map { if (it.pkg == "org.schabi.newpipe") it.copy(status = Status.STARRED, starredByMe = true, stars = 36413) else it })
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir!!, "13_just_starred.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Ways to donate found after the card is shown: frames of the button coming in. */
    @Test fun donateArrives() {
        val dir = System.getProperty("screenshots")
        assumeTrue(dir != null)
        val plain = apps.first { it.pkg == "org.fdroid.fdroid" }
        val current = androidx.compose.runtime.mutableStateOf(plain)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            YourStarTheme { StarrySky { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(12.dp)) { io.github.ljlies.yourstar.ui.AppCard(current.value, state, AppActions()) } } }
        }
        compose.mainClock.advanceTimeBy(500)
        current.value = plain.copy(repoDonations = listOf(io.github.ljlies.yourstar.data.DonationLink("Example", "https://example.org/donate")))
        var t = 0L
        for (at in listOf(0L, 16L, 150L, 300L, 500L, 900L)) {
            compose.mainClock.advanceTimeBy(at - t); t = at
            val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
            File(dir!!, "20_donate_arrives_$at.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun scanning() = queue(UiState(scanning = true, progress = "Reading F-Droid repositories (12 of 29)…"), "4_scanning")

    @Test fun welcome() = queue(UiState(), "5_welcome", dark = true)

    @Test fun allDone() = queue(state.copy(apps = apps.map { it.copy(status = Status.STARRED) }), "6_all_done")

    @Test fun starred() = main(state, "7_starred", filter = AppFilter.STARRED)

    @Test fun donateFilter() = main(
        state.copy(apps = apps.map {
            if (it.pkg in setOf("org.fdroid.fdroid", "org.breezyweather", "com.fsck.k9"))
                it.copy(fdroidDonations = listOf(io.github.ljlies.yourstar.data.DonationLink("Example", "https://example.org/donate")))
            else it
        }, donationSearch = io.github.ljlies.yourstar.DonationSearch(37, 142)),
        "19_donate_filter", filter = AppFilter.DONATE,
    )

    @Test fun noRepo() = main(state, "8_no_repo", dark = true, filter = AppFilter.NO_REPO)

    private fun vm(): StarViewModel {
        Settings(RuntimeEnvironment.getApplication()).lastScan = 1
        return StarViewModel(RuntimeEnvironment.getApplication())
    }

    @Test fun settings() = shoot("9_settings") { SettingsScreen(vm(), {}, {}, {}, {}) }

    @Test fun accounts() = shoot("10_accounts", dark = true) { AccountsScreen(vm()) {} }

    @Test fun repos() = shoot("11_repos") { ReposScreen(vm()) {} }

    @Test fun about() = shoot("12_about", dark = true) { AboutScreen(onBack = {}) }

    /** The launcher icon as a 512 px PNG, for the store listing (fastlane's icon.png). */
    @Test fun icon() {
        val dir = System.getProperty("screenshots")
        assumeTrue(dir != null)
        val size = 512
        val full = size * 108 / 72 // an adaptive icon is 108 dp, of which the middle 72 dp show
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(-(full - size) / 2f, -(full - size) / 2f)
        for (id in listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) {
            ContextCompat.getDrawable(RuntimeEnvironment.getApplication(), id)!!.apply { setBounds(0, 0, full, full); draw(canvas) }
        }
        File(dir!!).mkdirs()
        File(dir, "icon.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun donate() = shoot("15_donate") {
        io.github.ljlies.yourstar.ui.DonateSheet(
            apps.first().copy(
                fdroidDonations = listOf(
                    io.github.ljlies.yourstar.data.DonationLink("Liberapay", "https://liberapay.com/TeamNewPipe"),
                    io.github.ljlies.yourstar.data.DonationLink("newpipe.net", "https://newpipe.net/donate/"),
                    io.github.ljlies.yourstar.data.DonationLink("Bitcoin", "bitcoin:12SL5VgtjozKTXMgpX7w4MjKvvcFAHbTks"),
                ),
            ),
        ) {}
    }

    /** YourStar's own entry in its details sheet: what the store listing shows. */
    @Test fun details() {
        val self = AppRecord(
            "io.github.ljlies.yourstar", "YourStar", repoUrl = "https://github.com/LjLies/YourStar",
            origin = Origin(Origin.Kind.BUILT_IN), status = Status.STARRED, starredByMe = true,
            description = "Star the repositories of the open-source apps on your phone",
        )
        shoot("16_details") {
            MainScreen(state.copy(apps = apps + self), AppActions(), AppFilter.STARRED, androidx.compose.foundation.lazy.LazyListState(), {}, {}, {}, {}, {}, {})
            io.github.ljlies.yourstar.ui.AppDetailsSheet(self, state.copy(apps = apps + self), AppActions()) {}
        }
    }

    /** Right to left: the layout mirrors. */
    @Test @Config(qualifiers = "ar-w411dp-h891dp-xhdpi")
    fun arabic() = queue(state, "17_arabic", dark = true)

    @Test @Config(qualifiers = "ja-w411dp-h891dp-xhdpi")
    fun japanese() = queue(state, "18_japanese")
}
