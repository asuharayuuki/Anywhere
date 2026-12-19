package app.anywhere.core.xray

object ConfigTemplate {
    /** No geosite:/geoip: rules, so it works before the geo files are installed. */
    const val DEFAULT = """{
  "log": {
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
