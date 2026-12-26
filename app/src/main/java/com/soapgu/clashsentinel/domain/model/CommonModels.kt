package com.soapgu.clashsentinel.domain.model

/**
 * 严格校验 IPv4 地址（四段 0..255，拒绝空段或前导零歧义）。
 */
object Ipv4Validator {
    fun isValid(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            if (part.isEmpty() || part.length > 3) return false
            if (part.length > 1 && part[0] == '0') return false
            val numeric = part.toIntOrNull() ?: return false
            numeric in 0..255
        }
    }

    fun requireValid(value: String, fieldName: String = "ip"): String {
        require(isValid(value)) { "非法 IPv4 地址 ($fieldName): $value" }
        return value
    }
}

/**
 * 集中敏感信息脱敏工具，确保日志和 SQLite 审计记录不保存订阅私有路径、密钥或凭据。
 */
object SensitiveRedactor {
    private val urlRegex = Regex("""(https?://)([^/\s"'<>]+)(/[^\s"'<>]*)?""", RegexOption.IGNORE_CASE)
    private val bearerRegex = Regex("""(Bearer\s+)([^\s,;]+)""", RegexOption.IGNORE_CASE)
    private val secretKvRegex = Regex(
        """((?:secret|password|token|authorization|apikey|api_key)\s*[:=]\s*["']?)(?!Bearer\b)([^\s,"'&;]+)""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 脱敏单个 URL：保留协议与主机，隐藏私有路径及查询参数。
     */
    fun redactUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        val match = urlRegex.matchEntire(trimmed) ?: return "[redacted-url]"
        val scheme = match.groupValues[1]
        val authority = match.groupValues[2].substringAfterLast('@')
        val pathAndQuery = match.groupValues[3]
        return if (pathAndQuery.isEmpty() || pathAndQuery == "/") {
            "$scheme$authority"
        } else {
            "$scheme$authority/[redacted]"
        }
    }

    /**
     * 脱敏任意日志/事件文本中的 URL 私有路径、Bearer 令牌与常见凭据字段。
     */
    fun redactText(input: String, maxLength: Int = 2_000): String {
        if (input.isEmpty()) return input
        val step1 = urlRegex.replace(input) { match ->
            val scheme = match.groupValues[1]
            val authority = match.groupValues[2].substringAfterLast('@')
            val pathAndQuery = match.groupValues[3]
            if (pathAndQuery.isEmpty() || pathAndQuery == "/") {
                "$scheme$authority"
            } else {
                "$scheme$authority/[redacted]"
            }
        }
        val step2 = bearerRegex.replace(step1) { match ->
            "${match.groupValues[1]}[redacted]"
        }
        val step3 = secretKvRegex.replace(step2) { match ->
            "${match.groupValues[1]}[redacted]"
        }
        return step3.replace(Regex("""[\r\n\t]+"""), " ").take(maxLength)
    }
}
