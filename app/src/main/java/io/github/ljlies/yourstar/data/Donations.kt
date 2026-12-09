// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/**
 * A way to support an app: a web page, or a payment URI (bitcoin:…, litecoin:…) that opens a
 * wallet app with the address filled in, as F-Droid does. [label] names the platform.
 */
data class DonationLink(val label: String, val url: String) {
    val isPaymentUri: Boolean get() = !url.startsWith("http://") && !url.startsWith("https://")

    /** For a payment URI: the address alone, to copy when no wallet app takes it. */
    val address: String get() = url.substringAfter(':').substringBefore('?')

    fun toJson(): JSONObject = JSONObject().put("label", label).put("url", url)

    companion object {
        fun fromJson(j: JSONObject) = DonationLink(j.getString("label"), j.getString("url"))

        fun listToJson(list: List<DonationLink>) = JSONArray(list.map { it.toJson() })
        fun listFromJson(a: JSONArray?): List<DonationLink> =
            if (a == null) emptyList() else (0 until a.length()).map { fromJson(a.getJSONObject(it)) }
    }
}

/** Donation links from the places projects list them. */
object Donations {
    /** From an F-Droid index's metadata (index v1 and v2 use the same names). */
    fun fromFdroid(donate: List<String>, liberapay: String?, openCollective: String?, bitcoin: String?, litecoin: String?): List<DonationLink> = buildList {
        donate.filter { it.startsWith("http") }.forEach { add(DonationLink(labelForUrl(it), it)) }
        liberapay?.takeIf { it.isNotBlank() }?.let { add(DonationLink("Liberapay", "https://liberapay.com/${it.trim()}")) }
        openCollective?.takeIf { it.isNotBlank() }?.let { add(DonationLink("Open Collective", "https://opencollective.com/${it.trim()}")) }
        bitcoin?.takeIf { it.isNotBlank() }?.let { add(DonationLink("Bitcoin", "bitcoin:${it.trim()}")) }
        litecoin?.takeIf { it.isNotBlank() }?.let { add(DonationLink("Litecoin", "litecoin:${it.trim()}")) }
    }.distinctBy { it.url }

    /**
     * GitHub's FUNDING.yml, the file behind a repository's Sponsor button (used on other sites
     * too). The pages each platform's name leads to are the ones GitHub links to, as collected by
     * git-pkgs/forge's funding package (MIT).
     */
    fun fromFundingYml(text: String): List<DonationLink> {
        val out = ArrayList<DonationLink>()
        var listKey: String? = null
        for (raw in text.lines()) {
            val line = stripComment(raw)
            if (line.isBlank()) continue
            val item = Regex("^\\s*-\\s*(.+)$").find(line)
            if (item != null && listKey != null) {
                addFunding(out, listKey, unquote(item.groupValues[1]))
                continue
            }
            val kv = Regex("^([A-Za-z_]+)\\s*:\\s*(.*)$").find(line.trim()) ?: continue
            val key = kv.groupValues[1].lowercase()
            val value = kv.groupValues[2].trim()
            listKey = null
            when {
                value.isEmpty() -> listKey = key // a list on the following lines
                value.startsWith("[") -> splitInline(value.removePrefix("[").removeSuffix("]")).forEach { addFunding(out, key, unquote(it)) }
                else -> addFunding(out, key, unquote(value))
            }
        }
        return out.distinctBy { it.url }
    }

    private fun addFunding(out: MutableList<DonationLink>, key: String, value: String) {
        if (value.isBlank() || value == "null" || value == "~") return
        if (key == "custom") {
            if (value.startsWith("http://") || value.startsWith("https://")) out += DonationLink(labelForUrl(value), value)
            return
        }
        val (label, base) = PLATFORMS[key] ?: return
        out += DonationLink(label, base + value)
    }

    private val PLATFORMS = mapOf(
        "github" to ("GitHub Sponsors" to "https://github.com/sponsors/"),
        "patreon" to ("Patreon" to "https://www.patreon.com/"),
        "open_collective" to ("Open Collective" to "https://opencollective.com/"),
        "ko_fi" to ("Ko-fi" to "https://ko-fi.com/"),
        "tidelift" to ("Tidelift" to "https://tidelift.com/funding/github/"),
        "community_bridge" to ("LFX Mentorship" to "https://funding.communitybridge.org/projects/"),
        "liberapay" to ("Liberapay" to "https://liberapay.com/"),
        "issuehunt" to ("IssueHunt" to "https://issuehunt.io/r/"),
        "lfx_crowdfunding" to ("LFX Crowdfunding" to "https://crowdfunding.lfx.linuxfoundation.org/projects/"),
        "polar" to ("Polar" to "https://polar.sh/"),
        "buy_me_a_coffee" to ("Buy Me a Coffee" to "https://www.buymeacoffee.com/"),
        "thanks_dev" to ("thanks.dev" to "https://thanks.dev/"),
        "otechie" to ("Otechie" to "https://otechie.com/"),
    )

    /** A # starts a comment only at the start or after a space (URLs can contain #). */
    private fun stripComment(line: String): String {
        var quote: Char? = null
        for (i in line.indices) {
            val c = line[i]
            if (quote != null) { if (c == quote) quote = null; continue }
            if (c == '\'' || c == '"') quote = c
            else if (c == '#' && (i == 0 || line[i - 1].isWhitespace())) return line.substring(0, i)
        }
        return line
    }

    private fun splitInline(s: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        for (c in s) {
            when {
                quote != null -> { if (c == quote) quote = null; cur.append(c) }
                c == '\'' || c == '"' -> { quote = c; cur.append(c) }
                c == ',' -> { out += cur.toString(); cur.clear() }
                else -> cur.append(c)
            }
        }
        out += cur.toString()
        return out.map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun unquote(s: String): String {
        val t = s.trim()
        return if (t.length >= 2 && (t[0] == '"' || t[0] == '\'') && t.last() == t[0]) t.substring(1, t.length - 1) else t
    }

    /**
     * funding.json (fundingjson.org): the payment channels that are web pages. Bank transfers and
     * the like need more than a link, so they're left out.
     */
    fun fromFundingJson(text: String): List<DonationLink> {
        val channels = runCatching { JSONObject(text).getJSONObject("funding").getJSONArray("channels") }.getOrNull() ?: return emptyList()
        return (0 until channels.length()).mapNotNull { i ->
            val c = channels.optJSONObject(i) ?: return@mapNotNull null
            val url = c.optString("address")
            if (!url.startsWith("https://") && !url.startsWith("http://")) return@mapNotNull null
            DonationLink(labelForUrl(url), url)
        }.distinctBy { it.url }
    }

    /** A readable name for a donation page: the platform's, or its site. */
    fun labelForUrl(url: String): String {
        val host = runCatching { URI(url).host }.getOrNull()?.lowercase()?.removePrefix("www.") ?: return url
        return KNOWN_HOSTS[host] ?: when {
            host == "github.com" && url.contains("/sponsors/") -> "GitHub Sponsors"
            else -> host
        }
    }

    private val KNOWN_HOSTS = mapOf(
        "liberapay.com" to "Liberapay", "opencollective.com" to "Open Collective", "ko-fi.com" to "Ko-fi",
        "patreon.com" to "Patreon", "paypal.me" to "PayPal", "paypal.com" to "PayPal", "buymeacoffee.com" to "Buy Me a Coffee",
        "polar.sh" to "Polar", "thanks.dev" to "thanks.dev", "tidelift.com" to "Tidelift", "issuehunt.io" to "IssueHunt",
        "donate.stripe.com" to "Stripe", "buy.stripe.com" to "Stripe", "flattr.com" to "Flattr",
    )
}
