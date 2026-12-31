package app.anywhere.core.update

import app.anywhere.R
import app.anywhere.core.Msg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.MalformedURLException

sealed interface UrlCheck {
    data class Ok(val detail: String? = null) : UrlCheck
    data class Skipped(val msg: Msg) : UrlCheck
    data class Fail(val msg: Msg) : UrlCheck
}

/**
 * Tries the three URLs of a component the way an update would use them, so the user knows
 * before relying on them whether they work from this network.
 */
object UrlValidator {
    suspend fun validate(c: Component, check: String, download: String, checksum: String): Map<UrlKind, UrlCheck> =
        withContext(Dispatchers.IO) {
            val proxy = try {
                Updates.proxyPort(false)
            } catch (_: ProxyUnavailableException) {
                val f = UrlCheck.Fail(Msg(R.string.msg_not_connected))
                return@withContext UrlKind.entries.associateWith { f }
            }

            var tag: String? = null
            val checkResult = when {
                check.isBlank() -> UrlCheck.Skipped(Msg(R.string.url_skipped_check))
                UrlTemplate.needsTag(check) -> UrlCheck.Fail(Msg(R.string.url_fail_tag_in_check))
                else -> attempt {
                    Updates.fetchTag(check, proxy)?.let {
                        tag = it
                        UrlCheck.Ok(it)
                    } ?: UrlCheck.Fail(Msg(R.string.url_fail_format))
                }
            }

            val downloadResult = when {
                download.isBlank() -> UrlCheck.Fail(Msg(R.string.url_download_required))
                UrlTemplate.needsTag(download) && tag == null -> UrlCheck.Fail(Msg(R.string.url_fail_needs_tag))
                else -> attempt {
                    val head = Http.head(UrlTemplate.expand(download, tag), proxy)
                    val zipOk = c != Component.XRAY ||
                        (head.size >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte())
                    if (zipOk) UrlCheck.Ok() else UrlCheck.Fail(Msg(R.string.url_fail_not_zip))
                }
            }

            val checksumResult = when {
                checksum.isBlank() -> UrlCheck.Skipped(Msg(R.string.url_skipped_checksum))
                UrlTemplate.needsTag(checksum) && tag == null -> UrlCheck.Fail(Msg(R.string.url_fail_needs_tag))
                else -> attempt {
                    Checksums.parse(c.checksumFormat, Http.getText(UrlTemplate.expand(checksum, tag), proxy))
                        ?.let { UrlCheck.Ok(it.take(8)) }
                        ?: UrlCheck.Fail(Msg(R.string.url_fail_format))
                }
            }

            mapOf(
                UrlKind.CHECK to checkResult,
                UrlKind.DOWNLOAD to downloadResult,
                UrlKind.CHECKSUM to checksumResult,
            )
        }

    private inline fun attempt(block: () -> UrlCheck): UrlCheck = try {
        block()
    } catch (e: HttpStatusException) {
        UrlCheck.Fail(Msg(R.string.url_fail_http, e.code))
    } catch (_: MalformedURLException) {
        UrlCheck.Fail(Msg(R.string.url_fail_format))
    } catch (_: IOException) {
        UrlCheck.Fail(Msg(R.string.url_fail_unreachable))
    } catch (_: IllegalArgumentException) {
        UrlCheck.Fail(Msg(R.string.url_fail_format))
    }
}
