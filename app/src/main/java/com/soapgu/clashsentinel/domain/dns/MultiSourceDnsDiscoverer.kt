package com.soapgu.clashsentinel.domain.dns

import com.soapgu.clashsentinel.data.network.MihomoControllerGateway
import com.soapgu.clashsentinel.data.network.PhysicalNetworkHandle
import com.soapgu.clashsentinel.data.subscription.SubscriptionDnsUpstream
import com.soapgu.clashsentinel.domain.model.Ipv4Validator
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.Inet4Address

data class DiscoveredIpEntry(
    val ip: String,
    val sources: List<String>,
    val sourceLabels: String,
)

interface DnsCandidateDiscoverer {
    suspend fun discover(
        network: PhysicalNetworkHandle,
        domain: String,
        subscriptionDnsUpstreams: List<SubscriptionDnsUpstream>,
        controllerBaseUrl: String,
        controllerSecret: String,
        publicFallbackDnsEnabled: Boolean,
        timeoutMs: Long,
    ): List<DiscoveredIpEntry>
}

/**
 * 五视角并发原生 DNS 候选发现引擎：
 * 1. 当前物理网卡（Wi-Fi / 5G）运营商系统 DNS；
 * 2. 订阅 dns 段配置的 UDP / TCP（含自定义端口）/ DoH（脱敏路径）；
 * 3. CMFA Mihomo 本地控制接口 GET /dns/query；
 * 4. 从入口域名推导出的根域权威 NS 直查；
 * 5. 可开关的国内公共 DNS 补充源（223.5.5.5 / 119.29.29.29）。
 */
class MultiSourceDnsDiscoverer(
    private val nativeDnsClient: NativeDnsClient,
    private val controllerGateway: MihomoControllerGateway,
) : DnsCandidateDiscoverer {

    override suspend fun discover(
        network: PhysicalNetworkHandle,
        domain: String,
        subscriptionDnsUpstreams: List<SubscriptionDnsUpstream>,
        controllerBaseUrl: String,
        controllerSecret: String,
        publicFallbackDnsEnabled: Boolean,
        timeoutMs: Long,
    ): List<DiscoveredIpEntry> = coroutineScope {
        val dnsTimeoutInt = timeoutMs.coerceIn(1_000L, 10_000L).toInt()
        val jobs = mutableListOf<kotlinx.coroutines.Deferred<List<SourceHit>>>()

        // 视角 1：物理网卡系统 DNS（优先逐一原生 UDP 查询 + 物理网卡系统解析兜底）
        jobs += async {
            val hits = mutableListOf<SourceHit>()
            val sysResolved = runCatching {
                network.resolveAllByName(domain)
                    .filterIsInstance<Inet4Address>()
                    .mapNotNull { it.hostAddress }
                    .filter { Ipv4Validator.isValid(it) }
                    .distinct()
            }.getOrDefault(emptyList())
            sysResolved.forEach { ip ->
                hits += SourceHit(ip, "system", "系统物理网卡 DNS")
            }

            network.dnsServers.forEach { serverIp ->
                val ips = runCatching {
                    nativeDnsClient.resolveAOverUdp(network, serverIp, 53, domain, dnsTimeoutInt)
                }.getOrDefault(emptyList())
                ips.forEach { ip ->
                    hits += SourceHit(ip, "resolver:$serverIp", "运营商 DNS（$serverIp）")
                }
            }
            hits
        }

        // 视角 2：订阅 dns 段配置的 UDP / TCP / DoH
        subscriptionDnsUpstreams.forEach { upstream ->
            jobs += async {
                val ips = when (upstream) {
                    is SubscriptionDnsUpstream.Udp -> runCatching {
                        nativeDnsClient.resolveAOverUdp(
                            network = network,
                            serverHost = upstream.host,
                            port = upstream.port,
                            domain = domain,
                            timeoutMs = dnsTimeoutInt,
                        )
                    }.getOrDefault(emptyList())
                    is SubscriptionDnsUpstream.Tcp -> runCatching {
                        nativeDnsClient.resolveAOverTcp(
                            network = network,
                            serverHost = upstream.host,
                            port = upstream.port,
                            domain = domain,
                            timeoutMs = dnsTimeoutInt,
                        )
                    }.getOrDefault(emptyList())
                    is SubscriptionDnsUpstream.Doh -> runCatching {
                        nativeDnsClient.resolveAOverDoh(
                            network = network,
                            dohUrl = upstream.rawUrl,
                            domain = domain,
                            timeoutMs = timeoutMs,
                        )
                    }.getOrDefault(emptyList())
                }
                val (tag, label) = describeSubscriptionUpstream(upstream)
                ips.map { ip -> SourceHit(ip, tag, label) }
            }
        }

        // 视角 3：CMFA Mihomo 本地 DNS 视角
        jobs += async {
            val ips = runCatching {
                controllerGateway.queryLocalDnsA(
                    baseUrl = controllerBaseUrl,
                    secret = controllerSecret,
                    domain = domain,
                    timeoutMs = timeoutMs,
                )
            }.getOrDefault(emptyList())
            ips.map { ip -> SourceHit(ip, "mihomo-dns", "CMFA 本地 DNS") }
        }

        // 视角 4：根域权威 NS 直查
        val rootDomain = deriveRootDomain(domain)
        if (rootDomain != null) {
            jobs += async {
                val bootstrapServer = network.dnsServers.firstOrNull() ?: PUBLIC_DNS_SERVERS.first()
                val nsHosts = runCatching {
                    nativeDnsClient.queryNsOverUdp(network, bootstrapServer, rootDomain, 53, dnsTimeoutInt)
                }.getOrDefault(emptyList()).take(MAX_AUTHORITY_NS_QUERIES)

                nsHosts.map { nsHost ->
                    async {
                        val ips = runCatching {
                            nativeDnsClient.resolveAOverUdp(network, nsHost, 53, domain, dnsTimeoutInt)
                        }.getOrDefault(emptyList())
                        ips.map { ip -> SourceHit(ip, "authority:$nsHost", "权威 DNS（$nsHost）") }
                    }
                }.awaitAll().flatten()
            }
        }

        // 视角 5：可开关的国内公共 DNS 补充源
        if (publicFallbackDnsEnabled) {
            PUBLIC_DNS_SERVERS.forEach { publicIp ->
                jobs += async {
                    val ips = runCatching {
                        nativeDnsClient.resolveAOverUdp(network, publicIp, 53, domain, dnsTimeoutInt)
                    }.getOrDefault(emptyList())
                    ips.map { ip -> SourceHit(ip, "resolver:$publicIp", "公共 DNS（$publicIp）") }
                }
            }
        }

        val allHits = jobs.awaitAll().flatten().filter { Ipv4Validator.isValid(it.ip) }
        aggregateHits(allHits)
    }

    private fun describeSubscriptionUpstream(upstream: SubscriptionDnsUpstream): Pair<String, String> =
        when (upstream) {
            is SubscriptionDnsUpstream.Udp -> {
                val endpoint = if (upstream.port == 53) upstream.host else "${upstream.host}:${upstream.port}"
                "subscription:${upstream.role.tag}:${upstream.index}:udp@$endpoint" to
                    "订阅 ${upstream.role.label} UDP #${upstream.index}（$endpoint）"
            }
            is SubscriptionDnsUpstream.Tcp -> {
                val endpoint = "${upstream.host}:${upstream.port}"
                "subscription:${upstream.role.tag}:${upstream.index}:tcp@$endpoint" to
                    "订阅 ${upstream.role.label} TCP #${upstream.index}（$endpoint）"
            }
            is SubscriptionDnsUpstream.Doh -> {
                "subscription:${upstream.role.tag}:${upstream.index}:https@${upstream.redactedUrl}~${upstream.urlDigest}" to
                    "订阅 ${upstream.role.label} DoH #${upstream.index}（${upstream.redactedUrl}）"
            }
        }

    internal fun aggregateHits(hits: List<SourceHit>): List<DiscoveredIpEntry> {
        val grouped = linkedMapOf<String, MutableList<SourceHit>>()
        hits.forEach { hit ->
            grouped.getOrPut(hit.ip) { mutableListOf() }.add(hit)
        }
        return grouped.entries
            .sortedWith(compareBy { ipSortKey(it.key) })
            .map { (ip, items) ->
                val sources = items.map { it.sourceTag }.distinct()
                val labels = items.map { it.sourceLabel }.distinct().joinToString("、")
                DiscoveredIpEntry(
                    ip = ip,
                    sources = sources,
                    sourceLabels = labels,
                )
            }
    }

    internal data class SourceHit(
        val ip: String,
        val sourceTag: String,
        val sourceLabel: String,
    )

    companion object {
        val PUBLIC_DNS_SERVERS: List<String> = listOf("223.5.5.5", "119.29.29.29")
        private const val MAX_AUTHORITY_NS_QUERIES = 4

        fun deriveRootDomain(domain: String): String? {
            val parts = DnsWireCodec.normalizeDomain(domain).split('.').filter { it.isNotEmpty() }
            if (parts.size < 2) return null
            return "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        }

        fun ipSortKey(ip: String): Long {
            val parts = ip.split('.')
            if (parts.size != 4) return Long.MAX_VALUE
            return ((parts[0].toLongOrNull() ?: 0L) shl 24) or
                ((parts[1].toLongOrNull() ?: 0L) shl 16) or
                ((parts[2].toLongOrNull() ?: 0L) shl 8) or
                (parts[3].toLongOrNull() ?: 0L)
        }
    }
}
