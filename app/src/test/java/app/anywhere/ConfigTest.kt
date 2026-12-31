package app.anywhere

import app.anywhere.core.backend.DenyReason
import app.anywhere.core.state.Status
import app.anywhere.core.state.StatusRules
import app.anywhere.core.xray.ConfigError
import app.anywhere.core.xray.ConfigInspector
import app.anywhere.core.xray.ConfigTemplate
import app.anywhere.core.xray.JsonText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigTest {
    @Test
    fun template() {
        val i = ConfigInspector.inspect(ConfigTemplate.DEFAULT)
        assertNull(i.error)
        assertEquals(2080, i.port)
        assertFalse(i.nonLoopback)
        assertFalse(i.needsGeosite)
        assertFalse(i.needsGeoip)
    }

    @Test
    fun picksFirstReachableMixedOrHttp() {
        val text = """
            {"inbounds":[
              {"protocol":"socks","listen":"127.0.0.1","port":1080},
              {"protocol":"http","listen":"192.168.1.2","port":8080},
              {"protocol":"HTTP","listen":"127.0.0.1","port":"3128"}
            ],
            "routing":{"rules":[{"domain":["geosite:cn"],"outboundTag":"direct"}]}}
        """.trimIndent()
        val i = ConfigInspector.inspect(text)
        assertNull(i.error)
        assertEquals(3128, i.port)
        assertTrue(i.needsGeosite)
        assertFalse(i.needsGeoip)
    }

    @Test
    fun wildcardListenWorksButWarns() {
        val i = ConfigInspector.inspect("""{"inbounds":[{"protocol":"mixed","port":2080}]}""")
        assertEquals(2080, i.port)
        assertTrue(i.nonLoopback)
    }

    @Test
    fun otherLoopbackAddressIsNotReachable() {
        val i = ConfigInspector.inspect("""{"inbounds":[{"protocol":"http","listen":"127.0.0.2","port":2080}]}""")
        assertEquals(ConfigError.NO_INBOUND, i.error)
    }

    @Test
    fun findsGeoRulesInKeysAndValues() {
        val inbounds = """"inbounds":[{"protocol":"http","listen":"127.0.0.1","port":2080}]"""
        val i = ConfigInspector.inspect("""{$inbounds,"dns":{"hosts":{"geosite:ads":"127.0.0.1"}},"routing":{"rules":[{"ip":["!geoip:cn"]}]}}""")
        assertTrue(i.needsGeosite)
        assertTrue(i.needsGeoip)
    }

    @Test
    fun errors() {
        assertEquals(ConfigError.SYNTAX, ConfigInspector.inspect("{ not json").error)
        assertEquals(ConfigError.SYNTAX, ConfigInspector.inspect("[]").error)
        assertEquals(ConfigError.NO_INBOUND, ConfigInspector.inspect("{}").error)
        assertEquals(ConfigError.BAD_PORT, ConfigInspector.inspect("""{"inbounds":[{"protocol":"mixed","listen":"127.0.0.1","port":"1000-2000"}]}""").error)
        assertEquals(ConfigError.BAD_PORT, ConfigInspector.inspect("""{"inbounds":[{"protocol":"mixed","listen":"127.0.0.1","port":70000}]}""").error)
    }

    @Test
    fun formatKeepsStrings() {
        val src = """{"a":{"b":[1,2,{}],"c":"x, {y}: \"z\""},"d":[]}"""
        val expected = """
            {
              "a": {
                "b": [
                  1,
                  2,
                  {}
                ],
                "c": "x, {y}: \"z\""
              },
              "d": []
            }

        """.trimIndent()
        assertEquals(expected, JsonText.format(src))
        assertEquals(expected, JsonText.format(expected))
        assertNull(JsonText.format("{ // comment\n}"))
    }

    @Test
    fun tokens() {
        val kinds = JsonText.tokens("""{"k": "v", "n": -1.5e3, "b": true}""").map { it.kind }
        assertEquals(
            listOf(
                JsonText.Kind.KEY, JsonText.Kind.STRING,
                JsonText.Kind.KEY, JsonText.Kind.NUMBER,
                JsonText.Kind.KEY, JsonText.Kind.LITERAL,
            ),
            kinds,
        )
    }

    @Test
    fun statusRules() {
        val ep = "127.0.0.1:2080"
        assertEquals(Status.Connected, StatusRules.derive(running = true, bin = true, proxy = ep, port = 2080))
        assertEquals(Status.Disconnected, StatusRules.derive(running = false, bin = true, proxy = null, port = 2080))
        assertEquals(Status.Error01, StatusRules.derive(running = false, bin = true, proxy = ep, port = 2080))
        assertEquals(Status.Error01, StatusRules.derive(running = false, bin = false, proxy = ep, port = 2080))
        assertEquals(Status.Error10, StatusRules.derive(running = true, bin = true, proxy = null, port = 2080))
        assertEquals(Status.Error10, StatusRules.derive(running = true, bin = true, proxy = "10.0.0.1:3128", port = 2080))
        assertEquals(Status.NotInstalled, StatusRules.derive(running = false, bin = false, proxy = null, port = 2080))

        assertEquals(Status.Error01, StatusRules.withoutBackend(DenyReason.ROOT_DENIED, ep, listening = false))
        assertEquals(Status.NoPermission(DenyReason.ROOT_DENIED), StatusRules.withoutBackend(DenyReason.ROOT_DENIED, ep, listening = true))
        assertEquals(Status.NoPermission(DenyReason.ROOT_DENIED), StatusRules.withoutBackend(DenyReason.ROOT_DENIED, null, listening = false))
    }
}
