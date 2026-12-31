package app.anywhere.core.xray

object ConfigTemplate {
    /**
     * No geosite:/geoip: rules, so it works before the geo files are installed. "access": "none"
     * because Xray otherwise logs every connection to its output, which goes to xray.log.
     */
    const val DEFAULT = """{
  "log": {
    "access": "none",
    "loglevel": "warning"
  },
  "inbounds": [
    {
      "tag": "in",
      "listen": "127.0.0.1",
      "port": 2080,
      "protocol": "mixed"
    }
  ],
  "outbounds": [
    {
      "tag": "direct",
      "protocol": "freedom"
    }
  ]
}
"""
}
