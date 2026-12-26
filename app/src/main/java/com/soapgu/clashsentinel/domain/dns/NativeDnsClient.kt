package com.soapgu.clashsentinel.domain.dns

import com.soapgu.clashsentinel.data.network.NetworkClients
import com.soapgu.clashsentinel.data.network.PhysicalNetworkHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * 绑定底层物理网卡的原生 DNS 客户端：
 * - UDP（截断 TC=1 自动回退 TCP）
 * - TCP（2 字节大端长度前缀，支持自定义端口）
 * - DoH（RFC 8484 二进制 POST，强制经物理直连 OkHttpClient）
 * - 自动追踪最多 8 跳 CNAME 链并防止环路。
 */
class NativeDnsClient(
    private val codec: DnsWireCodec = DnsWireCodec(),
    private val networkClients: NetworkClients,
) {
    suspend fun resolveAOverUdp(
        network: PhysicalNetworkHandle,
        serverHost: String,
        port: Int = 53,
        domain: String,
        timeoutMs: Int = DEFAULT_DNS_TIMEOUT_MS,
    ): List<String> = resolveAWithCnameChain(domain) { currentDomain ->
        val response = queryUdpOrFallbackTcp(network, serverHost, port, currentDomain, DnsRecordType.A, timeoutMs)
        response
    }

    suspend fun resolveAOverTcp(
        network: PhysicalNetworkHandle,
        serverHost: String,
        port: Int = 53,
        domain: String,
        timeoutMs: Int = DEFAULT_DNS_TIMEOUT_MS,
    ): List<String> = resolveAWithCnameChain(domain) { currentDomain ->
        queryTcp(network, serverHost, port, currentDomain, DnsRecordType.A, timeoutMs)
    }

    suspend fun resolveAOverDoh(
        network: PhysicalNetworkHandle,
        dohUrl: String,
        domain: String,
        timeoutMs: Long = DEFAULT_DOH_TIMEOUT_MS,
    ): List<String> = resolveAWithCnameChain(domain) { currentDomain ->
        queryDoh(network, dohUrl, currentDomain, DnsRecordType.A, timeoutMs)
    }

    suspend fun queryNsOverUdp(
        network: PhysicalNetworkHandle,
        serverHost: String,
        domain: String,
        port: Int = 53,
        timeoutMs: Int = DEFAULT_DNS_TIMEOUT_MS,
    ): List<String> = withContext(Dispatchers.IO) {
        val response = runCatching {
            queryUdpOrFallbackTcp(network, serverHost, port, domain, DnsRecordType.NS, timeoutMs)
        }.getOrNull() ?: return@withContext emptyList()
        if (response.rcode != DnsWireCodec.RCODE_NOERROR) return@withContext emptyList()
        val combined = response.answers + response.authorities
        combined.filterIsInstance<DnsResourceRecord.NsRecord>()
            .map { DnsWireCodec.normalizeDomain(it.nameserver) }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private suspend fun resolveAWithCnameChain(
        initialDomain: String,
        queryStep: suspend (String) -> DnsDecodedResponse?,
    ): List<String> = withContext(Dispatchers.IO) {
        var current = DnsWireCodec.normalizeDomain(initialDomain)
        val visited = linkedSetOf<String>()

        repeat(DnsWireCodec.MAX_CNAME_HOPS) {
            if (current.isEmpty() || current in visited) return@withContext emptyList()
            visited.add(current)

            val reply = runCatching { queryStep(current) }.getOrNull() ?: return@withContext emptyList()
            if (reply.rcode == DnsWireCodec.RCODE_NXDOMAIN) return@withContext emptyList()
            if (reply.rcode != DnsWireCodec.RCODE_NOERROR) return@withContext emptyList()

            val chain = codec.extractAChain(current, reply.answers)
            if (chain.ipv4s.isNotEmpty()) {
                return@withContext chain.ipv4s
            }
            val nextCname = chain.terminalCname ?: return@withContext emptyList()
            current = nextCname
        }
        emptyList()
    }

    private fun queryUdpOrFallbackTcp(
        network: PhysicalNetworkHandle,
        serverHost: String,
        port: Int,
        domain: String,
        recordType: DnsRecordType,
        timeoutMs: Int,
    ): DnsDecodedResponse? {
        val udpReply = queryUdp(network, serverHost, port, domain, recordType, timeoutMs)
        if (udpReply != null && !udpReply.isTruncated) {
            return udpReply
        }
        return queryTcp(network, serverHost, port, domain, recordType, timeoutMs)
    }

    private fun queryUdp(
        network: PhysicalNetworkHandle,
        serverHost: String,
        port: Int,
        domain: String,
        recordType: DnsRecordType,
        timeoutMs: Int,
    ): DnsDecodedResponse? {
        val address = resolveServerAddress(network, serverHost) ?: return null
        val (txId, queryBytes) = codec.encodeQuery(domain, recordType)

        DatagramSocket().use { socket ->
            network.bindDatagramSocket(socket)
            socket.soTimeout = timeoutMs
            val sendPacket = DatagramPacket(queryBytes, queryBytes.size, address, port)
            socket.send(sendPacket)

            val recvBuffer = ByteArray(MAX_UDP_PACKET_BYTES)
            val recvPacket = DatagramPacket(recvBuffer, recvBuffer.size)
            socket.receive(recvPacket)
            val responseBytes = recvBuffer.copyOf(recvPacket.length)
            val decoded = codec.decodeResponse(responseBytes)
            if (decoded.transactionId != txId || !decoded.isResponse) return null
            return decoded
        }
    }

    private fun queryTcp(
        network: PhysicalNetworkHandle,
        serverHost: String,
        port: Int,
        domain: String,
        recordType: DnsRecordType,
        timeoutMs: Int,
    ): DnsDecodedResponse? {
        val address = resolveServerAddress(network, serverHost) ?: return null
        val (txId, queryBytes) = codec.encodeQuery(domain, recordType)

        network.socketFactory.createSocket().use { socket ->
            socket.soTimeout = timeoutMs
            socket.connect(InetSocketAddress(address, port), timeoutMs)

            val output = DataOutputStream(socket.getOutputStream())
            output.writeShort(queryBytes.size)
            output.write(queryBytes)
            output.flush()

            val input = DataInputStream(socket.getInputStream())
            val respLen = input.readUnsignedShort()
            if (respLen !in 12..MAX_DOH_OR_TCP_BYTES) return null
            val responseBytes = ByteArray(respLen)
            input.readFully(responseBytes)

            val decoded = codec.decodeResponse(responseBytes)
            if (decoded.transactionId != txId || !decoded.isResponse) return null
            return decoded
        }
    }

    private fun queryDoh(
        network: PhysicalNetworkHandle,
        dohUrl: String,
        domain: String,
        recordType: DnsRecordType,
        timeoutMs: Long,
    ): DnsDecodedResponse? {
        val (txId, queryBytes) = codec.encodeQuery(domain, recordType)
        val client = networkClients.createPhysicalDirectClient(
            network = network,
            timeoutMs = timeoutMs,
            followRedirects = true,
        )
        val request = Request.Builder()
            .url(dohUrl)
            .post(queryBytes.toRequestBody(DOH_MEDIA_TYPE))
            .header("Accept", "application/dns-message")
            .header("Content-Type", "application/dns-message")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bodyBytes = response.body?.bytes() ?: return null
            if (bodyBytes.size !in 12..MAX_DOH_OR_TCP_BYTES) return null
            val decoded = codec.decodeResponse(bodyBytes)
            if (decoded.transactionId != txId || !decoded.isResponse || decoded.isTruncated) {
                return null
            }
            return decoded
        }
    }

    private fun resolveServerAddress(network: PhysicalNetworkHandle, host: String): InetAddress? {
        return runCatching {
            val all = network.resolveAllByName(host)
            all.firstOrNull { it is Inet4Address } ?: all.firstOrNull()
        }.getOrNull()
    }

    companion object {
        private val DOH_MEDIA_TYPE = "application/dns-message".toMediaType()
        private const val DEFAULT_DNS_TIMEOUT_MS = 3_000
        private const val DEFAULT_DOH_TIMEOUT_MS = 5_000L
        private const val MAX_UDP_PACKET_BYTES = 4_096
        private const val MAX_DOH_OR_TCP_BYTES = 65_535
    }
}
