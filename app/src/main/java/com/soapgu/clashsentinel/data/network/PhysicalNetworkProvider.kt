package com.soapgu.clashsentinel.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import javax.net.SocketFactory

enum class PhysicalTransportType(val displayName: String) {
    WIFI("Wi-Fi"),
    CELLULAR("蜂窝网络"),
    ETHERNET("以太网"),
    OTHER("物理网络"),
    NONE("无可用物理网络"),
}

data class LoopbackProxyEndpoint(
    val host: String,
    val port: Int,
)

/**
 * 抽象物理网卡句柄，屏蔽 Android Network API 以便在纯 JVM 单元测试中注入替身实现。
 */
interface PhysicalNetworkHandle {
    val transportType: PhysicalTransportType
    val interfaceName: String?
    val dnsServers: List<String>
    val socketFactory: SocketFactory

    fun resolveAllByName(hostname: String): List<InetAddress>

    fun bindDatagramSocket(socket: DatagramSocket)
}

interface PhysicalNetworkProvider {
    fun getActivePhysicalNetwork(): PhysicalNetworkHandle?

    /**
     * 读取当前活跃 VPN（如 CMFA）通过 Android LinkProperties 注册的本机回环 HTTP 代理地址。
     * 仅接受 127.x.x.x / localhost 回环地址以保证安全边界。
     */
    fun getActiveVpnHttpProxy(): LoopbackProxyEndpoint? = null
}

class AndroidPhysicalNetworkHandle(
    private val network: Network,
    override val transportType: PhysicalTransportType,
    override val interfaceName: String?,
    override val dnsServers: List<String>,
) : PhysicalNetworkHandle {

    override val socketFactory: SocketFactory
        get() = network.socketFactory

    override fun resolveAllByName(hostname: String): List<InetAddress> =
        network.getAllByName(hostname).toList()

    override fun bindDatagramSocket(socket: DatagramSocket) {
        network.bindSocket(socket)
    }
}

/**
 * 通过 Android ConnectivityManager 筛选不含 TRANSPORT_VPN 的真实物理网卡，
 * 彻底绕开 ClashMetaForAndroid 的 TUN 虚拟网卡与 fake-ip 劫持。
 */
class AndroidPhysicalNetworkProvider(
    private val context: Context,
) : PhysicalNetworkProvider {

    private val connectivityManager: ConnectivityManager
        get() = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    override fun getActivePhysicalNetwork(): PhysicalNetworkHandle? {
        val cm = connectivityManager
        @Suppress("DEPRECATION")
        val allNetworks = cm.allNetworks
        if (allNetworks.isEmpty()) return null

        val candidates = allNetworks.mapNotNull { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@mapNotNull null
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                return@mapNotNull null
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                return@mapNotNull null
            }
            val transport = resolveTransportType(caps)
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val priority = transportPriority(transport, validated)
            val linkProps = cm.getLinkProperties(network)
            val ipv4Dns = linkProps?.dnsServers
                .orEmpty()
                .filterIsInstance<Inet4Address>()
                .mapNotNull { it.hostAddress }
                .distinct()
            Candidate(
                network = network,
                transportType = transport,
                interfaceName = linkProps?.interfaceName,
                dnsServers = ipv4Dns,
                priority = priority,
            )
        }

        val best = candidates.maxByOrNull { it.priority } ?: return null
        return AndroidPhysicalNetworkHandle(
            network = best.network,
            transportType = best.transportType,
            interfaceName = best.interfaceName,
            dnsServers = best.dnsServers,
        )
    }

    override fun getActiveVpnHttpProxy(): LoopbackProxyEndpoint? {
        val cm = connectivityManager
        @Suppress("DEPRECATION")
        val allNetworks = cm.allNetworks
        for (network in allNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val proxyInfo = cm.getLinkProperties(network)?.httpProxy ?: continue
            val host = proxyInfo.host?.trim().orEmpty()
            val port = proxyInfo.port
            if (isLoopbackHost(host) && port in 1..65535) {
                return LoopbackProxyEndpoint(host = host, port = port)
            }
        }
        return null
    }

    private fun isLoopbackHost(host: String): Boolean =
        host.equals("localhost", ignoreCase = true) || host.startsWith("127.")

    private fun resolveTransportType(caps: NetworkCapabilities): PhysicalTransportType = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> PhysicalTransportType.WIFI
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> PhysicalTransportType.CELLULAR
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> PhysicalTransportType.ETHERNET
        else -> PhysicalTransportType.OTHER
    }

    private fun transportPriority(transport: PhysicalTransportType, validated: Boolean): Int {
        val base = when (transport) {
            PhysicalTransportType.WIFI -> 30
            PhysicalTransportType.ETHERNET -> 25
            PhysicalTransportType.CELLULAR -> 20
            PhysicalTransportType.OTHER -> 10
            PhysicalTransportType.NONE -> 0
        }
        return base + if (validated) 100 else 0
    }

    private data class Candidate(
        val network: Network,
        val transportType: PhysicalTransportType,
        val interfaceName: String?,
        val dnsServers: List<String>,
        val priority: Int,
    )
}
