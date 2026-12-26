package com.soapgu.clashsentinel.domain.diagnosis

import com.soapgu.clashsentinel.data.network.PhysicalNetworkHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress

data class TcpProbeResult(
    val ip: String,
    val port: Int,
    val success: Boolean,
    val durationMs: Double,
)

interface TcpPortProber {
    suspend fun probe(
        network: PhysicalNetworkHandle,
        ip: String,
        port: Int,
        timeoutMs: Int,
    ): TcpProbeResult
}

/**
 * 通过物理网卡 SocketFactory 发起纯 TCP 建连探测，绕开 CMFA VPN TUN，
 * 精确记录建连耗时（毫秒）。
 */
class SocketTcpPortProber(
    private val nanoClock: () -> Long = { System.nanoTime() },
) : TcpPortProber {

    override suspend fun probe(
        network: PhysicalNetworkHandle,
        ip: String,
        port: Int,
        timeoutMs: Int,
    ): TcpProbeResult = withContext(Dispatchers.IO) {
        val startNs = nanoClock()
        var succeeded = false
        try {
            network.socketFactory.createSocket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                succeeded = true
            }
        } catch (_: Exception) {
            succeeded = false
        }
        val durationMs = ((nanoClock() - startNs) / 1_000_000.0).coerceAtLeast(0.0)
        TcpProbeResult(
            ip = ip,
            port = port,
            success = succeeded,
            durationMs = durationMs,
        )
    }
}
