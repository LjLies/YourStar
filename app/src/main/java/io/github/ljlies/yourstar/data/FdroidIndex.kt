// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONObject
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

/**
 * The part of an F-Droid repository's index that matters here: each package's source code URL.
 * [version] tells whether it changed: the index timestamp (index v2) or the ETag/Last-Modified of
 * index-v1.jar.
 */
data class RepoIndex(
    val name: String?,
    val version: String,
    /** packageName → source code URL. */
    val sources: Map<String, String>,
    /** packageName → ways to donate, for the apps that list some. */
    val donations: Map<String, List<DonationLink>> = emptyMap(),
) {
    fun toJson(): JSONObject = JSONObject().put("format", FORMAT).put("name", name).put("version", version).put("sources", JSONObject(sources))
        .put("donations", JSONObject().apply { donations.forEach { (k, v) -> put(k, DonationLink.listToJson(v)) } })

    companion object {
        /** Bumped when the cache holds more: an older cache is read again from the repository. */
        const val FORMAT = 2

        /** null for a cache in an older format. */
        fun fromJson(j: JSONObject): RepoIndex? {
            if (j.optInt("format") < FORMAT) return null
            val s = j.getJSONObject("sources")
            val d = j.optJSONObject("donations") ?: JSONObject()
            return RepoIndex(
                j.optString("name").takeIf { it.isNotEmpty() && !j.isNull("name") }, j.getString("version"),
                s.keys().asSequence().associateWith { s.getString(it) },
                d.keys().asSequence().associateWith { DonationLink.listFromJson(d.optJSONArray(it)) },
            )
        }
    }
}

/**
 * Downloads F-Droid indexes. Index v2 (entry.json, then index-v2.json) is read when the repository
 * has it, index v1 (index-v1.jar) otherwise. The signatures aren't checked: HTTPS protects the
 * download, and only source links are taken from it, never apps.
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
            val path = j.getJSONObject("index").getString("name")
            val c = Http.open(base + "/" + path.trimStart('/'))
            try {
                if (c.responseCode != 200) throw Http.StatusException(c.responseCode, "$base$path: HTTP ${c.responseCode}")
                return Http.body(c).use { parseV2(it, version) }
            } finally {
                c.disconnect()
            }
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

    /** Reads index-v2.json as a stream: the big index of f-droid.org is never held in memory. */
    fun parseV2(input: InputStream, version: String): RepoIndex {
        val sources = HashMap<String, String>()
        val donations = HashMap<String, List<DonationLink>>()
        var name: String? = null
        JsonReader(InputStreamReader(input, Charsets.UTF_8)).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "repo" -> {
                        r.beginObject()
                        while (r.hasNext()) if (r.nextName() == "name") name = localized(r) else r.skipValue()
                        r.endObject()
                    }
                    "packages" -> {
                        r.beginObject()
                        while (r.hasNext()) {
                            val pkg = r.nextName()
                            r.beginObject()
                            while (r.hasNext()) {
                                if (r.nextName() != "metadata") { r.skipValue(); continue }
                                val d = DonationFields()
                                r.beginObject()
                                while (r.hasNext()) {
                                    val key = r.nextName()
                                    if (key == "sourceCode") stringOrNull(r)?.let { if (it.isNotBlank()) sources[pkg] = it.trim() }
                                    else if (!d.read(key, r)) r.skipValue()
                                }
                                r.endObject()
                                d.links().takeIf { it.isNotEmpty() }?.let { donations[pkg] = it }
                            }
                            r.endObject()
                        }
                        r.endObject()
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
        }
        return RepoIndex(name, version, sources, donations)
    }

    /** Reads index-v1.json as a stream. */
    fun parseV1(input: InputStream, version: String): RepoIndex {
        val sources = HashMap<String, String>()
        val donations = HashMap<String, List<DonationLink>>()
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
                            var source: String? = null
                            val d = DonationFields()
                            r.beginObject()
                            while (r.hasNext()) {
                                when (val key = r.nextName()) {
                                    "packageName" -> pkg = stringOrNull(r)
                                    "sourceCode" -> source = stringOrNull(r)
                                    else -> if (!d.read(key, r)) r.skipValue()
                                }
                            }
                            r.endObject()
                            if (pkg != null && !source.isNullOrBlank()) sources[pkg] = source.trim()
                            if (pkg != null) d.links().takeIf { it.isNotEmpty() }?.let { donations[pkg] = it }
                        }
                        r.endArray()
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
        }
        return RepoIndex(name, version, sources, donations)
    }

    /** The donation fields of an app's metadata, the same in both index versions ("donate" is a list in v2, a string in v1). */
    private class DonationFields {
        val donate = ArrayList<String>()
        var liberapay: String? = null
        var openCollective: String? = null
        var bitcoin: String? = null
        var litecoin: String? = null

        /** Reads [key]'s value if it's one of these; false leaves it to the caller to skip. */
        fun read(key: String, r: JsonReader): Boolean {
            when (key) {
                "donate" -> if (r.peek() == JsonToken.BEGIN_ARRAY) {
                    r.beginArray()
                    while (r.hasNext()) stringOrNull(r)?.let { donate += it }
                    r.endArray()
                } else {
                    stringOrNull(r)?.let { donate += it }
                }
                "liberapay" -> liberapay = stringOrNull(r)
                "openCollective" -> openCollective = stringOrNull(r)
                "bitcoin" -> bitcoin = stringOrNull(r)
                "litecoin" -> litecoin = stringOrNull(r)
                else -> return false
            }
            return true
        }

        fun links() = Donations.fromFdroid(donate, liberapay, openCollective, bitcoin, litecoin)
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
