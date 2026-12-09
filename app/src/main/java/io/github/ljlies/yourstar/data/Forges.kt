// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** What a forge says about a repository. [starredByMe] is null when it couldn't be asked (no token). */
data class RepoInfo(
    /** The repository's current address, which differs from the one asked for after a rename. */
    val canonical: RepoLink,
    val description: String?,
    val stars: Int?,
    val archived: Boolean,
    val starredByMe: Boolean?,
)

/** A failure the user can do something about, with a message for them. */
class ForgeException(val kind: Kind, message: String) : Exception(message) {
    enum class Kind {
        /** The token is wrong or expired. */
        BAD_TOKEN,

        /** The token works but isn't allowed to star. */
        NO_PERMISSION,

        /** The repository doesn't exist (or is private). */
        NOT_FOUND,

        /** Too many requests: try later. */
        RATE_LIMITED,
        OTHER,
    }
}

/** Starring and repository details on one kind of forge. Blocking: call from Dispatchers.IO. */
interface ForgeApi {
    fun info(repo: RepoLink, token: String?): RepoInfo
    fun setStarred(repo: RepoLink, token: String, starred: Boolean)

    /** The account's user name, to show which account a token belongs to. */
    fun whoAmI(host: String, token: String): String

    /** The paths of every repository the account starred, lowercase. */
    fun starredRepos(host: String, token: String): Set<String>

    /** One repository the account starred (its path), or null when there's none. */
    fun oneStarred(host: String, token: String): String?

    /**
     * Checks that [token] may star, without starring anything new: it stars again a repository
     * the account already starred, which changes nothing, and lets the site say yes or no (throws
     * [ForgeException] for no). An account with no stars can't be checked this way.
     */
    fun checkCanStar(host: String, token: String, forge: Forge) {
        val path = oneStarred(host, token) ?: return
        setStarred(RepoLink(host, path, forge), token, true)
    }

    companion object {
        fun of(forge: Forge): ForgeApi? = when (forge) {
            Forge.GITHUB -> GitHub
            Forge.GITLAB -> GitLab
            Forge.GITEA -> Gitea
            Forge.OTHER -> null
        }
    }
}

private fun check(r: Http.Response, what: String): Http.Response {
    if (r.ok || r.code == 304) return r
    val message = runCatching { JSONObject(r.body).optString("message") }.getOrNull().orEmpty()
    val kind = when (r.code) {
        401 -> ForgeException.Kind.BAD_TOKEN
        403, 429 -> if (r.header("x-ratelimit-remaining") == "0" || r.code == 429 || message.contains("rate limit", true)) {
            ForgeException.Kind.RATE_LIMITED
        } else {
            ForgeException.Kind.NO_PERMISSION
        }
        404 -> ForgeException.Kind.NOT_FOUND
        else -> ForgeException.Kind.OTHER
    }
    throw ForgeException(kind, "$what: HTTP ${r.code}" + if (message.isNotBlank()) " ($message)" else "")
}

/** The [key] of the first item of the JSON array at [url], or null when it's empty. */
private fun firstName(url: String, headers: Map<String, String>, what: String, key: String): String? {
    val a = JSONArray(check(Http.request(url, headers = headers), what).body)
    return if (a.length() == 0) null else a.getJSONObject(0).optString(key).takeIf { it.isNotEmpty() }
}

/** Reads [url] page by page (it ends in "page="), taking [key] from each item, until a page comes back short. */
private fun pagedNames(url: String, pageSize: Int, headers: Map<String, String>, what: String, key: String): Set<String> {
    val out = HashSet<String>()
    for (page in 1..100) {
        val a = JSONArray(check(Http.request(url + page, headers = headers, timeoutMs = 30_000), what).body)
        for (i in 0 until a.length()) a.getJSONObject(i).optString(key).takeIf { it.isNotEmpty() }?.let { out += it.lowercase() }
        if (a.length() < pageSize) break
    }
    return out
}

private fun JSONObject.str(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

/** GitHub's REST API. Starring needs a fine-grained token with the Starring permission (read and write), or a classic one with public_repo. */
object GitHub : ForgeApi {
    private const val API = "https://api.github.com"

    private fun headers(token: String?) = buildMap {
        put("Accept", "application/vnd.github+json")
        put("X-GitHub-Api-Version", "2022-11-28")
        if (token != null) put("Authorization", "Bearer $token")
    }

    override fun info(repo: RepoLink, token: String?): RepoInfo {
        val j = JSONObject(check(Http.request("$API/repos/${repo.path}", headers = headers(token)), repo.display).body)
        val canonical = RepoLink("github.com", j.getString("full_name"), Forge.GITHUB)
        val starred = token?.let {
            when (Http.request("$API/user/starred/${canonical.path}", headers = headers(it)).code) {
                204 -> true
                404 -> false
                else -> null
            }
        }
        return RepoInfo(canonical, j.str("description"), j.optInt("stargazers_count"), j.optBoolean("archived"), starred)
    }

    override fun setStarred(repo: RepoLink, token: String, starred: Boolean) {
        check(Http.request("$API/user/starred/${repo.path}", if (starred) "PUT" else "DELETE", headers(token)), repo.display)
    }

    override fun whoAmI(host: String, token: String): String =
        JSONObject(check(Http.request("$API/user", headers = headers(token)), host).body).getString("login")

    override fun starredRepos(host: String, token: String): Set<String> =
        pagedNames("$API/user/starred?per_page=100&page=", 100, headers(token), host, "full_name")

    override fun oneStarred(host: String, token: String): String? =
        firstName("$API/user/starred?per_page=1", headers(token), host, "full_name")

    /**
     * Fine-grained tokens can only star the repositories they were given, never other people's:
     * refused outright. With no stars to try, the scopes GitHub lists for classic and OAuth tokens
     * have to include public_repo (or repo).
     */
    override fun checkCanStar(host: String, token: String, forge: Forge) {
        if (token.startsWith("github_pat_")) throw ForgeException(ForgeException.Kind.NO_PERMISSION, "fine-grained token")
        if (oneStarred(host, token) != null) return super.checkCanStar(host, token, forge)
        val scopes = check(Http.request("$API/user", headers = headers(token)), host).header("x-oauth-scopes") ?: return
        val list = scopes.split(',').map { it.trim() }
        if ("public_repo" !in list && "repo" !in list) throw ForgeException(ForgeException.Kind.NO_PERMISSION, "scopes: $scopes")
    }
}

/** GitLab's REST API, on any instance. Starring needs a personal access token with the api scope. */
object GitLab : ForgeApi {
    private fun project(repo: RepoLink) = "https://${repo.host}/api/v4/projects/" + URLEncoder.encode(repo.path, "UTF-8")
    // Bearer takes both personal access tokens and OAuth tokens (PRIVATE-TOKEN only the former)
    private fun headers(token: String?) = if (token != null) mapOf("Authorization" to "Bearer $token") else emptyMap()

    override fun info(repo: RepoLink, token: String?): RepoInfo {
        val j = JSONObject(check(Http.request(project(repo), headers = headers(token)), repo.display).body)
        val canonical = RepoLink(repo.host, j.getString("path_with_namespace"), Forge.GITLAB)
        // Whether this user starred it: among the project's starrers by the user's name
        val starred = token?.let {
            runCatching {
                val me = whoAmI(repo.host, it)
                val list = JSONArray(
                    check(Http.request(project(canonical) + "/starrers?search=" + URLEncoder.encode(me, "UTF-8"), headers = headers(it)), repo.display).body,
                )
                (0 until list.length()).any { i -> list.getJSONObject(i).optJSONObject("user")?.optString("username") == me }
            }.getOrNull()
        }
        return RepoInfo(canonical, j.str("description"), j.optInt("star_count"), j.optBoolean("archived"), starred)
    }

    override fun setStarred(repo: RepoLink, token: String, starred: Boolean) {
        // 201 when it changed, 304 when it already was so
        check(Http.request(project(repo) + if (starred) "/star" else "/unstar", "POST", headers(token)), repo.display)
    }

    override fun whoAmI(host: String, token: String): String =
        JSONObject(check(Http.request("https://$host/api/v4/user", headers = headers(token)), host).body).getString("username")

    override fun starredRepos(host: String, token: String): Set<String> =
        pagedNames("https://$host/api/v4/projects?starred=true&simple=true&per_page=100&page=", 100, headers(token), host, "path_with_namespace")

    override fun oneStarred(host: String, token: String): String? =
        firstName("https://$host/api/v4/projects?starred=true&simple=true&per_page=1", headers(token), host, "path_with_namespace")
}

/** The Gitea/Forgejo API (Codeberg…). Starring needs a token with the user scope, read and write. */
object Gitea : ForgeApi {
    private fun api(host: String) = "https://$host/api/v1"
    private fun headers(token: String?) = buildMap {
        put("Accept", "application/json")
        if (token != null) put("Authorization", "token $token")
    }

    override fun info(repo: RepoLink, token: String?): RepoInfo {
        val j = JSONObject(check(Http.request("${api(repo.host)}/repos/${repo.path}", headers = headers(token)), repo.display).body)
        val canonical = RepoLink(repo.host, j.getString("full_name"), Forge.GITEA)
        val starred = token?.let {
            when (Http.request("${api(repo.host)}/user/starred/${canonical.path}", headers = headers(it)).code) {
                204 -> true
                404 -> false
                else -> null
            }
        }
        return RepoInfo(canonical, j.str("description"), j.optInt("stars_count"), j.optBoolean("archived"), starred)
    }

    override fun setStarred(repo: RepoLink, token: String, starred: Boolean) {
        check(Http.request("${api(repo.host)}/user/starred/${repo.path}", if (starred) "PUT" else "DELETE", headers(token)), repo.display)
    }

    override fun whoAmI(host: String, token: String): String =
        JSONObject(check(Http.request("${api(host)}/user", headers = headers(token)), host).body).getString("login")

    override fun starredRepos(host: String, token: String): Set<String> =
        pagedNames("${api(host)}/user/starred?limit=50&page=", 50, headers(token), host, "full_name")

    override fun oneStarred(host: String, token: String): String? =
        firstName("${api(host)}/user/starred?limit=1", headers(token), host, "full_name")
}

/** Finds out which forge runs on a host that isn't in [RepoLink]'s lists, by asking its API. */
object ForgeDetector {
    fun detect(host: String): Forge {
        val gitea = runCatching { Http.request("https://$host/api/v1/version", timeoutMs = 10_000) }.getOrNull()
        if (gitea != null && gitea.ok && runCatching { JSONObject(gitea.body).has("version") }.getOrDefault(false)) return Forge.GITEA
        val gitlab = runCatching { Http.request("https://$host/api/v4/projects?per_page=1", timeoutMs = 10_000) }.getOrNull()
        if (gitlab != null && gitlab.ok && gitlab.body.trimStart().startsWith("[")) return Forge.GITLAB
        // Instances that keep the API to signed-in users still answer it in GitLab's way
        val version = runCatching { Http.request("https://$host/api/v4/version", timeoutMs = 10_000) }.getOrNull()
        if (version != null && version.code == 401 && version.body.contains("401 Unauthorized")) return Forge.GITLAB
        return Forge.OTHER
    }
}
