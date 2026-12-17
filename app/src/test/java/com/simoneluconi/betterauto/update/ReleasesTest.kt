package com.simoneluconi.betterauto.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasesTest {
    private fun release(tag: String, apk: String? = "BetterAuto-${tag.removePrefix("v")}.apk", draft: Boolean = false, prerelease: Boolean = true) =
        """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"assets":[""" +
            (apk?.let { """{"name":"$it","size":1234,"browser_download_url":"https://github.com/o/r/releases/download/$tag/$it"}""" } ?: "") +
            "]}"

    @Test
    fun theNewestAboveOursIsPickedWhateverTheOrder() {
        val json = "[${release("v0.4.17")},${release("v0.4.19")},${release("v0.4.18")}]"
        val found = Releases.newest(json, "0.4.17")!!
        assertEquals("0.4.19", found.version)
        assertEquals("https://github.com/o/r/releases/download/v0.4.19/BetterAuto-0.4.19.apk", found.apkUrl)
        assertEquals(1234, found.apkSize)
    }

    @Test
    fun theApkSha256IsTakenFromGitHubsDigest() {
        val hex = "AB".repeat(32)
        val json = """[{"tag_name":"v0.5.0","assets":[{"name":"BetterAuto-0.5.0.apk","size":9,"digest":"sha256:$hex",""" +
            """"browser_download_url":"https://github.com/o/r/releases/download/v0.5.0/BetterAuto-0.5.0.apk"}]}]"""
        assertEquals("ab".repeat(32), Releases.newest(json, "0.4.18")!!.apkSha256)
        // None listed (older uploads), or a kind we don't read: no checksum, the signing key still decides
        assertNull(Releases.newest("[${release("v0.5.0")}]", "0.4.18")!!.apkSha256)
        assertNull(Releases.sha256Of("sha512:$hex"))
        assertNull(Releases.sha256Of("sha256:abc"))
        assertNull(Releases.sha256Of(""))
    }

    @Test
    fun nothingNewerMeansNull() {
        assertNull(Releases.newest("[${release("v0.4.17")},${release("v0.4.16")}]", "0.4.17"))
        assertNull(Releases.newest("[]", "0.4.17"))
    }

    @Test
    fun draftsReleasesWithoutAnApkAndOddTagsAreSkipped() {
        val json = "[${release("v0.5.0", draft = true)},${release("v0.4.20", apk = null)},${release("nightly")},${release("v0.4.18", prerelease = true)}]"
        assertEquals("0.4.18", Releases.newest(json, "0.4.17")!!.version)
        // An asset that isn't an APK doesn't count
        assertNull(Releases.newest("[${release("v0.4.18", apk = "notes.txt")}]", "0.4.17"))
    }

    @Test
    fun versionsCompareByTheirNumbers() {
        assertTrue(Releases.compare("0.4.10", "0.4.9") > 0)
        assertTrue(Releases.compare("1.0.0", "0.99.99") > 0)
        assertEquals(0, Releases.compare("0.4.17", "0.4.17"))
        assertEquals("1.2.3", Releases.versionOf("v1.2.3"))
        assertEquals("1.2.3", Releases.versionOf("1.2.3"))
        assertNull(Releases.versionOf("v1.2"))
        assertNull(Releases.versionOf("v1.2.3-beta"))
    }

    @Test
    fun aRepositoryIsReadFromItsNameOrItsAddress() {
        assertEquals("someone/BetterAuto", Releases.repositoryOf("someone/BetterAuto"))
        assertEquals("someone/BetterAuto", Releases.repositoryOf(" https://github.com/someone/BetterAuto "))
        assertEquals("someone/BetterAuto", Releases.repositoryOf("https://github.com/someone/BetterAuto.git"))
        assertEquals("someone/BetterAuto", Releases.repositoryOf("github.com/someone/BetterAuto/releases"))
        assertEquals("some-one/Better.Auto_2", Releases.repositoryOf("some-one/Better.Auto_2"))
        assertNull(Releases.repositoryOf("BetterAuto"))
        assertNull(Releases.repositoryOf("someone/Better Auto"))
        assertNull(Releases.repositoryOf("a/b/c"))
        assertNull(Releases.repositoryOf("https://example.com/someone/BetterAuto"))
        assertNull(Releases.repositoryOf("../.."))
        assertNull(Releases.repositoryOf(""))
    }
}
