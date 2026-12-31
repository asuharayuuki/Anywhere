package app.anywhere

import app.anywhere.core.backend.ExecResult
import app.anywhere.core.backend.PrivilegedSession
import app.anywhere.core.xray.XrayOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Records the scripts XrayOps sends, without running them. */
private class RecordingSession(private val out: String = "") : PrivilegedSession {
    val scripts = ArrayList<String>()
    override fun exec(script: String): ExecResult {
        scripts += script
        return ExecResult(0, out, "")
    }

    override fun put(src: File, remotePath: String) = true
    override fun close() = Unit
}

class XrayOpsTest {
    private fun record(out: String = "", block: (XrayOps) -> Unit): List<String> {
        val s = RecordingSession(out)
        block(XrayOps(s, File(".")))
        System.getenv("ANYWHERE_DUMP_SCRIPTS")?.let { dir ->
            s.scripts.forEachIndexed { i, text -> File(dir, "script-${System.nanoTime()}-$i.sh").writeText(text) }
        }
        return s.scripts
    }

    @Test
    fun statusParsesFlags() {
        val s = RecordingSession("bin\nconfig\ngeoip\nrunning")
        val r = XrayOps(s, File(".")).status()
        assertTrue(r.bin && r.config && r.geoip && r.running)
        assertFalse(r.geosite)
    }

    @Test
    fun scriptsKeepShellVariables() {
        val status = record { it.status() }.single()
        assertTrue(status.contains("B=/data/local/tmp/xray/xray"))
        assertTrue(status.contains("head -c \${#B} /proc/\$p/cmdline"))
        assertTrue(status.contains("[ -x /data/local/tmp/xray/xray ] && echo bin"))

        val start = record { it.start() }.single()
        assertTrue(start.contains("XRAY_LOCATION_ASSET=/data/local/tmp/xray setsid nohup /data/local/tmp/xray/xray run -c /data/local/tmp/xray/config.json </dev/null >>/data/local/tmp/xray/xray.log 2>&1 &"))
        assertTrue(start.contains("chown 2000:2000 xray.log"))

        val stop = record { it.stop() }.single()
        assertTrue(stop.contains("kill -TERM \$P"))
        assertTrue(stop.contains("i=\$((i+1))"))
    }

    @Test
    fun trimLogKeepsTheShellSubstitution() {
        assertEquals(
            "[ \"\$(stat -c %s /data/local/tmp/xray/xray.log 2>/dev/null || echo 0)\" -gt 5242880 ] && : > /data/local/tmp/xray/xray.log; true",
            record { it.trimLog() }.single(),
        )
    }

    @Test
    fun proxyCommands() {
        assertEquals("settings put global http_proxy 127.0.0.1:2080", record { it.setProxy(2080) }.single())
        assertEquals("settings put global http_proxy :0", record { it.clearProxy() }.single())
    }

    @Test
    fun installGoesThroughPart() {
        val scripts = record { it.install(File("x"), "geoip.dat", "600") }
        assertEquals(1, scripts.size)
        assertTrue(scripts[0].startsWith("chmod 600 /data/local/tmp/xray/geoip.dat.part && {"))
        assertTrue(scripts[0].endsWith("mv -f /data/local/tmp/xray/geoip.dat.part /data/local/tmp/xray/geoip.dat"))
    }
}
