package com.soapgu.clashsentinel.data.subscription

import com.soapgu.clashsentinel.data.network.NetworkClients
import com.soapgu.clashsentinel.data.network.PhysicalNetworkProvider
import com.soapgu.clashsentinel.domain.model.SensitiveRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

enum class SubscriptionFetchChannel(val displayName: String) {
    PHYSICAL_DIRECT("物理直连"),
    CMFA_PROXY("CMFA 代理回退"),
    LOCAL_CACHE("本地缓存"),
}

data class FetchedSubscription(
    val content: String,
    val sha256Fingerprint: String,
    val channel: SubscriptionFetchChannel,
    val fetchedAtEpochMs: Long,
    val fallbackReason: String? = null,
)

sealed interface SubscriptionFetchResult {
    data class Success(val subscription: FetchedSubscription) : SubscriptionFetchResult
    data class Failure(val message: String) : SubscriptionFetchResult
}

interface SubscriptionGateway {
    suspend fun fetch(
        subscriptionUrl: String,
        timeoutMs: Long,
        proxyPort: Int,
        proxyHost: String = NetworkClients.DEFAULT_LOOPBACK_HOST,
    ): SubscriptionFetchResult

    suspend fun readCached(): FetchedSubscription?
}

/**
 * 订阅原文拉取器：
 * 1. 优先经底层物理网卡直连拉取；
 * 2. 若物理网不可用或物理直连失败，自动回退经 CMFA 本地代理拉取；
 * 3. 拉取成功后计算 SHA-256 指纹并原子缓存到应用私有目录，绝不在日志中输出明文路径。
 */
class SubscriptionFetcher(
    private val cacheDir: File,
    private val physicalNetworkProvider: PhysicalNetworkProvider,
    private val networkClients: NetworkClients,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : SubscriptionGateway {

    private val cacheFile: File
        get() = File(File(cacheDir, "subscription_cache"), "latest.yaml")

    override suspend fun fetch(
        subscriptionUrl: String,
        timeoutMs: Long,
        proxyPort: Int,
        proxyHost: String,
    ): SubscriptionFetchResult = withContext(Dispatchers.IO) {
        val trimmedUrl = subscriptionUrl.trim()
        if (trimmedUrl.isEmpty()) {
            return@withContext SubscriptionFetchResult.Failure("尚未配置订阅链接")
        }
        if (!trimmedUrl.startsWith("http://", ignoreCase = true) &&
            !trimmedUrl.startsWith("https://", ignoreCase = true)
        ) {
            return@withContext SubscriptionFetchResult.Failure("订阅链接必须以 http:// 或 https:// 开头")
        }

        var directFailureReason: String? = null
        val physicalNetwork = physicalNetworkProvider.getActivePhysicalNetwork()
        if (physicalNetwork != null) {
            val directClient = networkClients.createPhysicalDirectClient(
                network = physicalNetwork,
                timeoutMs = timeoutMs,
            )
            when (val directAttempt = executeFetch(directClient, trimmedUrl)) {
                is RawAttempt.Ok -> {
                    val saved = persistAndBuild(
                        content = directAttempt.body,
                        channel = SubscriptionFetchChannel.PHYSICAL_DIRECT,
                        fallbackReason = null,
                    )
                    return@withContext SubscriptionFetchResult.Success(saved)
                }
                is RawAttempt.Err -> {
                    directFailureReason = directAttempt.reason
                }
            }
        } else {
            directFailureReason = "当前无可用底层物理网卡"
        }

        val proxyClient = networkClients.createProxyProbeClient(
            proxyPort = proxyPort,
            timeoutMs = timeoutMs,
            proxyHost = proxyHost,
        )
        when (val proxyAttempt = executeFetch(proxyClient, trimmedUrl)) {
            is RawAttempt.Ok -> {
                val saved = persistAndBuild(
                    content = proxyAttempt.body,
                    channel = SubscriptionFetchChannel.CMFA_PROXY,
                    fallbackReason = directFailureReason,
                )
                SubscriptionFetchResult.Success(saved)
            }
            is RawAttempt.Err -> {
                val combined = buildString {
                    append("订阅拉取失败：物理直连失败（")
                    append(directFailureReason ?: "未知原因")
                    append("），CMFA 代理回退也失败（")
                    append(proxyAttempt.reason)
                    append("）")
                }
                SubscriptionFetchResult.Failure(SensitiveRedactor.redactText(combined))
            }
        }
    }

    override suspend fun readCached(): FetchedSubscription? = withContext(Dispatchers.IO) {
        val file = cacheFile
        if (!file.exists() || !file.isFile) return@withContext null
        val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@withContext null
        if (content.isBlank()) return@withContext null
        FetchedSubscription(
            content = content,
            sha256Fingerprint = sha256Hex(content),
            channel = SubscriptionFetchChannel.LOCAL_CACHE,
            fetchedAtEpochMs = file.lastModified(),
        )
    }

    private fun persistAndBuild(
        content: String,
        channel: SubscriptionFetchChannel,
        fallbackReason: String?,
    ): FetchedSubscription {
        val now = clock()
        val fingerprint = sha256Hex(content)
        runCatching {
            val target = cacheFile
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "latest.yaml.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }
        return FetchedSubscription(
            content = content,
            sha256Fingerprint = fingerprint,
            channel = channel,
            fetchedAtEpochMs = now,
            fallbackReason = fallbackReason,
        )
    }

    private fun executeFetch(client: OkHttpClient, url: String): RawAttempt {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", SUBSCRIPTION_USER_AGENT)
            .header("Accept", "application/yaml, text/yaml, text/plain, */*")
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return RawAttempt.Err("HTTP ${response.code}")
                }
                val source = response.body?.byteStream()
                    ?: return RawAttempt.Err("响应体为空")
                val bytes = readBounded(source, MAX_SUBSCRIPTION_BYTES)
                    ?: return RawAttempt.Err("订阅内容超过 10MB 上限")
                val text = bytes.toString(Charsets.UTF_8)
                if (text.isBlank()) {
                    return RawAttempt.Err("订阅正文为空")
                }
                RawAttempt.Ok(text)
            }
        } catch (e: Exception) {
            RawAttempt.Err(SensitiveRedactor.redactText(e.message ?: e::class.java.simpleName))
        }
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private sealed interface RawAttempt {
        data class Ok(val body: String) : RawAttempt
        data class Err(val reason: String) : RawAttempt
    }

    companion object {
        private const val SUBSCRIPTION_USER_AGENT = "ClashMetaForAndroid/2.11.38 clash.meta"
        private const val MAX_SUBSCRIPTION_BYTES = 10 * 1024 * 1024

        fun sha256Hex(content: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(content.toByteArray(Charsets.UTF_8))
            return digest.joinToString(separator = "") { "%02x".format(it) }
        }
    }
}
