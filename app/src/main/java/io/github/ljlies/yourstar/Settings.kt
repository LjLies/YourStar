// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.ljlies.yourstar.data.Forge
import org.json.JSONObject

/** User settings, in SharedPreferences. */
class Settings(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** What the crossed-out star does to an app that's starred: true unstars it before skipping it. */
    var skipUnstars: Boolean
        get() = prefs.getBoolean("skip_unstars", false)
        set(v) = prefs.edit { putBoolean("skip_unstars", v) }

    /** Whether to look for repositories that package names point to (io.github.user.app…). */
    var guessFromPackageNames: Boolean
        get() = prefs.getBoolean("guess", true)
        set(v) = prefs.edit { putBoolean("guess", v) }

    var lastScan: Long
        get() = prefs.getLong("last_scan", 0)
        set(v) = prefs.edit { putLong("last_scan", v) }

    /** Which forge runs on hosts that aren't in RepoLink's lists: set by the user, or found by asking the host. */
    var hostForges: Map<String, Forge>
        get() = runCatching {
            val j = JSONObject(prefs.getString("host_forges", "{}")!!)
            j.keys().asSequence().associateWith { Forge.valueOf(j.getString(it)) }
        }.getOrDefault(emptyMap())
        set(v) = prefs.edit { putString("host_forges", JSONObject(v.mapValues { it.value.name }).toString()) }
}
