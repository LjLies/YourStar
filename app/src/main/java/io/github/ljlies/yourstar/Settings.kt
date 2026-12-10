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

    /** Sites whose "add a token" card was dismissed. */
    var dismissedTokenCards: Set<String>
        get() = prefs.getStringSet("dismissed_token_cards", emptySet())!!.toSet()
        set(v) = prefs.edit { putStringSet("dismissed_token_cards", v) }

    /** Whether to look for repositories that package names point to (io.github.user.app…). */
    var guessFromPackageNames: Boolean
        get() = prefs.getBoolean("guess", true)
        set(v) = prefs.edit { putBoolean("guess", v) }

    /** F-Droid indexes on mobile data (they're large, and change often): ask, always, or only on Wi-Fi. */
    var meteredIndexes: Int
        get() = prefs.getInt("metered_indexes", METERED_ASK)
        set(v) = prefs.edit { putInt("metered_indexes", v) }

    /** How the lists are sorted: a [SortOrder] name. */
    var sortOrder: SortOrder
        get() = runCatching { SortOrder.valueOf(prefs.getString("sort_order", null)!!) }.getOrDefault(SortOrder.FEWEST_STARS)
        set(v) = prefs.edit { putString("sort_order", v.name) }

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

    companion object {
        const val METERED_ASK = 0
        const val METERED_ALLOW = 1
        const val METERED_WIFI_ONLY = 2
    }
}
