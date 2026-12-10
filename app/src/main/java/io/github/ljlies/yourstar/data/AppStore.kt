// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Where an app's repository address came from. */
data class Origin(val kind: Kind, val detail: String? = null) {
    /** BUILT_IN: known to the app itself (its own repository). */
    enum class Kind { FDROID, OBTAINIUM, GUESS, MANUAL, BUILT_IN }

    fun encode(): String = kind.name + (detail?.let { "|$it" } ?: "")

    companion object {
        fun decode(s: String?): Origin? {
            if (s.isNullOrEmpty()) return null
            val kind = runCatching { Kind.valueOf(s.substringBefore('|')) }.getOrNull() ?: return null
            return Origin(kind, s.substringAfter('|', "").takeIf { it.isNotEmpty() })
        }
    }
}

/** What the user decided about an app. Apps still in [QUEUE] are waiting for a decision. */
enum class Status { QUEUE, STARRED, SKIPPED }

/** An installed (or once installed) app, its repository and what was decided about it. */
data class AppRecord(
    val pkg: String,
    val label: String,
    val installed: Boolean = true,
    /** The package name of the app that installed it (F-Droid, Obtainium…), when known. */
    val installer: String? = null,
    /** null: no repository is known. */
    val repoUrl: String? = null,
    val origin: Origin? = null,
    val status: Status = Status.QUEUE,
    /** Starred by opening the repository in the browser, not through the forge's API. */
    val byHand: Boolean = false,
    val decidedAt: Long = 0,
    /** Package-name guesses were already tried (found or not), so a refresh doesn't ask again. */
    val guessed: Boolean = false,
    // From the forge's API, when it was asked (infoAt)
    val description: String? = null,
    val stars: Int? = null,
    val archived: Boolean = false,
    val starredByMe: Boolean? = null,
    val infoAt: Long = 0,
    /** Ways to donate listed by an F-Droid repository; when there are some, nothing else is looked up. */
    val fdroidDonations: List<DonationLink> = emptyList(),
    /** Ways to donate found in the repository (FUNDING.yml, funding.json), looked up at [donationsAt]. */
    val repoDonations: List<DonationLink> = emptyList(),
    val donationsAt: Long = 0,
    /** When one of the ways to donate was last opened: the Donate button shows solid from then on. */
    val donatedAt: Long = 0,
    /** When it was first installed, as Android says. */
    val installedAt: Long = 0,
    /** The "star this new app?" notification: when it was shown, when to show it again ("Later"), or never again (swiped away). */
    val promptedAt: Long = 0,
    val promptAgainAt: Long = 0,
    val noPrompt: Boolean = false,
) {
    /** What the Donate button offers. */
    val donations: List<DonationLink> get() = fdroidDonations.ifEmpty { repoDonations }

    fun toJson(): JSONObject = JSONObject().apply {
        put("pkg", pkg); put("label", label); put("installed", installed)
        installer?.let { put("installer", it) }
        repoUrl?.let { put("repo", it) }
        origin?.let { put("origin", it.encode()) }
        put("status", status.name); put("byHand", byHand); put("decidedAt", decidedAt); put("guessed", guessed)
        description?.let { put("description", it) }
        stars?.let { put("stars", it) }
        put("archived", archived)
        starredByMe?.let { put("starredByMe", it) }
        put("infoAt", infoAt)
        if (fdroidDonations.isNotEmpty()) put("fdroidDonations", DonationLink.listToJson(fdroidDonations))
        if (repoDonations.isNotEmpty()) put("repoDonations", DonationLink.listToJson(repoDonations))
        put("donationsAt", donationsAt)
        if (donatedAt != 0L) put("donatedAt", donatedAt)
        if (installedAt != 0L) put("installedAt", installedAt)
        if (promptedAt != 0L) put("promptedAt", promptedAt)
        if (promptAgainAt != 0L) put("promptAgainAt", promptAgainAt)
        if (noPrompt) put("noPrompt", true)
    }

    companion object {
        fun fromJson(j: JSONObject) = AppRecord(
            pkg = j.getString("pkg"),
            label = j.optString("label", j.getString("pkg")),
            installed = j.optBoolean("installed", true),
            installer = j.optString("installer").takeIf { it.isNotEmpty() },
            repoUrl = j.optString("repo").takeIf { it.isNotEmpty() },
            origin = Origin.decode(j.optString("origin")),
            status = runCatching { Status.valueOf(j.getString("status")) }.getOrDefault(Status.QUEUE),
            byHand = j.optBoolean("byHand"),
            decidedAt = j.optLong("decidedAt"),
            guessed = j.optBoolean("guessed"),
            description = j.optString("description").takeIf { it.isNotEmpty() },
            stars = if (j.has("stars")) j.optInt("stars") else null,
            archived = j.optBoolean("archived"),
            starredByMe = if (j.has("starredByMe")) j.optBoolean("starredByMe") else null,
            infoAt = j.optLong("infoAt"),
            fdroidDonations = DonationLink.listFromJson(j.optJSONArray("fdroidDonations")),
            repoDonations = DonationLink.listFromJson(j.optJSONArray("repoDonations")),
            donationsAt = j.optLong("donationsAt"),
            donatedAt = j.optLong("donatedAt"),
            installedAt = j.optLong("installedAt"),
            promptedAt = j.optLong("promptedAt"),
            promptAgainAt = j.optLong("promptAgainAt"),
            noPrompt = j.optBoolean("noPrompt"),
        )
    }
}

/** The app records, in one JSON file: a few hundred small entries at most. */
class AppStore(context: Context) {
    private val file = File(context.filesDir, "apps.json")
    private val obtainiumFile = File(context.filesDir, "obtainium.json")

    fun load(): List<AppRecord> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).map { AppRecord.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    @Synchronized
    fun save(apps: Collection<AppRecord>) = write(file, JSONArray(apps.map { it.toJson() }).toString())

    /** The links from the last Obtainium export imported: packageName → URL. */
    fun obtainium(): Map<String, String> = runCatching {
        val j = JSONObject(obtainiumFile.readText())
        j.keys().asSequence().associateWith { j.getString(it) }
    }.getOrDefault(emptyMap())

    fun saveObtainium(links: Map<String, String>) = write(obtainiumFile, JSONObject(links).toString())

    private fun write(f: File, text: String) {
        val tmp = File(f.path + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(f)
    }
}

/** An app on the phone. */
/** [installedAt]: when it was first installed (updates don't change it; reinstalling does). */
data class InstalledApp(val pkg: String, val label: String, val system: Boolean, val installer: String?, val installedAt: Long = 0)

/** Works out each installed app's repository from the indexes and the other sources. Pure, for tests. */
object Matcher {
    /**
     * Updates [existing] with what's installed now. [indexes] are the F-Droid repositories'
     * (name, packageName → URL) in order of preference. Decisions already made are kept, and so is
     * an address the user typed. Apps that came with the system are only kept when some source
     * knows their repository: there are hundreds of them, almost none free software. Addresses
     * from the repositories in [unavailable] (that couldn't be read this time) are kept.
     */
    fun merge(
        existing: Collection<AppRecord>,
        installed: List<InstalledApp>,
        indexes: List<Pair<String, Map<String, String>>>,
        obtainium: Map<String, String>,
        unavailable: Set<String> = emptySet(),
        donations: Map<String, List<DonationLink>> = emptyMap(),
        builtIn: Map<String, String> = emptyMap(),
    ): List<AppRecord> {
        val old = existing.associateBy { it.pkg }
        val out = LinkedHashMap<String, AppRecord>()
        for (app in installed) {
            val rec = old[app.pkg]
            val found: Pair<String, Origin>? = when {
                rec?.origin?.kind == Origin.Kind.MANUAL -> null
                else -> indexes.firstNotNullOfOrNull { (name, map) -> map[app.pkg]?.let { it to Origin(Origin.Kind.FDROID, name) } }
                    ?: obtainium[app.pkg]?.let { it to Origin(Origin.Kind.OBTAINIUM) }
                    ?: builtIn[app.pkg]?.let { it to Origin(Origin.Kind.BUILT_IN) }
            }
            val base = rec ?: AppRecord(app.pkg, app.label)
            val updated = when {
                rec?.origin?.kind == Origin.Kind.MANUAL -> base
                found != null -> if (sameRepo(base.repoUrl, found.first)) base.copy(origin = found.second)
                else base.copy(repoUrl = found.first, origin = found.second, infoAt = 0, description = null, stars = null, starredByMe = null)
                rec?.origin?.kind == Origin.Kind.GUESS -> base
                rec?.origin?.kind == Origin.Kind.FDROID && rec.origin.detail in unavailable -> base
                else -> base.copy(repoUrl = null, origin = null)
            }.copy(
                label = app.label, installed = true, installer = app.installer, installedAt = app.installedAt,
                // Kept from before when the repository listing them couldn't be read this time
                fdroidDonations = donations[app.pkg] ?: if (unavailable.isEmpty()) emptyList() else base.fdroidDonations,
            )
            if (app.system && updated.repoUrl == null) continue
            out[app.pkg] = updated
        }
        // Apps no longer installed stay, so their decisions are remembered, unless there's nothing to remember
        for (rec in existing) {
            if (rec.pkg in out) continue
            if (rec.repoUrl == null && rec.status == Status.QUEUE && rec.donatedAt == 0L) continue
            out[rec.pkg] = rec.copy(installed = false)
        }
        return out.values.toList()
    }

    private fun sameRepo(a: String?, b: String): Boolean {
        if (a == null) return false
        val la = RepoLink.parse(a) ?: return a == b
        val lb = RepoLink.parse(b) ?: return false
        return la.host == lb.host && la.path.equals(lb.path, ignoreCase = true)
    }
}
