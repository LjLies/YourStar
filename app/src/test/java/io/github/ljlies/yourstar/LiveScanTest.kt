// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import io.github.ljlies.yourstar.data.Origin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** A whole scan, with a few apps "installed" and the real F-Droid indexes. Only with -Plive=true. */
@RunWith(RobolectricTestRunner::class)
class LiveScanTest {
    private fun install(pkg: String, label: String) {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply {
                packageName = pkg
                applicationInfo = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = label }
            },
        )
    }

    @Test fun scan() {
        assumeTrue(System.getProperty("live") == "true")
        install("org.schabi.newpipe", "NewPipe") // f-droid.org
        install("io.github.ljlies.checklater", "CheckLater") // only in LjL-Droid
        install("org.jak_linux.dns66", "DNS66") // F-Droid and jak-linux.org (index v1)
        install("com.example.closed", "Closed") // nowhere
        val vm = StarViewModel(RuntimeEnvironment.getApplication()) // never scanned: starts right away
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < 180_000) {
            shadowOf(Looper.getMainLooper()).idle()
            if (!vm.state.value.scanning) break
            Thread.sleep(200)
        }
        val apps = vm.state.value.apps.associateBy { it.pkg }
        apps.values.forEach { println("${it.pkg}: ${it.repoUrl} ${it.origin}") }
        vm.repos.value.filter { it.error != null }.forEach { println("${it.name}: ${it.error}") }
        assertEquals("https://github.com/TeamNewPipe/NewPipe", apps["org.schabi.newpipe"]!!.repoUrl)
        assertEquals(Origin(Origin.Kind.FDROID, "F-Droid"), apps["org.schabi.newpipe"]!!.origin)
        assertEquals(Origin(Origin.Kind.FDROID, "LjL-Droid"), apps["io.github.ljlies.checklater"]!!.origin)
        assertEquals(3, vm.state.value.queue.size)
        assertNull(apps["com.example.closed"]!!.repoUrl)
    }
}
