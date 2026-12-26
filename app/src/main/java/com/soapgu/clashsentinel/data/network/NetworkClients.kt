package com.soapgu.clashsentinel.data.network

import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * 提供三套严格隔离的 OkHttpClient：
 * 1. 物理直连通道：显式绑定物理网卡 SocketFactory + 物理网卡 DNS + NO_PROXY；
 * 2. CMFA 本地代理通道：显式经 127.0.0.1:<mixed-port> 发起代理探测；
 * 3. CMFA 控制接口通道：仅直连 127.0.0.1 / localhost，不经过代理。
 */
open class NetworkClients(
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .retryOnConnectionFailure(false)
        .followRedirects(true)
        .followSslRedirects(true)
        .build(),
) {
    open fun createPhysicalDirectClient(
        network: PhysicalNetworkHandle,
        timeoutMs: Long,
        followRedirects: Boolean = true,
    ): OkHttpClient = baseClient.newBuilder()
        .proxy(Proxy.NO_PROXY)
        .socketFactory(network.socketFactory)
        .dns(
            object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val all = network.resolveAllByName(hostname)
                    val ipv4 = all.filterIsInstance<Inet4Address>()
                    val ipv6 = all.filterNot { it is Inet4Address }
                    return ipv4 + ipv6
                }
            },
        )
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(timeoutMs * 2, TimeUnit.MILLISECONDS)
        .followRedirects(followRedirects)
        .followSslRedirects(followRedirects)
        .retryOnConnectionFailure(false)
        .build()

    open fun createProxyProbeClient(
        proxyPort: Int,
        timeoutMs: Long,
        proxyHost: String = DEFAULT_LOOPBACK_HOST,
        followRedirects: Boolean = true,
    ): OkHttpClient = baseClient.newBuilder()
        .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(proxyHost, proxyPort)))
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(timeoutMs * 2, TimeUnit.MILLISECONDS)
        .followRedirects(followRedirects)
        .followSslRedirects(followRedirects)
        .retryOnConnectionFailure(false)
        .build()

    open fun createControllerClient(
        timeoutMs: Long,
    ): OkHttpClient = baseClient.newBuilder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(timeoutMs * 2, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    companion object {
        const val DEFAULT_LOOPBACK_HOST: String = "127.0.0.1"
        const val DEFAULT_CMFA_PROXY_PORT: Int = 7890
    }
}
