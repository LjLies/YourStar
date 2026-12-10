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

    /** Days after an app is installed to ask whether to star it; 0: never. */
    var newAppDays: Int
        get() = prefs.getInt("new_app_days", 7)
        set(v) = prefs.edit { putInt("new_app_days", v) }

    /**
     * Apps installed before this aren't new: it's when YourStar started looking (else, the
     * first time, every app on the phone would be).
     */
    var newAppsSince: Long
        get() = prefs.getLong("new_apps_since", 0).takeIf { it != 0L } ?: System.currentTimeMillis().also { now -> prefs.edit { putLong("new_apps_since", now) } }
        set(v) = prefs.edit { putLong("new_apps_since", v) }

    /** Whether Android 13's notification permission was asked for already (it's asked once). */
    var notificationsAsked: Boolean
        get() = prefs.getBoolean("notifications_asked", false)
        set(v) = prefs.edit { putBoolean("notifications_asked", v) }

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
        /** -1, in test builds only: a minute, to try it out. */
        val NEW_APP_DAYS = listOf(1, 7, 14, 30, 0) + if (BuildConfig.DEBUG) listOf(-1) else emptyList()
    }
}
