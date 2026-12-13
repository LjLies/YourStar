// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * The fields of one app's metadata that matter here, as the index has them: the source code URL
 * and the ways to donate. Kept as they are, not as links, so that an index diff, which may change
 * only one of them, can be applied.
 */
data class AppMeta(
    val sourceCode: String? = null,
    val donate: List<String> = emptyList(),
    val liberapay: String? = null,
    val openCollective: String? = null,
    val bitcoin: String? = null,
    val litecoin: String? = null,
) {
    val isEmpty get() = this == AppMeta()

    fun donations(): List<DonationLink> = Donations.fromFdroid(donate, liberapay, openCollective, bitcoin, litecoin)

    fun toJson(): JSONObject = JSONObject().apply {
        sourceCode?.let { put("sourceCode", it) }
        if (donate.isNotEmpty()) put("donate", JSONArray(donate))
        liberapay?.let { put("liberapay", it) }
        openCollective?.let { put("openCollective", it) }
        bitcoin?.let { put("bitcoin", it) }
        litecoin?.let { put("litecoin", it) }
    }

    companion object {
        fun fromJson(j: JSONObject) = AppMeta(
            j.str("sourceCode"),
            j.optJSONArray("donate")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
            j.str("liberapay"), j.str("openCollective"), j.str("bitcoin"), j.str("litecoin"),
        )

        private fun JSONObject.str(key: String) = if (has(key) && !isNull(key)) getString(key) else null
    }
}

/**
 * The part of an F-Droid repository's index that matters here: each package's [AppMeta], for the
 * packages that have any. [version] tells whether it changed: the index timestamp (index v2) or the
 * ETag/Last-Modified of index-v1.jar.
 */
data class RepoIndex(
    val name: String?,
    val version: String,
    val packages: Map<String, AppMeta>,
) {
    /** packageName → source code URL. */
    val sources: Map<String, String> by lazy {
        packages.mapNotNull { (pkg, m) -> m.sourceCode?.trim()?.takeIf { it.isNotEmpty() }?.let { pkg to it } }.toMap()
    }

    /** packageName → ways to donate, for the apps that list some. */
    val donations: Map<String, List<DonationLink>> by lazy {
        packages.mapNotNull { (pkg, m) -> m.donations().takeIf { it.isNotEmpty() }?.let { pkg to it } }.toMap()
    }

    fun toJson(): JSONObject = JSONObject().put("format", FORMAT).put("name", name).put("version", version)
        .put("packages", JSONObject().apply { packages.forEach { (k, v) -> put(k, v.toJson()) } })

    companion object {
        /** Bumped when the cache holds more: an older cache is read again from the repository. */
        const val FORMAT = 3

        /** null for a cache in an older format. */
        fun fromJson(j: JSONObject): RepoIndex? {
            if (j.optInt("format") < FORMAT) return null
            val p = j.getJSONObject("packages")
            return RepoIndex(
                j.optString("name").takeIf { it.isNotEmpty() && !j.isNull("name") }, j.getString("version"),
                p.keys().asSequence().associateWith { AppMeta.fromJson(p.getJSONObject(it)) },
            )
        }
    }
}

/**
 * Downloads F-Droid indexes. Index v2 (entry.json, then index-v2.json) is read when the repository
 * has it, index v1 (index-v1.jar) otherwise. With index v2, a copy from earlier is brought up to
 * date with one of the diffs the repository offers, when it has one from that copy's version: a
 * small download instead of the whole index. The signatures aren't checked: HTTPS protects the
 * download, and only source and donation links are taken from it, never apps; the SHA-256 that
 * entry.json gives for each file is.
 */
object FdroidIndex {
    /**
     * Turns what the user may paste (a fdroidrepos:// link, an fdroid.link page, an address with
     * ?fingerprint=…) into the repository's plain https address.
     */
    fun normalizeAddress(input: String): String {
        var a = input.trim()
        a = a.substringAfter("fdroid.link/#", a)
        a = a.replaceFirst(Regex("^fdroidrepos?://", RegexOption.IGNORE_CASE), "https://")
        if (!a.contains("://")) a = "https://$a"
        return a.substringBefore('#').substringBefore('?').trimEnd('/')
    }

    /** Fetches [address]'s index, or returns [cached] when it hasn't changed. */
    fun fetch(address: String, cached: RepoIndex?): RepoIndex {
        val base = normalizeAddress(address)
        tryAt(base, cached)?.let { return it }
        // An address given without its /repo part
        if (!base.endsWith("/repo")) tryAt("$base/repo", cached)?.let { return it }
        throw FileNotFoundException("No F-Droid index at $base")
    }

    /** null: there's no index at [base]. */
    private fun tryAt(base: String, cached: RepoIndex?): RepoIndex? {
        val entry = Http.request("$base/entry.json")
        if (entry.ok) {
            val j = JSONObject(entry.body)
            val version = "v2:" + j.getLong("timestamp")
            if (cached != null && cached.version == version) return cached
            if (cached != null) viaDiff(base, j, cached)?.let { return it }
            val idx = download(base, j.getJSONObject("index"), version) { parseV2(it, version) }
            // A server behind f-droid.org can still have an older index than entry.json says
            return if (cached != null && cached.v2Timestamp() > idx.v2Timestamp()) cached else idx
        }
        val headers = buildMap {
            if (cached != null && cached.version.startsWith("v1:")) {
                val v = cached.version.removePrefix("v1:")
                if (v.startsWith("etag:")) put("If-None-Match", v.removePrefix("etag:")) else put("If-Modified-Since", v.removePrefix("lm:"))
            }
        }
        val c = Http.open("$base/index-v1.jar", headers = headers)
        try {
            when (c.responseCode) {
                304 -> return cached
                200 -> {
                    val version = "v1:" + (c.getHeaderField("ETag")?.let { "etag:$it" } ?: c.getHeaderField("Last-Modified")?.let { "lm:$it" } ?: "none")
                    ZipInputStream(Http.body(c)).use { zip ->
                        while (true) {
                            val e = zip.nextEntry ?: break
                            if (e.name == "index-v1.json") return parseV1(zip, version)
                        }
                    }
                    throw FileNotFoundException("$base/index-v1.jar has no index-v1.json")
                }
                404, 403, 410 -> return null
                else -> throw Http.StatusException(c.responseCode, "$base/index-v1.jar: HTTP ${c.responseCode}")
            }
        } finally {
            c.disconnect()
        }
    }

    /**
     * [cached] brought up to date by the diff that [entry] (entry.json) offers from its version;
     * null when there's none (the copy is older than the diffs kept) or it can't be used, and the
     * whole index is needed.
     */
    fun viaDiff(base: String, entry: JSONObject, cached: RepoIndex): RepoIndex? {
        if (!cached.version.startsWith("v2:")) return null
        val diff = entry.optJSONObject("diffs")?.optJSONObject(cached.version.removePrefix("v2:")) ?: return null
        val version = "v2:" + entry.getLong("timestamp")
        return try {
            download(base, diff, version) { applyV2Diff(it, cached, version) }
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null
        }
    }

    /**
     * Downloads the file [file] describes in entry.json ("name", "sha256") and reads it with [read].
     * Its SHA-256 must match when it is the [version] entry.json is at. The servers behind a
     * repository's address aren't always in step: one can still have an older index (or diff to
     * it) than entry.json says; that one is used as what it is, the version it says it is.
     */
    private fun download(base: String, file: JSONObject, version: String, read: (InputStream) -> RepoIndex): RepoIndex {
        val path = file.getString("name")
        val c = Http.open(base + "/" + path.trimStart('/'))
        try {
            if (c.responseCode != 200) throw Http.StatusException(c.responseCode, "$base$path: HTTP ${c.responseCode}")
            val digest = MessageDigest.getInstance("SHA-256")
            val idx = DigestInputStream(Http.body(c), digest).use { s ->
                // The rest (whitespace) too, for the SHA-256
                read(s).also { val buf = ByteArray(8192); while (s.read(buf) >= 0) Unit }
            }
            val expected = file.optString("sha256")
            val got = digest.digest().joinToString("") { "%02x".format(it) }
            if (idx.version == version && expected.isNotEmpty() && !expected.equals(got, ignoreCase = true)) {
                throw IOException("$base$path: SHA-256 doesn't match")
            }
            return idx
        } finally {
            c.disconnect()
        }
    }

    private fun RepoIndex.v2Timestamp(): Long = if (version.startsWith("v2:")) version.removePrefix("v2:").toLongOrNull() ?: 0 else 0

    /**
     * Reads index-v2.json as a stream: the big index of f-droid.org is never held in memory. Its
     * version is the timestamp it has, [version] if it has none.
     */
    fun parseV2(input: InputStream, version: String): RepoIndex = applyV2Diff(input, RepoIndex(null, version, emptyMap()), version)

    /**
     * Applies an index-v2 diff (a JSON merge patch, RFC 7386, of index-v2.json) to [base], read as a
     * stream. A whole index-v2.json is a diff from nothing, so this reads those too. Only the fields
     * kept in [AppMeta] are looked at; a field a diff sets to null is removed, a package set to null
     * is gone. The result's version is the timestamp the diff brings it to, [version] if it has none.
     */
    fun applyV2Diff(input: InputStream, base: RepoIndex, version: String): RepoIndex {
        val packages = HashMap(base.packages)
        var name = base.name
        var timestamp: Long? = null
        // Not closed: closing would close [input] before the rest of it is read for the SHA-256
        val r = JsonReader(InputStreamReader(input, Charsets.UTF_8))
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "repo" -> if (r.peek() != JsonToken.BEGIN_OBJECT) r.skipValue() else {
                    r.beginObject()
                    while (r.hasNext()) when (r.nextName()) {
                        "name" -> localized(r)?.let { name = it }
                        "timestamp" -> if (r.peek() == JsonToken.NUMBER) timestamp = r.nextLong() else r.skipValue()
                        else -> r.skipValue()
                    }
                    r.endObject()
                }
                "packages" -> if (r.peek() != JsonToken.BEGIN_OBJECT) r.skipValue() else {
                    r.beginObject()
                    while (r.hasNext()) {
                        val pkg = r.nextName()
                        if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); packages.remove(pkg); continue }
                        r.beginObject()
                        while (r.hasNext()) {
                            if (r.nextName() != "metadata") { r.skipValue(); continue }
                            if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); packages.remove(pkg); continue }
                            val m = MetaReader(packages[pkg] ?: AppMeta())
                            r.beginObject()
                            while (r.hasNext()) if (!m.read(r.nextName(), r)) r.skipValue()
                            r.endObject()
                            m.meta.let { if (it.isEmpty) packages.remove(pkg) else packages[pkg] = it }
                        }
                        r.endObject()
                    }
                    r.endObject()
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return RepoIndex(name, timestamp?.let { "v2:$it" } ?: version, packages)
    }

    /** Reads index-v1.json as a stream. */
    fun parseV1(input: InputStream, version: String): RepoIndex {
        val packages = HashMap<String, AppMeta>()
        var name: String? = null
        JsonReader(InputStreamReader(input, Charsets.UTF_8)).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "repo" -> {
                        r.beginObject()
                        while (r.hasNext()) if (r.nextName() == "name") name = stringOrNull(r) else r.skipValue()
                        r.endObject()
                    }
                    "apps" -> {
                        r.beginArray()
                        while (r.hasNext()) {
                            var pkg: String? = null
                            val m = MetaReader(AppMeta())
                            r.beginObject()
                            while (r.hasNext()) {
                                val key = r.nextName()
                                if (key == "packageName") pkg = stringOrNull(r) else if (!m.read(key, r)) r.skipValue()
                            }
                            r.endObject()
                            if (pkg != null && !m.meta.isEmpty) packages[pkg] = m.meta
                        }
                        r.endArray()
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
        }
        return RepoIndex(name, version, packages)
    }

    /**
     * Reads the [AppMeta] fields of an app's metadata over [meta], the same in both index versions
     * ("donate" is a list in v2, a string in v1). A null value removes the field.
     */
    private class MetaReader(var meta: AppMeta) {
        /** Reads [key]'s value if it's one of these; false leaves it to the caller to skip. */
        fun read(key: String, r: JsonReader): Boolean {
            meta = when (key) {
                "sourceCode" -> meta.copy(sourceCode = stringOrNull(r))
                "donate" -> meta.copy(donate = when (r.peek()) {
                    JsonToken.BEGIN_ARRAY -> buildList {
                        r.beginArray()
                        while (r.hasNext()) stringOrNull(r)?.let { add(it) }
                        r.endArray()
                    }
                    else -> listOfNotNull(stringOrNull(r))
                })
                "liberapay" -> meta.copy(liberapay = stringOrNull(r))
                "openCollective" -> meta.copy(openCollective = stringOrNull(r))
                "bitcoin" -> meta.copy(bitcoin = stringOrNull(r))
                "litecoin" -> meta.copy(litecoin = stringOrNull(r))
                else -> return false
            }
            return true
        }
    }

    private fun stringOrNull(r: JsonReader): String? =
        if (r.peek() == JsonToken.NULL) { r.nextNull(); null } else if (r.peek() == JsonToken.STRING) r.nextString() else { r.skipValue(); null }

    /** A localized text ({"en-US": "…", …}): English when there is, else the first. */
    private fun localized(r: JsonReader): String? {
        if (r.peek() != JsonToken.BEGIN_OBJECT) return stringOrNull(r)
        val all = LinkedHashMap<String, String>()
        r.beginObject()
        while (r.hasNext()) {
            val k = r.nextName()
            stringOrNull(r)?.let { all[k] = it }
        }
        r.endObject()
        return all["en-US"] ?: all["en"] ?: all.values.firstOrNull()
    }
}
