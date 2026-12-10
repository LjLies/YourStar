// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import io.github.ljlies.yourstar.data.Http
import io.github.ljlies.yourstar.ui.AppRoot
import io.github.ljlies.yourstar.ui.YourStarTheme

class MainActivity : AppCompatActivity() {
    private val vm by lazy { StarModel.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Http.userAgent = "YourStar/${BuildConfig.VERSION_NAME} (+${BuildConfig.SOURCE_URL})"
        vm.scanIfStale()
        NewApps.schedule(this, vm.settings.newAppDays)
        handle(intent)
        setContent {
            YourStarTheme {
                AppRoot(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** From a notification: an app to show. */
    private fun handle(intent: Intent?) {
        val pkg = intent?.getStringExtra(NewApps.EXTRA_PKG) ?: return
        vm.show(pkg, intent.getBooleanExtra(NewApps.EXTRA_DONATE, false))
        intent.removeExtra(NewApps.EXTRA_PKG)
    }

    override fun onResume() {
        super.onResume()
        vm.setForeground(true)
    }

    override fun onPause() {
        super.onPause()
        vm.setForeground(false)
    }
}
