package com.freeclaudecode.proxy

import android.content.Context
import java.io.File

/** Listen address resolved from the .env file. */
data class ListenAddress(val host: String, val port: Int) {
    /** URL a client on this phone uses (0.0.0.0 is reachable locally as 127.0.0.1). */
    val localUrl: String
        get() = "http://${if (host == "0.0.0.0") "127.0.0.1" else host}:$port"
}

/** Owns the proxy's .env file in app-private storage. */
class EnvConfig(private val context: Context) {
    val file: File = File(context.filesDir, ".env")

    /** Returns the .env text, creating it from the bundled template on first use. */
    fun read(): String {
        if (!file.isFile) write(defaultContent())
        return file.readText(Charsets.UTF_8)
    }

    fun write(content: String) {
        val tmp = File(file.parentFile, ".env.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun reset(): String = defaultContent().also(::write)

    fun listenAddress(): ListenAddress {
        val values = parse(read())
        val host = values["HOST"]?.takeIf { it.isNotBlank() } ?: DEFAULT_HOST
        val port = values["PORT"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_PORT
        return ListenAddress(host, port)
    }

    private fun defaultContent(): String {
        val template = context.assets.open(TEMPLATE_ASSET).bufferedReader().use { it.readText() }
        val body = template.replace(
            Regex("""(?m)^MESSAGING_PLATFORM=.*$"""),
            """MESSAGING_PLATFORM="none"""",
        )
        return ANDROID_HEADER + body
    }

    companion object {
        private const val TEMPLATE_ASSET = "env.example"
        private const val DEFAULT_HOST = "127.0.0.1"
        private const val DEFAULT_PORT = 8082

        private val ANDROID_HEADER = """
            |# ===== Android app =====
            |# 127.0.0.1 = only apps on this phone (e.g. Claude Code in Termux) can connect.
            |# 0.0.0.0   = other devices on your Wi-Fi can connect too; then also set
            |#             ANTHROPIC_AUTH_TOKEN below so strangers cannot use your keys.
            |# Discord/Telegram bots are not available on Android (they need the claude CLI).
            |HOST="$DEFAULT_HOST"
            |PORT=$DEFAULT_PORT
            |
            |
        """.trimMargin()

        private val LINE = Regex("""^\s*(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$""")

        /** Minimal dotenv reader for the keys the app itself needs (HOST, PORT). */
        fun parse(text: String): Map<String, String> = buildMap {
            text.lineSequence().forEach { raw ->
                if (raw.trimStart().startsWith("#")) return@forEach
                val match = LINE.matchEntire(raw) ?: return@forEach
                val (key, rawValue) = match.destructured
                put(key, unquote(rawValue))
            }
        }

        private fun unquote(value: String): String {
            if (value.length >= 2 && value.first() == value.last() && value.first() in "\"'") {
                return value.substring(1, value.length - 1)
            }
            return value.substringBefore(" #").trim()
        }
    }
}
