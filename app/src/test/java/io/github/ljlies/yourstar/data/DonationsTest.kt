// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream

@RunWith(RobolectricTestRunner::class)
class DonationsTest {
    @Test fun newPipesFundingYml() {
        // As it is in TeamNewPipe/NewPipe
        val links = Donations.fromFundingYml("liberapay: TeamNewPipe\ncustom: 'https://newpipe.net/donate/'\n")
        assertEquals(
            listOf(DonationLink("Liberapay", "https://liberapay.com/TeamNewPipe"), DonationLink("newpipe.net", "https://newpipe.net/donate/")),
            links,
        )
    }

    @Test fun fundingYmlForms() {
        val yml = """
            # These are supported funding model platforms
            github: [octocat, "surftocat"] # two sponsored developers
            patreon: octocat
            open_collective: # Replace with a single Open Collective username
            ko_fi: ~
            tidelift: npm/octo-package
            custom:
              - "https://www.paypal.me/octocat"
              - https://octocat.com/#donate
        """.trimIndent()
        assertEquals(
            listOf(
                "https://github.com/sponsors/octocat", "https://github.com/sponsors/surftocat", "https://www.patreon.com/octocat",
                "https://tidelift.com/funding/github/npm/octo-package", "https://www.paypal.me/octocat", "https://octocat.com/#donate",
            ),
            Donations.fromFundingYml(yml).map { it.url },
        )
        assertEquals("PayPal", Donations.fromFundingYml("custom: [\"https://www.paypal.me/x\"]").single().label)
    }

    @Test fun fundingJson() {
        // The shape of openssl/openssl's funding.json
        val json = """
            {"version": "v1.0.0", "entity": {}, "projects": [],
             "funding": {"channels": [
               {"guid": "mybank", "type": "bank", "description": "Will accept direct bank transfers."},
               {"guid": "github", "type": "payment-provider", "address": "https://github.com/sponsors/openssl", "description": "…"}
             ], "plans": []}}
        """.trimIndent()
        assertEquals(listOf(DonationLink("GitHub Sponsors", "https://github.com/sponsors/openssl")), Donations.fromFundingJson(json))
        assertTrue(Donations.fromFundingJson("not json").isEmpty())
    }

    @Test fun fdroidFieldsInBothIndexVersions() {
        val v2 = """{"packages": {"a.b": {"metadata": {"sourceCode": "https://github.com/x/y", "donate": ["https://ko-fi.com/pipepipe"],
            "liberapay": "pipepipe", "bitcoin": "12SL5VgtjozKTXMgpX7w4MjKvvcFAHbTks"}}}}"""
        val d2 = FdroidIndex.parseV2(ByteArrayInputStream(v2.toByteArray()), "v2:1").donations.getValue("a.b")
        assertEquals(
            listOf(
                DonationLink("Ko-fi", "https://ko-fi.com/pipepipe"), DonationLink("Liberapay", "https://liberapay.com/pipepipe"),
                DonationLink("Bitcoin", "bitcoin:12SL5VgtjozKTXMgpX7w4MjKvvcFAHbTks"),
            ),
            d2,
        )
        assertTrue(d2.last().isPaymentUri)
        assertEquals("12SL5VgtjozKTXMgpX7w4MjKvvcFAHbTks", d2.last().address)
        val v1 = """{"apps": [{"packageName": "c.d", "sourceCode": "https://github.com/x/z", "donate": "https://example.org/donate",
            "litecoin": "LZ742wp3KD7Jhan1KFA44U85my3KZ53Fb3", "openCollective": "octo"}]}"""
        val idx = FdroidIndex.parseV1(ByteArrayInputStream(v1.toByteArray()), "v1:none")
        assertEquals(
            listOf("https://example.org/donate", "https://opencollective.com/octo", "litecoin:LZ742wp3KD7Jhan1KFA44U85my3KZ53Fb3"),
            idx.donations.getValue("c.d").map { it.url },
        )
        // And they survive the cache
        assertEquals(idx, RepoIndex.fromJson(idx.toJson()))
    }
}
