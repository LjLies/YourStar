// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import org.json.JSONArray
import org.json.JSONObject

/** Obtainium's export file (Obtainium → Import/export → Export). */
object Obtainium {
    /**
     * packageName → the URL Obtainium follows the app at. Only URLs of code hosting count: an app
     * Obtainium follows on F-Droid, APKMirror or a project's website says nothing about its source.
     */
    fun parse(json: String): Map<String, String> {
        val root = json.trim()
        val apps: JSONArray = if (root.startsWith("[")) JSONArray(root) else JSONObject(root).optJSONArray("apps") ?: JSONArray()
        val out = LinkedHashMap<String, String>()
        for (i in 0 until apps.length()) {
            val a = apps.optJSONObject(i) ?: continue
            val id = a.optString("id").takeIf { it.isNotBlank() } ?: continue
            val url = a.optString("url").takeIf { it.isNotBlank() } ?: continue
            val link = RepoLink.parse(url) ?: continue
            if (link.forge != Forge.OTHER || link.host in KNOWN_CODE_HOSTS) out[id] = url
        }
        return out
    }

    /** Code hosting without a starring API, still worth a link. */
    private val KNOWN_CODE_HOSTS = setOf("git.sr.ht", "sr.ht", "bitbucket.org", "sourceforge.net")
}

/**
 * Repositories an app's package name points to: `io.github.user.app` is very often
 * github.com/user/app, and so on. Each guess is only a candidate: it's taken only if the
 * repository exists (and it's shown as a guess).
 */
object PackageGuess {
    private val prefixes = listOf(
        listOf("io", "github") to ("github.com" to Forge.GITHUB),
        listOf("com", "github") to ("github.com" to Forge.GITHUB),
        listOf("io", "gitlab") to ("gitlab.com" to Forge.GITLAB),
        listOf("com", "gitlab") to ("gitlab.com" to Forge.GITLAB),
        listOf("org", "codeberg") to ("codeberg.org" to Forge.GITEA),
        listOf("page", "codeberg") to ("codeberg.org" to Forge.GITEA),
        listOf("io", "codeberg") to ("codeberg.org" to Forge.GITEA),
    )

    /** Ignored as a repository name: build flavours and the like at the end of a package name. */
    private val suffixes = setOf("debug", "beta", "alpha", "nightly", "dev", "fdroid", "foss", "free", "android", "app", "release", "libre")

    fun candidates(pkg: String): List<RepoLink> {
        val parts = pkg.split('.')
        for ((prefix, target) in prefixes) {
            if (parts.size < 4 || parts.subList(0, 2) != prefix) continue
            val user = parts[2]
            val rest = parts.drop(3)
            val names = LinkedHashSet<String>()
            rest.lastOrNull { it.lowercase() !in suffixes }?.let { names += it }
            names += rest.first()
            names += rest.last()
            val withHyphens = names.filter { it.contains('_') }.map { it.replace('_', '-') }
            return (names + withHyphens).distinct().take(4).map { RepoLink(target.first, "$user/$it", target.second) }
        }
        return emptyList()
    }
}
