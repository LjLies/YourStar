// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import java.io.IOException
import java.net.URLEncoder

/** Reading a file of a public repository from its default branch, without a token. */
object RepoFiles {
    /**
     * The file at [path] in [repo] (or in [otherRepo] of the same owner), or null if it isn't
     * there. Throws IOException when the site can't be reached.
     */
    fun read(repo: RepoLink, path: String, otherRepo: String? = null): String? {
        val r = Http.request(url(repo, path, otherRepo) ?: return null, timeoutMs = 15_000)
        return when {
            r.ok -> r.body
            r.code == 404 || r.code == 403 || r.code == 410 -> null
            else -> throw Http.StatusException(r.code, "${repo.display}/$path: HTTP ${r.code}")
        }
    }

    // The default branch is HEAD on GitHub and GitLab; Forgejo/Gitea's API reads it when no ref is given
    private fun url(repo: RepoLink, path: String, otherRepo: String?): String? {
        val project = if (otherRepo != null) "${repo.owner}/$otherRepo" else repo.path
        val file = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return when (repo.forge) {
            Forge.GITHUB -> "https://raw.githubusercontent.com/$project/HEAD/$file"
            Forge.GITLAB -> "https://${repo.host}/$project/-/raw/HEAD/$file"
            Forge.GITEA -> "https://${repo.host}/api/v1/repos/$project/raw/$file"
            Forge.OTHER -> null
        }
    }

    /**
     * Where GitHub looks for FUNDING.yml, in order: the repository, then its owner's ".github"
     * repository (as collected by git-pkgs/forge's funding package). Other sites have no such
     * rule; projects there often keep GitHub's file all the same.
     */
    private val FUNDING_YML = listOf(
        null to ".github/FUNDING.yml", null to "FUNDING.yml", null to "docs/FUNDING.yml",
        ".github" to ".github/FUNDING.yml", ".github" to "FUNDING.yml",
    )

    /** The ways to donate a repository lists: its FUNDING.yml (the first one found) and its funding.json. */
    fun donations(repo: RepoLink): List<DonationLink> {
        val fromYml = FUNDING_YML.firstNotNullOfOrNull { (other, path) -> read(repo, path, other) }
            ?.let { Donations.fromFundingYml(it) }.orEmpty()
        val fromJson = read(repo, "funding.json")?.let { Donations.fromFundingJson(it) }.orEmpty()
        return (fromYml + fromJson).distinctBy { it.url }
    }
}
