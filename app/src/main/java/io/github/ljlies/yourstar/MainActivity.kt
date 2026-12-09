// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import io.github.ljlies.yourstar.data.Http
import io.github.ljlies.yourstar.ui.AppRoot
import io.github.ljlies.yourstar.ui.YourStarTheme

class MainActivity : AppCompatActivity() {
    private val vm: StarViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Http.userAgent = "YourStar/${BuildConfig.VERSION_NAME} (+${BuildConfig.SOURCE_URL})"
        setContent {
            YourStarTheme {
                AppRoot(vm)
            }
        }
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
