// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * An F-Droid repository to look up source links in. Earlier repositories in the list win when
 * two of them have the same app. [apps] and [error] are from the last refresh.
 */
data class FdroidRepo(
    val address: String,
    val name: String,
    val enabled: Boolean = true,
    val apps: Int? = null,
    val error: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("address", address).put("name", name).put("enabled", enabled)
        .put("apps", apps ?: JSONObject.NULL).put("error", error ?: JSONObject.NULL)

    companion object {
        fun fromJson(j: JSONObject) = FdroidRepo(
            j.getString("address"), j.optString("name"), j.optBoolean("enabled", true),
            if (j.isNull("apps")) null else j.optInt("apps"), if (j.isNull("error")) null else j.optString("error"),
        )

        /** The repositories offered at first: the two big ones, then projects' own. */
        val DEFAULTS = listOf(
            FdroidRepo("https://f-droid.org/repo", "F-Droid"),
            FdroidRepo("https://apt.izzysoft.de/fdroid/repo", "IzzyOnDroid"),
            // Projects with several apps, or very prominent ones
            FdroidRepo("https://guardianproject.info/fdroid/repo", "Guardian Project"),
            FdroidRepo("https://microg.org/fdroid/repo", "microG"),
            FdroidRepo("https://briarproject.org/fdroid/repo", "Briar"),
            FdroidRepo("https://mobileapp.bitwarden.com/fdroid/repo", "Bitwarden"),
            FdroidRepo("https://pkgs.collaboraoffice.com/downloads/fdroid/repo", "Collabora Office"),
            FdroidRepo("https://archive.newpipe.net/fdroid/repo", "NewPipe"),
            FdroidRepo("https://releases.threema.ch/fdroid/repo", "Threema"),
            FdroidRepo("https://molly.im/fdroid/foss/fdroid/repo", "Molly"),
            FdroidRepo("https://app.simplex.chat/fdroid/repo", "SimpleX Chat"),
            FdroidRepo("https://fdroid.ironfoxoss.org/fdroid/repo", "IronFox"),
            FdroidRepo("https://cdn.kde.org/android/stable-releases/fdroid/repo", "KDE"),
            FdroidRepo("https://fdroid.fedilab.app/repo", "Fedilab"),
            FdroidRepo("https://calyxos.gitlab.io/calyx-fdroid-repo/fdroid/repo", "CalyxOS"),
            FdroidRepo("https://fdroid.libretro.com/repo", "libretro"),
            FdroidRepo("https://store.nethunter.com/repo", "Kali NetHunter"),
            // Smaller ones: one app, or a few less known ones
            FdroidRepo("https://s2.spiritcroc.de/fdroid/repo", "SchildiChat"),
            FdroidRepo("https://fdroid.getsession.org/fdroid/repo", "Session"),
            FdroidRepo("https://f-droid.monerujo.io/fdroid/repo", "Monerujo"),
            FdroidRepo("https://jak-linux.org/fdroid/repo", "DNS66"),
            FdroidRepo("https://repo.netsyms.com/fdroid/repo", "Netsyms"),
            FdroidRepo("https://static.cryptomator.org/android/fdroid/repo", "Cryptomator"),
            FdroidRepo("https://fdroid.typeblog.net", "Typeblog"),
            FdroidRepo("https://grobox.de/fdroid/repo", "Grobox"),
            FdroidRepo("https://zimbelstern.eu/fdroid/repo", "Zimbelstern"),
            FdroidRepo("https://fdroid.mm20.de/repo", "MM20 (Kvaesitso)"),
            FdroidRepo("https://raw.githubusercontent.com/xarantolus/fdroid/main/fdroid/repo", "xarantolus"),
            FdroidRepo("https://ljlies.github.io/LjL-Droid/repo", "LjL-Droid"),
        )
    }
}

/** The repository list (in a file) and each repository's last index (in the cache). */
class FdroidRepoStore(context: Context) {
    private val file = File(context.filesDir, "fdroid_repos.json")
    private val cacheDir = File(context.cacheDir, "indexes")

    fun load(): List<FdroidRepo> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).map { FdroidRepo.fromJson(a.getJSONObject(it)) }
    }.getOrNull() ?: FdroidRepo.DEFAULTS

    fun save(repos: List<FdroidRepo>) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONArray(repos.map { it.toJson() }).toString())
        tmp.renameTo(file)
    }

    private fun cacheFile(address: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(FdroidIndex.normalizeAddress(address).toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$hash.json")
    }

    fun cached(address: String): RepoIndex? =
        runCatching { RepoIndex.fromJson(JSONObject(cacheFile(address).readText())) }.getOrNull()

    fun cache(address: String, index: RepoIndex) {
        cacheDir.mkdirs()
        cacheFile(address).writeText(index.toJson().toString())
    }
}
