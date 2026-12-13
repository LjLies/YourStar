// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream

/** Index, Obtainium and matching: Robolectric for android.util.JsonReader and org.json. */
@RunWith(RobolectricTestRunner::class)
class SourcesTest {
    private fun stream(s: String) = ByteArrayInputStream(s.toByteArray())

    @Test fun indexV2() {
        val json = """
            {"repo": {"name": {"en-US": "LjL-Droid"}, "address": "https://x/repo", "timestamp": 1},
             "packages": {
               "io.github.ljlies.checklater": {"metadata": {"added": 1, "categories": ["A"], "sourceCode": "https://github.com/LjLies/CheckLater",
                   "name": {"en-US": "CheckLater"}, "screenshots": {"phone": {"en-US": [{"name": "/a.png"}]}}},
                 "versions": {"abc": {"manifest": {"versionCode": 3}}}},
               "no.source": {"metadata": {"name": {"en-US": "x"}}, "versions": {}},
               "null.source": {"metadata": {"sourceCode": null}}
             }}
        """.trimIndent()
        val idx = FdroidIndex.parseV2(stream(json), "v2:1")
        assertEquals("LjL-Droid", idx.name)
        assertEquals(mapOf("io.github.ljlies.checklater" to "https://github.com/LjLies/CheckLater"), idx.sources)
    }

    @Test fun indexV1() {
        val json = """
            {"repo": {"name": "DNS66", "timestamp": 1}, "requests": {"install": [], "uninstall": []},
             "apps": [{"packageName": "org.jak_linux.dns66", "sourceCode": "https://github.com/julian-klode/dns66", "localized": {"en-US": {"name": "DNS66"}}},
                      {"packageName": "x.y", "sourceCode": ""}],
             "packages": {"org.jak_linux.dns66": [{"versionCode": 1}]}}
        """.trimIndent()
        val idx = FdroidIndex.parseV1(stream(json), "v1:none")
        assertEquals("DNS66", idx.name)
        assertEquals(mapOf("org.jak_linux.dns66" to "https://github.com/julian-klode/dns66"), idx.sources)
        // And it survives the cache
        assertEquals(idx, RepoIndex.fromJson(idx.toJson()))
    }

    @Test fun indexV2Diff() {
        val old = FdroidIndex.parseV2(stream("""
            {"repo": {"name": {"en-US": "Repo"}},
             "packages": {
               "same": {"metadata": {"sourceCode": "https://a/same", "liberapay": "same"}},
               "moved": {"metadata": {"sourceCode": "https://a/old", "donate": ["https://ko-fi.com/x"]}},
               "gone": {"metadata": {"sourceCode": "https://a/gone"}},
               "dropped": {"metadata": {"sourceCode": "https://a/dropped", "liberapay": "d"}}
             }}
        """.trimIndent()), "v2:1")
        // Only what changed: a new source keeps the donation, a package goes, a field goes, one arrives
        val diff = """
            {"repo": {"timestamp": 2},
             "packages": {
               "same": {"metadata": {"lastUpdated": 2}, "versions": {"x": null}},
               "moved": {"metadata": {"sourceCode": "https://a/new"}},
               "gone": null,
               "dropped": {"metadata": {"liberapay": null}},
               "new": {"metadata": {"sourceCode": "https://a/new2", "donate": ["https://liberapay.com/n"], "name": {"en-US": "N"}}}
             }}
        """.trimIndent()
        // The version is the one the diff says it brings to
        val idx = FdroidIndex.applyV2Diff(stream(diff), old, "v2:9")
        assertEquals("v2:2", idx.version)
        assertEquals("Repo", idx.name)
        assertEquals(
            mapOf("same" to "https://a/same", "moved" to "https://a/new", "dropped" to "https://a/dropped", "new" to "https://a/new2"),
            idx.sources,
        )
        assertEquals(listOf("https://ko-fi.com/x"), idx.donations.getValue("moved").map { it.url })
        assertEquals(listOf("https://liberapay.com/same"), idx.donations.getValue("same").map { it.url })
        assertNull(idx.donations["dropped"])
        // The old copy is untouched, and the new one survives the cache
        assertEquals("https://a/old", old.sources["moved"])
        assertEquals(idx, RepoIndex.fromJson(idx.toJson()))
    }

    @Test fun olderCachesAreReadAgain() {
        assertNull(RepoIndex.fromJson(org.json.JSONObject("""{"format": 2, "name": "x", "version": "v2:1", "sources": {}, "donations": {}}""")))
    }

    @Test fun repoAddresses() {
        assertEquals("https://example.org/fdroid/repo", FdroidIndex.normalizeAddress("fdroidrepos://example.org/fdroid/repo?fingerprint=AB12"))
        assertEquals("https://ljlies.github.io/LjL-Droid/repo", FdroidIndex.normalizeAddress("https://fdroid.link/#https://ljlies.github.io/LjL-Droid/repo?fingerprint=A5"))
        assertEquals("https://f-droid.org/repo", FdroidIndex.normalizeAddress("f-droid.org/repo/"))
    }

    @Test fun obtainium() {
        val export = """
            {"schemaVersion": 2, "exportedAt": "x", "appVersion": "1",
             "apps": [
               {"id": "dev.imranr.obtainium", "url": "https://github.com/ImranR98/Obtainium", "author": "ImranR98", "name": "Obtainium", "additionalSettings": "{}"},
               {"id": "org.example.fd", "url": "https://f-droid.org/packages/org.example.fd", "name": "From F-Droid"},
               {"id": "org.example.cb", "url": "https://codeberg.org/someone/thing", "name": "Codeberg"},
               {"id": "org.example.sh", "url": "https://git.sr.ht/~someone/thing", "name": "SourceHut"},
               {"id": "org.example.site", "url": "https://example.org/download", "name": "Website"}
             ], "settings": null}
        """.trimIndent()
        assertEquals(
            mapOf(
                "dev.imranr.obtainium" to "https://github.com/ImranR98/Obtainium",
                "org.example.cb" to "https://codeberg.org/someone/thing",
                "org.example.sh" to "https://git.sr.ht/~someone/thing",
            ),
            Obtainium.parse(export),
        )
    }

    @Test fun packageGuesses() {
        assertEquals(listOf("ljlies/earthping"), PackageGuess.candidates("io.github.ljlies.earthping").map { it.path })
        // A build flavour at the end isn't the likeliest name
        assertEquals("user/myapp", PackageGuess.candidates("io.github.user.myapp.debug").first().path)
        assertEquals(listOf("user/my_app", "user/my-app"), PackageGuess.candidates("com.github.user.my_app").map { it.path })
        assertEquals(Forge.GITEA, PackageGuess.candidates("org.codeberg.someone.thing").single().forge)
        assertTrue(PackageGuess.candidates("org.fdroid.fdroid").isEmpty())
        assertTrue(PackageGuess.candidates("io.github.user").isEmpty())
    }

    @Test fun matching() {
        val installed = listOf(
            InstalledApp("a.fdroid", "A", false, "org.fdroid.fdroid"),
            InstalledApp("b.both", "B", false, null),
            InstalledApp("c.obtainium", "C", false, "dev.imranr.obtainium"),
            InstalledApp("d.none", "D", false, null),
            InstalledApp("e.system", "E", true, null),
            InstalledApp("f.system.foss", "F", true, null),
            InstalledApp("g.manual", "G", false, null),
        )
        val existing = listOf(
            AppRecord("b.both", "B old", repoUrl = "https://github.com/x/b", origin = Origin(Origin.Kind.FDROID, "Izzy"), status = Status.STARRED),
            AppRecord("g.manual", "G", repoUrl = "https://github.com/me/g", origin = Origin(Origin.Kind.MANUAL)),
            AppRecord("gone.decided", "Gone", installed = true, repoUrl = "https://github.com/x/gone", status = Status.SKIPPED),
            AppRecord("gone.nothing", "Gone2", installed = true),
        )
        val indexes = listOf(
            "F-Droid" to mapOf("a.fdroid" to "https://github.com/x/a", "b.both" to "https://github.com/X/B", "f.system.foss" to "https://gitlab.com/x/f", "g.manual" to "https://github.com/other/g"),
            "Izzy" to mapOf("b.both" to "https://github.com/y/b"),
        )
        val out = Matcher.merge(existing, installed, indexes, mapOf("c.obtainium" to "https://github.com/x/c", "a.fdroid" to "https://github.com/z/a")).associateBy { it.pkg }

        assertEquals("https://github.com/x/a", out["a.fdroid"]!!.repoUrl)
        assertEquals(Origin(Origin.Kind.FDROID, "F-Droid"), out["a.fdroid"]!!.origin)
        // Same repository (case aside): the address stays, the decision too
        assertEquals("https://github.com/x/b", out["b.both"]!!.repoUrl)
        assertEquals(Status.STARRED, out["b.both"]!!.status)
        assertEquals("B", out["b.both"]!!.label)
        assertEquals(Origin(Origin.Kind.OBTAINIUM), out["c.obtainium"]!!.origin)
        assertNull(out["d.none"]!!.repoUrl)
        assertNull(out["e.system"])
        assertEquals("https://gitlab.com/x/f", out["f.system.foss"]!!.repoUrl)
        assertEquals("https://github.com/me/g", out["g.manual"]!!.repoUrl)
        assertEquals(false, out["gone.decided"]!!.installed)
        assertNull(out["gone.nothing"])
    }

    @Test fun unreadableIndexKeepsItsAddresses() {
        val existing = listOf(AppRecord("a", "A", repoUrl = "https://github.com/x/a", origin = Origin(Origin.Kind.FDROID, "Izzy")))
        val installed = listOf(InstalledApp("a", "A", false, null))
        assertEquals("https://github.com/x/a", Matcher.merge(existing, installed, emptyList(), emptyMap(), setOf("Izzy")).single().repoUrl)
        assertNull(Matcher.merge(existing, installed, emptyList(), emptyMap()).single().repoUrl)
    }

    @Test fun recordsSurviveSaving() {
        val r = AppRecord(
            "p", "P", installed = false, installer = "org.fdroid.fdroid", repoUrl = "https://github.com/a/b",
            origin = Origin(Origin.Kind.FDROID, "F-Droid"), status = Status.STARRED, byHand = true, decidedAt = 5,
            guessed = true, description = "d", stars = 12, archived = true, starredByMe = true, infoAt = 9,
        )
        assertEquals(r, AppRecord.fromJson(r.toJson()))
        val bare = AppRecord("q", "Q")
        assertEquals(bare, AppRecord.fromJson(bare.toJson()))
    }

    @Test fun tokenCardCutoff() {
        fun app(i: Int, host: String) = AppRecord("p$i", "P$i", repoUrl = "https://$host/o/r$i")
        // 5 GitLab apps out of 20: suggested
        val apps = (0 until 15).map { app(it, "github.com") } + (15 until 20).map { app(it, "gitlab.com") }
        val s = io.github.ljlies.yourstar.UiState(apps = apps, tokenHosts = setOf("github.com"))
        assertEquals("gitlab.com", s.tokenSuggestion(emptySet()))
        // Closed: never again
        assertNull(s.tokenSuggestion(setOf("gitlab.com")))
        // 4 apps: not worth a card
        assertNull(s.copy(apps = apps.drop(1).take(14) + apps.takeLast(4)).tokenSuggestion(emptySet()))
        // 5 apps but under a tenth of the queue
        val big = (0 until 60).map { app(it, "github.com") } + (60 until 65).map { app(it, "gitlab.com") }
        assertNull(s.copy(apps = big).tokenSuggestion(emptySet()))
        // Sites with no API never get one
        assertNull(s.copy(apps = (0 until 10).map { app(it, "git.sr.ht") }).tokenSuggestion(emptySet()))
    }

    @Test fun newDefaultReposJoinOldLists() {
        val archive = "https://f-droid.org/archive"
        val old = FdroidRepo.DEFAULTS.filter { it.address != archive }
        // An install from before: the archive goes in right after IzzyOnDroid
        val added = FdroidRepoStore.addNewDefaults(old, FdroidRepoStore.FIRST_DEFAULTS)
        assertEquals(FdroidRepo.DEFAULTS.map { it.address }, added.map { it.address })
        // IzzyOnDroid removed: after F-Droid, still not before it
        val noIzzy = old.filter { "izzysoft" !in it.address }
        assertEquals(listOf("https://f-droid.org/repo", archive), FdroidRepoStore.addNewDefaults(noIzzy, FdroidRepoStore.FIRST_DEFAULTS).take(2).map { it.address })
        // Offered and removed: stays removed
        assertEquals(old, FdroidRepoStore.addNewDefaults(old, FdroidRepo.DEFAULTS.map { it.address }.toSet()))
    }
}
