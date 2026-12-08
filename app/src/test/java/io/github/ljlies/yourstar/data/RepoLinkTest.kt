// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepoLinkTest {
    private fun p(url: String, forgeOf: (String) -> Forge? = { null }) = RepoLink.parse(url, forgeOf)

    @Test fun github() {
        assertEquals(RepoLink("github.com", "LjLies/CheckLater", Forge.GITHUB), p("https://github.com/LjLies/CheckLater"))
        assertEquals("TeamNewPipe/NewPipe", p("https://github.com/TeamNewPipe/NewPipe.git")!!.path)
        assertEquals("owner/repo", p("http://www.github.com/owner/repo/tree/master/app/src?x=1#y")!!.path)
        assertEquals("owner/repo", p("git@github.com:owner/repo.git")!!.path)
        assertEquals("owner/repo", p("github.com/owner/repo/")!!.path)
    }

    @Test fun githubUserPageIsNotARepository() {
        assertEquals(Forge.OTHER, p("https://github.com/someone")!!.forge)
    }

    @Test fun gitlabWithSubgroups() {
        val l = p("https://gitlab.com/group/sub/project/-/tree/main/app")!!
        assertEquals(Forge.GITLAB, l.forge)
        assertEquals("group/sub/project", l.path)
        assertEquals("group/project", p("https://invent.kde.org/group/project/tree/master")!!.path)
        assertEquals("fdroid/fdroidclient", p("https://gitlab.com/fdroid/fdroidclient.git")!!.path)
    }

    @Test fun gitea() {
        val l = p("https://codeberg.org/someone/app/src/branch/main/README.md")!!
        assertEquals(RepoLink("codeberg.org", "someone/app", Forge.GITEA), l)
        assertEquals("https://codeberg.org/someone/app", l.webUrl)
    }

    @Test fun unknownHostsAskAndOtherwiseOnlyLink() {
        assertEquals(Forge.OTHER, p("https://git.sr.ht/~user/app")!!.forge)
        assertEquals("~user/app", p("https://git.sr.ht/~user/app")!!.path)
        assertEquals(Forge.OTHER, p("https://git.example.org/a/b")!!.forge)
        assertEquals(Forge.GITEA, p("https://git.example.org/a/b/src/branch/x") { if (it == "git.example.org") Forge.GITEA else null }!!.forge)
        assertEquals("a/b", p("https://git.example.org/a/b/src/branch/x") { Forge.GITEA }!!.path)
    }

    @Test fun notUrls() {
        assertNull(p(""))
        assertNull(p("mailto:someone@example.org"))
        assertNull(p("not a url"))
    }
}
