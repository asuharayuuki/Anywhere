package app.anywhere.core.xray

import app.anywhere.R
import app.anywhere.core.Msg
import app.anywhere.core.Sessions
import app.anywhere.core.state.Controller

sealed interface SaveResult {
    data class Ok(val tested: Boolean, val nonLoopback: Boolean) : SaveResult
    data class Fail(val msg: Msg) : SaveResult
}

object ConfigStore {
    /** The config text; the default is written first if there is none. Null without a backend. */
    suspend fun load(): String? = Sessions.withOps { ops ->
        ops.ensureDir()
        ops.ensureConfig()
        ops.read(XrayOps.CONFIG)
    }

    /**
     * Checks JSON and the inbound, writes config.test.json and runs `xray run -test` on it.
     * With [commit], moves it over config.json once it passes.
     */
    suspend fun check(text: String, commit: Boolean): SaveResult {
        val inspection = ConfigInspector.inspect(text)
        inspection.error?.let { return SaveResult.Fail(Msg(Controller.configErrorMessage(it))) }

        return Sessions.withOps { ops ->
            if (!ops.ensureDir() || !ops.writeText(XrayOps.TEST_CONFIG, text)) {
                return@withOps SaveResult.Fail(Msg(R.string.msg_install_failed))
            }
            val hasXray = ops.status().bin
            if (hasXray) {
                val test = ops.testConfig(XrayOps.TEST_CONFIG)
                if (!test.ok) {
                    ops.remove(XrayOps.TEST_CONFIG)
                    val reason = test.out.lines().lastOrNull { it.isNotBlank() }?.trim().orEmpty()
                    return@withOps SaveResult.Fail(Msg(R.string.msg_config_test_failed, reason))
                }
            }
            if (commit) {
                if (!ops.move(XrayOps.TEST_CONFIG, XrayOps.CONFIG)) {
                    return@withOps SaveResult.Fail(Msg(R.string.msg_install_failed))
                }
            } else {
                ops.remove(XrayOps.TEST_CONFIG)
            }
            SaveResult.Ok(tested = hasXray, nonLoopback = inspection.nonLoopback)
        } ?: SaveResult.Fail(Msg(R.string.status_no_permission))
    }
}
