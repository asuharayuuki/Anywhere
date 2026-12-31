package app.anywhere.core.update

import app.anywhere.BuildConfig
import app.anywhere.core.proxy.SystemProxy
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.MalformedURLException
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest

class HttpStatusException(val code: Int) : IOException("HTTP $code")

/** Thrown when downloads must go through the proxy but Xray is not listening. */
class ProxyUnavailableException : IOException("proxy unavailable")

object Http {
    private const val CONNECT_TIMEOUT = 10_000
    private const val READ_TIMEOUT = 30_000
    private const val TEXT_LIMIT = 1 shl 20

    private fun open(url: String, proxyPort: Int?): HttpURLConnection {
        // NO_PROXY: a direct request must not follow the system http_proxy (our own Xray).
        val proxy = proxyPort?.let { Proxy(Proxy.Type.HTTP, InetSocketAddress(SystemProxy.HOST, it)) } ?: Proxy.NO_PROXY
        val conn = URL(url).openConnection(proxy) as? HttpURLConnection
            ?: throw MalformedURLException("Not an http(s) URL")
        return conn.apply {
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = READ_TIMEOUT
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Anywhere/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "application/json, text/plain, */*")
        }
    }

    private inline fun <T> request(url: String, proxyPort: Int?, setup: HttpURLConnection.() -> Unit = {}, body: (HttpURLConnection) -> T): T {
        val conn = open(url, proxyPort)
        try {
            conn.setup()
            val code = conn.responseCode
            if (code !in 200..299) throw HttpStatusException(code)
            return body(conn)
        } finally {
            conn.disconnect()
        }
    }

    fun getText(url: String, proxyPort: Int?): String = request(url, proxyPort) { conn ->
        conn.inputStream.use { input ->
            val bytes = input.readNBytesCompat(TEXT_LIMIT)
            String(bytes, Charsets.UTF_8)
        }
    }

    /** Reads the first bytes with a Range request. Returns what the server sent (up to 4 bytes). */
    fun head(url: String, proxyPort: Int?): ByteArray =
        request(url, proxyPort, setup = { setRequestProperty("Range", "bytes=0-3") }) { conn ->
            conn.inputStream.use { it.readNBytesCompat(4) }
        }

    /** Downloads to [dest]; returns its SHA-256. Cancellable between reads. */
    suspend fun download(url: String, proxyPort: Int?, dest: File, onProgress: (Float?) -> Unit): String {
        val conn = open(url, proxyPort)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw HttpStatusException(code)
            val total = conn.contentLengthLong
            val md = MessageDigest.getInstance("SHA-256")
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastReport = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        md.update(buf, 0, n)
                        done += n
                        if (done - lastReport >= 256 * 1024) {
                            lastReport = done
                            onProgress(if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null)
                        }
                    }
                }
            }
            return md.digest().toHex()
        } catch (e: Throwable) {
            dest.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
