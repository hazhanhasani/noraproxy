package com.v2ray.ang.ui.main

/** A path in an untrusted .ovpn is a hint, never permission to read the path. */
internal class OpenAttachment private constructor(
    private val source: String, val kind: String, val fileName: String, private val line: Int, private val direction: String?
) {
    fun inline(contents: String): String {
        val value = contents.removePrefix("\uFEFF").replace("\r\n", "\n").trimEnd('\n')
        checkProfile(value.isNotEmpty() && value.none { it in "<>\r\u0000" }, "محتوای فایل پیوست معتبر نیست")
        val lines = source.lines().toMutableList()
        lines[line] = "<$kind>\n$value\n</$kind>" + (direction?.let { "\nkey-direction $it" } ?: "")
        val combined = lines.joinToString("\n")
        checkProfile(combined.encodeToByteArray().size <= TunnelProfiles.LIMIT, "حجم پروفایل کامل بیش از ۶۴ کیلوبایت است")
        return combined
    }

    companion object {
        private val reference = Regex("""(ca|cert|key|tls-auth|tls-crypt|tls-crypt-v2|extra-certs|auth-user-pass)[ \t]+(["']?)([a-zA-Z0-9._-]{1,128})\2(?:[ \t]+([01]))?""")
        fun next(text: String): OpenAttachment? {
            if (TunnelProfiles.detect(text) != TunnelKind.OPENVPN) return null
            var end: String? = null
            text.lineSequence().forEachIndexed { index, raw ->
                val line = raw.trim()
                if (end != null) {
                    if (line == end) end = null
                } else if (line.startsWith("<") && line.endsWith(">")) {
                    end = "</" + line.drop(1)
                } else {
                    val fields = reference.matchEntire(line)?.groupValues ?: return@forEachIndexed
                    if (fields[3] in listOf(".", "..") || (fields[4].isNotEmpty() && fields[1] != "tls-auth"))
                        return@forEachIndexed
                    return OpenAttachment(text, fields[1], fields[3], index, fields[4].ifEmpty { null })
                }
            }
            return null
        }
    }
}
