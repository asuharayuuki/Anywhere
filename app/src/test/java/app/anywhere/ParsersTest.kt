package app.anywhere

import app.anywhere.core.update.Arch
import app.anywhere.core.update.ChecksumFormat
import app.anywhere.core.update.Checksums
import app.anywhere.core.update.Component
import app.anywhere.core.update.Http
import app.anywhere.core.update.UrlKind
import app.anywhere.core.update.UrlTemplate
import app.anywhere.core.update.VersionResponse
import app.anywhere.core.update.XrayVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.MalformedURLException

class ParsersTest {
    // Copied from Xray-android-arm64-v8a.zip.dgst of v26.11.9.
    private val dgst = """
        MD5= 2e6eba61e5901bf311d4d3b417da1e49
        SHA1= 6775bf3a00820f09ab54e319d52c56a3359dc19c
        SHA2-256= edcefc25b9b3195b11e18624c8269a969d6aabc39c6298a9a5ab29de15d46f3b
        SHA2-512= a13f8ba670b3ab996e12022a5ee723a87b1b0fb205d6f3ad2b50dec4d421bf59212b05c22eef4ecb4f4f9aee3b530086ab10e63595b307dbb542f4e3290743f1
    """.trimIndent()

    // Copied from geosite.dat.sha256sum of 202612182203.
    private val sha256sum = "c2ca0b42b2589dc224db3c9d7edc98c724b27e728b54207866a0689383b3a174  geosite.dat\n"

    @Test
    fun dgst() {
        assertEquals("edcefc25b9b3195b11e18624c8269a969d6aabc39c6298a9a5ab29de15d46f3b", Checksums.parse(ChecksumFormat.DGST, dgst))
        assertNull(Checksums.parse(ChecksumFormat.DGST, sha256sum))
    }

    @Test
    fun sha256sum() {
        assertEquals("c2ca0b42b2589dc224db3c9d7edc98c724b27e728b54207866a0689383b3a174", Checksums.parse(ChecksumFormat.SHA256SUM, sha256sum))
        assertNull(Checksums.parse(ChecksumFormat.SHA256SUM, dgst))
        assertNull(Checksums.parse(ChecksumFormat.SHA256SUM, "<html>not found</html>"))
    }

    @Test
    fun pastedHash() {
        val bare = "C2CA0B42B2589DC224DB3C9D7EDC98C724B27E728B54207866A0689383B3A174"
        assertEquals(bare.lowercase(), Checksums.parseAny(bare))
        assertEquals("edcefc25b9b3195b11e18624c8269a969d6aabc39c6298a9a5ab29de15d46f3b", Checksums.parseAny(dgst))
        assertNull(Checksums.parseAny("abc"))
    }

    @Test
    fun versionResponse() {
        assertEquals("v26.11.9", VersionResponse.parse("""{"url":"x","tag_name":"v26.11.9","name":"Xray-core v26.11.9"}"""))
        assertEquals("202612182203", VersionResponse.parse("\n  202612182203\nsecond line\n"))
        assertNull(VersionResponse.parse("""{"message":"Not Found"}"""))
        assertNull(VersionResponse.parse("""[{"tag_name":"v1"}]"""))
        assertNull(VersionResponse.parse("<!DOCTYPE html><html></html>"))
        assertNull(VersionResponse.parse("   "))
        assertNull(VersionResponse.parse("two words"))
        assertTrue(VersionResponse.same("v26.11.9", "26.11.9"))
        assertFalse(VersionResponse.same("26.11.9", "26.11.8"))
    }

    @Test
    fun xrayVersion() {
        assertEquals("26.11.9", XrayVersion.parse("Xray 26.11.9 (Xray, Penetrates Everything.) 1a2b3c4 (go1.25.4 android/arm64)"))
        assertNull(XrayVersion.parse("sh: xray: not found"))
        assertNull(XrayVersion.parse(null))
    }

    @Test
    fun templates() {
        val url = Component.XRAY.defaultUrl(UrlKind.DOWNLOAD)
        assertEquals(
            "https://github.com/XTLS/Xray-core/releases/download/v26.11.9/Xray-android-arm64-v8a.zip",
            UrlTemplate.expand(url, "v26.11.9", arch = Arch.forAbi("arm64-v8a")),
        )
        assertEquals(
            "https://github.com/XTLS/Xray-core/releases/download/v26.11.9/Xray-android-arm64-v8a.zip.dgst",
            UrlTemplate.expand(Component.XRAY.defaultUrl(UrlKind.CHECKSUM), "v26.11.9", arch = "android-arm64-v8a"),
        )
        assertEquals(
            "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/download/202612182203/geoip.dat.sha256sum",
            UrlTemplate.expand(Component.GEOIP.defaultUrl(UrlKind.CHECKSUM), "202612182203", arch = "android-arm64-v8a"),
        )
        assertEquals("https://m.example/x.zip", UrlTemplate.expand(" https://m.example/x.zip ", null, arch = "android-arm64-v8a"))
        assertTrue(runCatching { UrlTemplate.expand(url, null, arch = "android-arm64-v8a") }.isFailure)
    }

    @Test
    fun onlyHttpUrls() {
        for (url in listOf("file:///etc/hosts", "ftp://m.example/x")) {
            assertTrue(url, runCatching { Http.getText(url, null) }.exceptionOrNull() is MalformedURLException)
        }
    }

    @Test
    fun arch() {
        assertEquals("android-arm64-v8a", Arch.forAbi("arm64-v8a"))
        assertEquals("android-amd64", Arch.forAbi("x86_64"))
        assertEquals("linux-arm32-v7a", Arch.forAbi("armeabi-v7a"))
        assertEquals("linux-32", Arch.forAbi("x86"))
    }
}
