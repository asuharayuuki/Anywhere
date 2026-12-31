package app.anywhere.core.xray

import app.anywhere.core.backend.ExecResult
import app.anywhere.core.backend.PrivilegedSession
import java.io.File
import java.io.IOException

data class RemoteStatus(
    val bin: Boolean,
    val config: Boolean,
    val geosite: Boolean,
    val geoip: Boolean,
    val running: Boolean,
)

/**
 * Everything done in /data/local/tmp/xray, through one privileged session.
 * File names are constants; nothing from the user reaches a script.
 */
class XrayOps(private val s: PrivilegedSession, private val stageDir: File) {
    companion object {
        const val DIR = "/data/local/tmp/xray"
        const val BIN = "$DIR/xray"
        const val CONFIG = "config.json"
        const val TEST_CONFIG = "config.test.json"
        const val VERSIONS = "versions.json"
        const val LOG = "xray.log"
        private const val LOG_LIMIT = 5 * 1024 * 1024
        private const val LABEL = "u:object_r:shell_data_file:s0"

        /** Prints the pids of Xray processes started from BIN. */
        private const val PIDS = $$"""
B=$$BIN
pids() {
  for p in $(pidof xray 2>/dev/null); do
    [ "$(head -c ${#B} /proc/$p/cmdline 2>/dev/null)" = "$B" ] && echo $p
  done
}
"""

        /** shell:shell ownership and the shell data label, so either backend can use the file. */
        private fun own(path: String) =
            "chown 2000:2000 $path 2>/dev/null; chcon $LABEL $path 2>/dev/null; true"
    }

    fun ensureDir(): Boolean =
        s.exec("mkdir -p $DIR && chmod 700 $DIR && { ${own(DIR)}; }").ok

    fun status(): RemoteStatus {
        val out = s.exec(
            PIDS + $$"""
[ -x $$BIN ] && echo bin
[ -f $$DIR/$$CONFIG ] && echo config
[ -f $$DIR/geosite.dat ] && echo geosite
[ -f $$DIR/geoip.dat ] && echo geoip
[ -n "$(pids)" ] && echo running
true
""",
        ).out.lines().map { it.trim() }.toSet()
        return RemoteStatus(
            bin = "bin" in out,
            config = "config" in out,
            geosite = "geosite" in out,
            geoip = "geoip" in out,
            running = "running" in out,
        )
    }

    /** Starts Xray in its own session. It keeps running until [stop]. */
    fun start(): ExecResult = s.exec(
        $$"""
cd $$DIR || exit 10
: > $$LOG
chmod 600 $$LOG
$${own(LOG)}
XRAY_LOCATION_ASSET=$$DIR setsid nohup $$BIN run -c $$DIR/$$CONFIG </dev/null >>$$DIR/$$LOG 2>&1 &
exit 0
""",
    )

    /** SIGTERM, then SIGKILL after 3 seconds. True when no Xray from BIN is left. */
    fun stop(): Boolean = s.exec(
        PIDS + """
P=${'$'}(pids)
[ -z "${'$'}P" ] && exit 0
kill -TERM ${'$'}P 2>/dev/null
i=0
while [ ${'$'}i -lt 30 ]; do
  [ -z "${'$'}(pids)" ] && exit 0
  sleep 0.1
  i=${'$'}((i+1))
done
kill -KILL ${'$'}(pids) 2>/dev/null
sleep 0.2
[ -z "${'$'}(pids)" ]
""",
    ).ok

    fun setProxy(port: Int): Boolean = s.exec("settings put global http_proxy 127.0.0.1:$port").ok

    fun clearProxy(): Boolean = s.exec("settings put global http_proxy :0").ok

    /** First line of `xray version`, or null. */
    fun xrayVersion(): String? = s.exec("$BIN version 2>&1").takeIf { it.ok }?.out?.lineSequence()?.firstOrNull()

    fun read(name: String): String? = s.exec("cat $DIR/$name 2>/dev/null").takeIf { it.ok }?.out

    fun sha256(name: String): String? =
        s.exec("sha256sum $DIR/$name 2>/dev/null").takeIf { it.ok }?.out?.trim()?.substringBefore(' ')
            ?.takeIf { it.length == 64 }

    fun logTail(): String = s.exec("tail -n 20 $DIR/$LOG 2>/dev/null").out

    /** Empties the log once it is over 5 MB. Xray appends to it, so it goes on from the start. */
    fun trimLog() {
        s.exec("[ \"$(stat -c %s $DIR/$LOG 2>/dev/null || echo 0)\" -gt $LOG_LIMIT ] && : > $DIR/$LOG; true")
    }

    fun remove(name: String) {
        s.exec("rm -f $DIR/$name")
    }

    /** Copies [src] to [name] through a .part file, then sets mode and ownership and moves it in place. */
    fun install(src: File, name: String, mode: String): Boolean {
        val part = "$DIR/$name.part"
        if (!s.put(src, part)) {
            s.exec("rm -f $part")
            return false
        }
        val ok = s.exec("chmod $mode $part && { ${own(part)}; } && mv -f $part $DIR/$name").ok
        if (!ok) s.exec("rm -f $part")
        return ok
    }

    fun writeText(name: String, text: String, mode: String = "600"): Boolean {
        var f: File? = null
        return try {
            f = File.createTempFile("text", null, stageDir.apply { mkdirs() })
            f.writeText(text)
            install(f, name, mode)
        } catch (_: IOException) {
            false // For example, the storage is full.
        } finally {
            f?.delete()
        }
    }

    /**
     * Installs an Xray binary: places it as xray.new, checks that `xray.new version` runs on
     * this device, then replaces xray. A running Xray keeps its old binary until reconnected.
     */
    fun installXray(binary: File): Boolean {
        if (!install(binary, "xray.new", "700")) return false
        val v = s.exec("$DIR/xray.new version 2>&1")
        if (!v.ok || !v.out.trimStart().startsWith("Xray")) {
            remove("xray.new")
            return false
        }
        return s.exec("mv -f $DIR/xray.new $BIN").ok
    }

    /** Runs `xray run -test` on a config file in DIR. */
    fun testConfig(name: String): ExecResult =
        s.exec("cd $DIR && XRAY_LOCATION_ASSET=$DIR $BIN run -test -c $DIR/$name 2>&1")

    fun move(from: String, to: String): Boolean = s.exec("mv -f $DIR/$from $DIR/$to").ok

    /** Writes the default config if there is none. */
    fun ensureConfig(): Boolean {
        if (s.exec("[ -f $DIR/$CONFIG ]").ok) return true
        return writeText(CONFIG, ConfigTemplate.DEFAULT)
    }

    fun grantSecureSettings(packageName: String): Boolean =
        s.exec("pm grant $packageName android.permission.WRITE_SECURE_SETTINGS").ok
}
