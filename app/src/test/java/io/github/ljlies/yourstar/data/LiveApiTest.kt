// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Against the real servers, read-only (no token: nothing is starred). Only with -Plive=true:
 * it needs the network, and the servers can change.
 */
@RunWith(RobolectricTestRunner::class)
class LiveApiTest {
    @Before fun live() = assumeTrue(System.getProperty("live") == "true")

    @Test fun indexV2() {
        val idx = FdroidIndex.fetch("https://ljlies.github.io/LjL-Droid/repo", null)
        assertTrue(idx.version.startsWith("v2:"))
        assertEquals("https://github.com/LjLies/CheckLater", idx.sources["io.github.ljlies.checklater"])
        // Unchanged: the cached copy comes back without downloading the index again
        assertTrue(FdroidIndex.fetch("https://ljlies.github.io/LjL-Droid/repo", idx) === idx)
    }

    /**
     * A diff applied to the current index changes nothing (a merge patch applied twice is the same
     * as once), so the oldest diff each repository offers must bring a copy labelled with its
     * version to exactly the current index: that shows the diff is found, downloaded, checked and
     * read, and that it holds everything needed.
     */
    @Test fun indexV2Diffs() {
        for (base in listOf("https://apt.izzysoft.de/fdroid/repo", "https://f-droid.org/repo")) {
            val entry = org.json.JSONObject(Http.request("$base/entry.json").body)
            val version = "v2:" + entry.getLong("timestamp")
            val oldest = entry.getJSONObject("diffs").keys().asSequence().minOf { it.toLong() }
            // A server still on an older index can answer: that copy is labelled as what it is, and tried again
            val (full, updated) = (1..5).asSequence().map {
                FdroidIndex.fetch(base, null).let { f -> f to FdroidIndex.viaDiff(base, entry, f.copy(version = "v2:$oldest")) }
            }.firstOrNull { (f, u) -> f.version == version && u?.version == version } ?: error("$base: never at $version")
            assertEquals(base, full, updated)
        }
    }

    @Test fun indexV1() {
        val idx = FdroidIndex.fetch("https://jak-linux.org/fdroid/repo", null)
        assertTrue(idx.version.startsWith("v1:"))
        assertTrue(idx.sources["org.jak_linux.dns66"]!!.contains("github.com/julian-klode/dns66"))
    }

    @Test fun indexWithoutRepoInTheAddress() {
        assertTrue(FdroidIndex.fetch("https://fdroid.typeblog.net", null).sources.isNotEmpty())
    }

    @Test fun bigIndexes() {
        for (address in listOf("https://f-droid.org/repo", "https://apt.izzysoft.de/fdroid/repo")) {
            val t = System.currentTimeMillis()
            val idx = FdroidIndex.fetch(address, null)
            println("$address: ${idx.sources.size} apps with source code, ${System.currentTimeMillis() - t} ms")
            assertTrue(idx.sources.size > 1000)
        }
    }

    @Test fun defaultRepositories() {
        for (r in FdroidRepo.DEFAULTS) {
            val result = runCatching { FdroidIndex.fetch(r.address, null) }
            println("${r.name}: " + result.fold({ "${it.sources.size} apps (${it.version.take(3)})" }, { "FAILED $it" }))
        }
    }

    @Test fun gitlabInfo() {
        val info = GitLab.info(RepoLink.parse("https://gitlab.com/fdroid/fdroidclient")!!, null)
        assertEquals("fdroid/fdroidclient", info.canonical.path)
        assertTrue(info.stars!! > 100)
    }

    @Test fun giteaInfo() {
        val info = Gitea.info(RepoLink.parse("https://codeberg.org/forgejo/forgejo")!!, null)
        assertEquals("forgejo/forgejo", info.canonical.path)
        assertTrue(info.stars!! > 100)
    }

    @Test fun githubInfo() {
        // GitHub's API may be out of reach where these tests run: then say so, don't fail
        val r = runCatching { GitHub.info(RepoLink.parse("https://github.com/TeamNewPipe/NewPipe")!!, null) }
        println("GitHub: $r")
        r.getOrNull()?.let { assertEquals("TeamNewPipe/NewPipe", it.canonical.path) }
    }

    @Test fun detection() {
        assertEquals(Forge.GITEA, ForgeDetector.detect("codeberg.org"))
        assertEquals(Forge.GITLAB, ForgeDetector.detect("gitlab.gnome.org"))
        assertEquals(Forge.OTHER, ForgeDetector.detect("f-droid.org"))
    }

    @Test fun fundingFiles() {
        // NewPipe keeps .github/FUNDING.yml on GitHub; Forgejo and F-Droid's client have none, which reads as nothing
        val newPipe = RepoFiles.donations(RepoLink.parse("https://github.com/TeamNewPipe/NewPipe")!!)
        assertTrue(newPipe.any { it.url == "https://liberapay.com/TeamNewPipe" })
        println("Codeberg forgejo/forgejo: " + RepoFiles.donations(RepoLink.parse("https://codeberg.org/forgejo/forgejo")!!))
        println("GitLab fdroid/fdroidclient: " + RepoFiles.donations(RepoLink.parse("https://gitlab.com/fdroid/fdroidclient")!!))
        assertTrue(RepoFiles.read(RepoLink.parse("https://codeberg.org/forgejo/forgejo")!!, "README.md")!!.isNotEmpty())
        assertTrue(RepoFiles.read(RepoLink.parse("https://gitlab.com/fdroid/fdroidclient")!!, "README.md")!!.isNotEmpty())
    }
}
