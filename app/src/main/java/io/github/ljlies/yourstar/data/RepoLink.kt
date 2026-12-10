// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import java.net.URI

// Test change: this comment line is here only to test pull requests.
/** The kinds of code hosting whose API can star a repository. */
enum class Forge {
    GITHUB,

    /** GitLab, on gitlab.com or on any self-hosted instance. */
    GITLAB,

    /** Gitea and its fork Forgejo (Codeberg and many self-hosted instances): the same API. */
    GITEA,

    /** Anything else (SourceHut, Bitbucket, a project's own site…): only a link. */
    OTHER,
}

/**
 * A source code repository, from the URL an F-Droid index, Obtainium or the user gave.
 *
 * [path] is the repository's path on [host] without slashes at either end: `owner/name` on GitHub
 * and Gitea/Forgejo, `group/subgroup/name` on GitLab. For [Forge.OTHER] it's the URL's path as
 * given, only for showing it.
 */
data class RepoLink(val host: String, val path: String, val forge: Forge) {
    /** The page to open in a browser. */
    val webUrl: String get() = "https://$host/$path"

    /** `host/path`, as shown in lists. */
    val display: String get() = if (path.isEmpty()) host else "$host/$path"

    val owner: String get() = path.substringBefore('/')
    val name: String get() = path.substringAfterLast('/')

    companion object {
        /** Known hosts, besides any the user adds or the app recognises by asking the server. */
        val KNOWN_GITLAB = setOf(
            "gitlab.com", "invent.kde.org", "gitlab.gnome.org", "framagit.org", "salsa.debian.org",
            "gitlab.freedesktop.org", "0xacab.org", "gitlab.torproject.org", "code.videolan.org",
            "gitlab.e.foundation", "gitlab.manjaro.org", "git.jami.net", "gitlab.futo.org",
        )
        val KNOWN_GITEA = setOf(
            "codeberg.org", "gitea.com", "git.disroot.org", "next.forgejo.org",
        )

        /** Hosts that are known to have nothing to star; no need to ask them. */
        val KNOWN_OTHER = setOf(
            "git.sr.ht", "sr.ht", "bitbucket.org", "sourceforge.net", "notabug.org", "launchpad.net",
            "f-droid.org", "apt.izzysoft.de", "android.izzysoft.de", "play.google.com",
        )

        /**
         * Reads a repository URL. [forgeOf] says which forge an unknown host runs (null: not
         * known); hosts in the lists above don't need it. Returns null for what isn't a web URL.
         */
        fun parse(url: String, forgeOf: (String) -> Forge? = { null }): RepoLink? {
            var u = url.trim()
            if (u.isEmpty()) return null
            if (u.startsWith("git@")) u = "https://" + u.removePrefix("git@").replaceFirst(':', '/')
            // Another scheme (mailto:, market:…) isn't a repository; a bare host/path is taken as https
            if (!u.contains("://")) {
                if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:(?!\\d)").containsMatchIn(u)) return null
                u = "https://$u"
            }
            val uri = runCatching { URI(u) }.getOrNull() ?: return null
            if (uri.scheme?.lowercase() !in setOf("http", "https", "git")) return null
            val host = uri.host?.lowercase()?.removePrefix("www.")?.takeIf { it.contains('.') } ?: return null
            val segments = (uri.rawPath ?: "").split('/').filter { it.isNotEmpty() }
                .map { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            val forge = when {
                host == "github.com" -> Forge.GITHUB
                host in KNOWN_GITLAB -> Forge.GITLAB
                host in KNOWN_GITEA -> Forge.GITEA
                host in KNOWN_OTHER -> Forge.OTHER
                else -> forgeOf(host) ?: Forge.OTHER
            }
            val path = when (forge) {
                Forge.GITHUB, Forge.GITEA -> {
                    if (segments.size < 2) return RepoLink(host, segments.joinToString("/"), Forge.OTHER)
                    segments[0] + "/" + segments[1].removeSuffix(".git")
                }
                Forge.GITLAB -> {
                    // Everything after "/-/" is a page of the project, not part of its path; so
                    // were tree/blob/… before GitLab added the "-"
                    val stop = segments.indexOfFirst { it == "-" || it in OLD_GITLAB_PAGES }
                    val project = if (stop > 0) segments.subList(0, stop) else segments
                    if (project.size < 2) return RepoLink(host, project.joinToString("/"), Forge.OTHER)
                    project.joinToString("/").removeSuffix(".git")
                }
                Forge.OTHER -> segments.joinToString("/").removeSuffix(".git")
            }
            return RepoLink(host, path, forge)
        }

        private val OLD_GITLAB_PAGES = setOf("tree", "blob", "issues", "merge_requests", "wikis", "releases", "tags", "raw")
    }
}
