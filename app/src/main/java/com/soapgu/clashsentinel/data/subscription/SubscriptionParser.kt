package com.soapgu.clashsentinel.data.subscription

import com.soapgu.clashsentinel.domain.model.DiagnosisSkipReason
import com.soapgu.clashsentinel.domain.model.Ipv4Validator
import com.soapgu.clashsentinel.domain.model.SensitiveRedactor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import java.net.URI
import java.security.MessageDigest

data class ParsedProxyNode(
    val name: String,
    val server: String,
    val port: Int,
    val isInfoNode: Boolean,
)

enum class SubscriptionDnsRole(val tag: String, val label: String) {
    DEFAULT_NAMESERVER("default-nameserver", "默认解析"),
    NAMESERVER("nameserver", "主解析"),
    PROXY_SERVER_NAMESERVER("proxy-server-nameserver", "节点解析"),
    FALLBACK("fallback", "备用解析"),
}

sealed interface SubscriptionDnsUpstream {
    val role: SubscriptionDnsRole
    val index: Int

    data class Udp(
        val host: String,
        val port: Int = 53,
        override val role: SubscriptionDnsRole,
        override val index: Int,
    ) : SubscriptionDnsUpstream

    data class Tcp(
        val host: String,
        val port: Int = 53,
        override val role: SubscriptionDnsRole,
        override val index: Int,
    ) : SubscriptionDnsUpstream

    data class Doh(
        val rawUrl: String,
        val redactedUrl: String,
        val urlDigest: String,
        override val role: SubscriptionDnsRole,
        override val index: Int,
    ) : SubscriptionDnsUpstream
}

sealed interface SubscriptionEntryClassification {
    data class Testable(
        val domain: String,
        val ports: List<Int>,
        val realNodeCount: Int,
    ) : SubscriptionEntryClassification

    data class Skipped(
        val reason: DiagnosisSkipReason,
        val detail: String,
    ) : SubscriptionEntryClassification
}

data class ParsedSubscription(
    val classification: SubscriptionEntryClassification,
    val totalNodeCount: Int,
    val filteredInfoNodeCount: Int,
    val dnsUpstreams: List<SubscriptionDnsUpstream>,
    val usedFallbackLineParser: Boolean,
)

/**
 * 容错订阅 YAML 解析器：
 * 1. 优先使用 SnakeYAML Engine 解析 proxies 与 dns 段；
 * 2. 若订阅中混杂不规范语法导致整体解析异常，自动回退行级状态机提取节点与顶层 dns 段；
 * 3. 自动剔除展示型伪节点，严格分类唯一入口域名或具体跳过原因。
 */
class SubscriptionParser {

    fun parse(yamlText: String): ParsedSubscription {
        var usedFallback = false
        val rootMap: Map<*, *>? = try {
            val loader = Load(LoadSettings.builder().setAllowDuplicateKeys(true).build())
            loader.loadFromString(yamlText) as? Map<*, *>
        } catch (_: Exception) {
            usedFallback = true
            null
        }

        val nodes = if (rootMap != null) {
            extractNodesFromYamlMap(rootMap)
        } else {
            extractNodesByLineFallback(yamlText)
        }

        val dnsMap = if (rootMap != null) {
            rootMap["dns"] as? Map<*, *>
        } else {
            extractDnsBlockFallback(yamlText)
        }
        val dnsUpstreams = parseDnsUpstreams(dnsMap)

        val realNodes = nodes.filterNot { it.isInfoNode }
        val infoNodeCount = nodes.size - realNodes.size
        val classification = classifyRealNodes(realNodes)

        return ParsedSubscription(
            classification = classification,
            totalNodeCount = nodes.size,
            filteredInfoNodeCount = infoNodeCount,
            dnsUpstreams = dnsUpstreams,
            usedFallbackLineParser = usedFallback,
        )
    }

    private fun extractNodesFromYamlMap(root: Map<*, *>): List<ParsedProxyNode> {
        val rawProxies = root["proxies"] as? List<*> ?: return emptyList()
        return rawProxies.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            buildNode(
                rawName = map["name"]?.toString().orEmpty(),
                rawServer = map["server"]?.toString().orEmpty(),
                rawPort = map["port"]?.toString().orEmpty(),
            )
        }
    }

    private fun extractNodesByLineFallback(yamlText: String): List<ParsedProxyNode> {
        val results = mutableListOf<ParsedProxyNode>()
        var insideProxies = false
        var currentName: String? = null
        var currentServer: String? = null
        var currentPort: String? = null

        fun flushCurrent() {
            if (currentServer != null && currentPort != null) {
                buildNode(
                    rawName = currentName.orEmpty(),
                    rawServer = currentServer.orEmpty(),
                    rawPort = currentPort.orEmpty(),
                )?.let { results.add(it) }
            }
            currentName = null
            currentServer = null
            currentPort = null
        }

        yamlText.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd('\r')
            if (!insideProxies) {
                if (PROXIES_HEADER_REGEX.matches(line)) {
                    insideProxies = true
                }
                return@forEach
            }
            if (TOP_LEVEL_KEY_REGEX.containsMatchIn(line)) {
                flushCurrent()
                insideProxies = false
                return@forEach
            }
            val inlineMatch = INLINE_PROXY_REGEX.matchEntire(line)
            if (inlineMatch != null) {
                flushCurrent()
                val body = inlineMatch.groupValues[1]
                extractInlineProxyNode(body)?.let { results.add(it) }
                return@forEach
            }
            val blockNameMatch = BLOCK_NAME_REGEX.matchEntire(line)
            if (blockNameMatch != null) {
                flushCurrent()
                currentName = blockNameMatch.groupValues[1]
                return@forEach
            }
            val blockServerMatch = BLOCK_SERVER_REGEX.matchEntire(line)
            if (blockServerMatch != null) {
                currentServer = blockServerMatch.groupValues[1]
                return@forEach
            }
            val blockPortMatch = BLOCK_PORT_REGEX.matchEntire(line)
            if (blockPortMatch != null) {
                currentPort = blockPortMatch.groupValues[1]
                return@forEach
            }
        }
        flushCurrent()
        return results
    }

    private fun extractInlineProxyNode(body: String): ParsedProxyNode? {
        val fromJson = runCatching {
            val obj = LENIENT_JSON.parseToJsonElement("{$body}") as? JsonObject ?: return@runCatching null
            val name = (obj["name"] as? JsonPrimitive)?.content.orEmpty()
            val server = (obj["server"] as? JsonPrimitive)?.content.orEmpty()
            val port = (obj["port"] as? JsonPrimitive)?.content.orEmpty()
            buildNode(name, server, port)
        }.getOrNull()
        if (fromJson != null) return fromJson

        val name = INLINE_NAME_REGEX.find(body)?.groupValues?.get(1).orEmpty()
        val server = INLINE_SERVER_REGEX.find(body)?.groupValues?.get(1).orEmpty()
        val port = INLINE_PORT_REGEX.find(body)?.groupValues?.get(1).orEmpty()
        return buildNode(name, server, port)
    }

    private fun extractDnsBlockFallback(yamlText: String): Map<*, *>? {
        val dnsLines = mutableListOf<String>()
        var inside = false
        for (rawLine in yamlText.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            if (!inside) {
                if (DNS_HEADER_REGEX.matches(line)) {
                    inside = true
                    dnsLines.add(line)
                }
            } else {
                if (TOP_LEVEL_KEY_REGEX.containsMatchIn(line)) {
                    break
                }
                dnsLines.add(line)
            }
        }
        if (dnsLines.isEmpty()) return null
        return runCatching {
            val loader = Load(LoadSettings.builder().setAllowDuplicateKeys(true).build())
            val map = loader.loadFromString(dnsLines.joinToString("\n")) as? Map<*, *>
            map?.get("dns") as? Map<*, *>
        }.getOrNull()
    }

    private fun buildNode(rawName: String, rawServer: String, rawPort: String): ParsedProxyNode? {
        val name = cleanScalar(rawName)
        val server = cleanScalar(rawServer)
        val port = cleanScalar(rawPort).toIntOrNull() ?: return null
        if (server.isEmpty() || port !in 1..65535) return null
        return ParsedProxyNode(
            name = name,
            server = server,
            port = port,
            isInfoNode = INFO_NODE_NAME_REGEX.containsMatchIn(name),
        )
    }

    private fun classifyRealNodes(realNodes: List<ParsedProxyNode>): SubscriptionEntryClassification {
        if (realNodes.isEmpty()) {
            return SubscriptionEntryClassification.Skipped(
                reason = DiagnosisSkipReason.NO_REAL_NODES,
                detail = "过滤展示节点后未发现任何有效代理节点",
            )
        }

        val domains = linkedSetOf<String>()
        val ipv4s = linkedSetOf<String>()
        val ipv6s = linkedSetOf<String>()
        val ports = sortedSetOf<Int>()

        realNodes.forEach { node ->
            ports.add(node.port)
            val normalizedHost = node.server.trim().removePrefix("[").removeSuffix("]")
            when {
                Ipv4Validator.isValid(normalizedHost) -> ipv4s.add(normalizedHost)
                isIpv6Literal(normalizedHost) -> ipv6s.add(normalizedHost.lowercase())
                else -> domains.add(normalizedHost.lowercase().trimEnd('.'))
            }
        }

        val hasDomain = domains.isNotEmpty()
        val hasIpv4 = ipv4s.isNotEmpty()
        val hasIpv6 = ipv6s.isNotEmpty()

        return when {
            !hasDomain && !hasIpv4 && hasIpv6 -> SubscriptionEntryClassification.Skipped(
                reason = DiagnosisSkipReason.IPV6_ONLY,
                detail = "所有真实节点仅配置了 IPv6 入口，当前版本仅支持 IPv4 入口诊断与锁定",
            )
            (hasDomain && (hasIpv4 || hasIpv6)) || (hasIpv4 && hasIpv6) ->
                SubscriptionEntryClassification.Skipped(
                    reason = DiagnosisSkipReason.MIXED_ENDPOINTS,
                    detail = "订阅同时混合了域名与固定 IP 入口（域名 ${domains.size} 个、IPv4 ${ipv4s.size} 个、IPv6 ${ipv6s.size} 个）",
                )
            hasIpv4 && ipv4s.size == 1 -> SubscriptionEntryClassification.Skipped(
                reason = DiagnosisSkipReason.FIXED_IP,
                detail = "订阅所有节点已直接指向固定 IPv4（${ipv4s.first()}），无需解析入口域名",
            )
            hasIpv4 && ipv4s.size > 1 -> SubscriptionEntryClassification.Skipped(
                reason = DiagnosisSkipReason.MULTIPLE_IPS,
                detail = "订阅包含 ${ipv4s.size} 个不同的固定 IPv4 入口，不适用单入口域名锁定",
            )
            domains.size > 1 -> SubscriptionEntryClassification.Skipped(
                reason = DiagnosisSkipReason.MULTIPLE_DOMAINS,
                detail = "订阅包含 ${domains.size} 个不同的入口域名，暂不适用单入口锁定",
            )
            domains.size == 1 -> SubscriptionEntryClassification.Testable(
                domain = domains.first(),
                ports = ports.toList(),
                realNodeCount = realNodes.size,
            )
            else -> SubscriptionEntryClassification.Skipped(
                reason = DiagnosisSkipReason.NO_REAL_NODES,
                detail = "未能识别出合法的入口主机",
            )
        }
    }

    private fun parseDnsUpstreams(dnsMap: Map<*, *>?): List<SubscriptionDnsUpstream> {
        if (dnsMap == null) return emptyList()
        val upstreams = mutableListOf<SubscriptionDnsUpstream>()
        val roleOrder = listOf(
            SubscriptionDnsRole.DEFAULT_NAMESERVER,
            SubscriptionDnsRole.NAMESERVER,
            SubscriptionDnsRole.PROXY_SERVER_NAMESERVER,
            SubscriptionDnsRole.FALLBACK,
        )
        for (role in roleOrder) {
            val entries = dnsMap[role.tag] as? List<*> ?: continue
            var index = 0
            for (item in entries) {
                val raw = item?.toString()?.trim().orEmpty()
                if (raw.isEmpty()) continue
                val parsed = parseSingleDnsEntry(raw, role, index + 1) ?: continue
                index++
                upstreams.add(parsed)
            }
        }
        return upstreams
    }

    private fun parseSingleDnsEntry(
        rawEntry: String,
        role: SubscriptionDnsRole,
        index: Int,
    ): SubscriptionDnsUpstream? {
        // Clash Meta 允许在 DNS 上游后附带 #DIRECT 或 #Proxy 路由标记，物理直连时剔除该片段。
        val cleaned = rawEntry.substringBefore('#').trim()
        if (cleaned.isEmpty()) return null
        val lower = cleaned.lowercase()
        if (lower == "system" || lower.startsWith("dhcp://") ||
            lower.startsWith("tls://") || lower.startsWith("quic://") ||
            lower.startsWith("rcode://")
        ) {
            return null
        }

        if (lower.startsWith("https://")) {
            val redacted = SensitiveRedactor.redactUrl(cleaned)
            val digest = shortDigest(cleaned)
            return SubscriptionDnsUpstream.Doh(
                rawUrl = cleaned,
                redactedUrl = redacted,
                urlDigest = digest,
                role = role,
                index = index,
            )
        }

        if (lower.startsWith("tcp://")) {
            val (host, port) = parseHostPort(cleaned.removePrefix("tcp://"), defaultPort = 53) ?: return null
            return SubscriptionDnsUpstream.Tcp(host = host, port = port, role = role, index = index)
        }

        val withoutUdp = if (lower.startsWith("udp://")) cleaned.substring(6) else cleaned
        val (host, port) = parseHostPort(withoutUdp, defaultPort = 53) ?: return null
        return SubscriptionDnsUpstream.Udp(host = host, port = port, role = role, index = index)
    }

    private fun parseHostPort(authority: String, defaultPort: Int): Pair<String, Int>? {
        val trimmed = authority.trim().substringBefore('/')
        if (trimmed.isEmpty()) return null
        return try {
            val uri = URI("dns://$trimmed")
            val host = uri.host?.trim()?.removePrefix("[")?.removeSuffix("]") ?: return null
            val port = if (uri.port in 1..65535) uri.port else defaultPort
            if (host.isEmpty()) null else host to port
        } catch (_: Exception) {
            if (Ipv4Validator.isValid(trimmed)) trimmed to defaultPort else null
        }
    }

    private fun isIpv6Literal(host: String): Boolean {
        if (!host.contains(':')) return false
        return host.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
    }

    private fun cleanScalar(raw: String): String {
        val trimmed = raw.trim().replace(Regex("""[\t\r\n]+"""), " ")
        return if (trimmed.length >= 2 &&
            ((trimmed.startsWith('"') && trimmed.endsWith('"')) ||
                (trimmed.startsWith('\'') && trimmed.endsWith('\'')))
        ) {
            trimmed.substring(1, trimmed.length - 1).trim()
        } else {
            trimmed
        }
    }

    private fun shortDigest(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.take(4).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val LENIENT_JSON = Json { ignoreUnknownKeys = true; isLenient = true }
        private val INFO_NODE_NAME_REGEX =
            Regex("""官网地址|剩余流量|流量剩余|套餐时间|到期时间|订阅到期""")
        private val PROXIES_HEADER_REGEX = Regex("""^proxies:\s*$""")
        private val DNS_HEADER_REGEX = Regex("""^dns:\s*$""")
        private val TOP_LEVEL_KEY_REGEX = Regex("""^[^\s#-][^:]*:""")
        private val INLINE_PROXY_REGEX = Regex("""^\s*-\s*\{(.*)\}\s*$""")
        private val INLINE_NAME_REGEX = Regex("""["']?\bname["']?\s*:\s*(.*?)(?=,\s*["']?[\w-]+["']?\s*:)""")
        private val INLINE_SERVER_REGEX = Regex("""["']?\bserver["']?\s*:\s*([^,}]+)""")
        private val INLINE_PORT_REGEX = Regex("""["']?\bport["']?\s*:\s*([^,}]+)""")
        private val BLOCK_NAME_REGEX = Regex("""^\s*-\s*name:\s*(.*)$""")
        private val BLOCK_SERVER_REGEX = Regex("""^\s+server:\s*(.*?)\s*$""")
        private val BLOCK_PORT_REGEX = Regex("""^\s+port:\s*(.*?)\s*$""")
    }
}
