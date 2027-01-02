package com.jsquared.zaudio.platform.diagnostics

class DiagnosticsBuffer(private val maxLines: Int = 500) {
    private val lock = Any()
    private val lines = ArrayDeque<String>(maxLines.coerceAtLeast(16))

    fun append(line: String) {
        val sanitized = redact(line)
        synchronized(lock) {
            if (lines.size >= maxLines) {
                lines.removeFirst()
            }
            lines.addLast(sanitized)
        }
    }

    fun snapshot(): List<String> = synchronized(lock) { lines.toList() }

    fun clear() = synchronized(lock) { lines.clear() }

    companion object {
        private val BEARER = Regex("""(?i)\bBearer\s+[A-Za-z0-9\-._~+/]+=*""")
        private val AUTH_HEADER = Regex("""(?im)^(Authorization\s*:\s*).+$""")
        private val SENSITIVE_KV =
            Regex("""(?i)\b(password|apiToken|refreshToken|accessToken)\s*[:=]\s*([^\s,;]+)""")
        private val OIDC_CODE = Regex("""(?i)([?&]code=)[^&\s]+""")
        private val QUERY_SECRET = Regex("""(?i)([?&](?:token|key|api[_-]?key|secret)=)[^&\s#]+""")
        private val URL_USER_INFO = Regex("""(?i)(://)[^/\s:@]+:[^/\s@]+@""")

        fun redact(input: String): String {
            var out = input
            out = out.replace(AUTH_HEADER, "$1<redacted>")
            out = out.replace(BEARER, "Bearer <redacted>")
            out = out.replace(SENSITIVE_KV) { match ->
                "${match.groupValues[1]}=<redacted>"
            }
            out = out.replace(OIDC_CODE, "$1<redacted>")
            // Track and image links carry the sign-in token in the query string.
            out = out.replace(QUERY_SECRET, "$1<redacted>")
            out = out.replace(URL_USER_INFO, "$1<redacted>@")
            return out
        }
    }
}
