// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build

/** The apps on the phone (QUERY_ALL_PACKAGES: without it Android hides most of them). */
object Installed {
    fun list(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        // YourStar itself included: it's an installed open-source app like the others
        return pm.getInstalledPackages(0).mapNotNull { pi ->
            val ai = pi.applicationInfo ?: return@mapNotNull null
            InstalledApp(
                pkg = ai.packageName,
                label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(ai.packageName),
                system = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                installer = installer(pm, ai.packageName),
                installedAt = pi.firstInstallTime,
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun installer(pm: PackageManager, pkg: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName else pm.getInstallerPackageName(pkg)
    }.getOrNull()

    /** Installers of free software, whose apps are likely to have a public repository. */
    val FOSS_INSTALLERS = mapOf(
        "org.fdroid.fdroid" to "F-Droid",
        "org.fdroid.basic" to "F-Droid Basic",
        "org.fdroid.fdroid.privileged" to "F-Droid",
        "com.looker.droidify" to "Droid-ify",
        "com.machiav3lli.fdroid" to "Neo Store",
        "dev.imranr.obtainium" to "Obtainium",
        "dev.imranr.obtainium.fdroid" to "Obtainium",
        "in.sunilpaulmathew.izzyondroid" to "IzzyOnDroid",
        "com.aurora.adroid" to "Aurora Droid",
        "app.accrescent.client" to "Accrescent",
    )
}
